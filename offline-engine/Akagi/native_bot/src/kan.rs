//! Checked replay adapter for riichienv-core 0.4.8's kan events.
//!
//! Validate before touching the state: the dependency silently removes only
//! consumed tiles it finds, drops kakan.consumed, and leaves a discard window
//! open while waiting for rinshan. Tracker and live inference share this code.
use anyhow::{bail, ensure, Result};
use riichienv_core::{
    action::Phase,
    parser::mjai_to_tid,
    replay::MjaiEvent,
    state::GameState,
    state_3p::GameState3P,
    types::{Meld, MeldType},
};

/// `needs_tsumo` here is the pending-kan draw condition (needs_tsumo &&
/// is_after_kan). WaitResponse must remain available for another player's chankan.
pub fn awaiting_draw(needs_tsumo: bool, phase: Phase) -> bool {
    needs_tsumo && phase == Phase::WaitAct
}

/// Preserve the optional witness before riichienv serde discards this field.
/// Native `feed(MjaiEvent::Kakan)` has no witness; its old pon is authoritative.
pub fn kakan_consumed(line: &str) -> Result<Option<Vec<String>>> {
    let value: serde_json::Value = serde_json::from_str(line)?;
    if value["type"] != "kakan" { return Ok(None); }
    value.get("consumed").map(|v| Ok(serde_json::from_value(v.clone())?)).transpose()
}

fn tile(s: &str, players: usize) -> Result<u8> {
    let b = s.as_bytes();
    let valid = matches!(s, "E" | "S" | "W" | "N" | "P" | "F" | "C")
        || (b.len() == 2 && ((b[0].is_ascii_digit() && matches!(b[1], b'm' | b'p' | b's'))
            || ((b'1'..=b'7').contains(&b[0]) && b[1] == b'z')))
        || (b.len() == 3 && b[0] == b'5' && matches!(b[1], b'm' | b'p' | b's') && b[2] == b'r');
    ensure!(valid, "invalid kan tile");
    let raw = mjai_to_tid(s).ok_or_else(|| anyhow::anyhow!("invalid kan tile"))?;
    ensure!(raw < 136 && !(players == 3 && (1..=7).contains(&(raw / 4))), "tile unavailable in this player mode");
    Ok(raw)
}

fn red(raw: u8) -> bool { matches!(raw, 16 | 52 | 88) }
fn identity(raw: u8) -> u8 { if red(raw) { 34 + raw / 36 } else { raw / 4 } }
fn identities(tiles: &[u8]) -> Vec<u8> {
    let mut ids: Vec<_> = tiles.iter().copied().map(identity).collect();
    ids.sort_unstable();
    ids
}
fn single_red(tiles: impl IntoIterator<Item = u8>) -> Result<()> {
    let mut reds = [false; 3];
    for t in tiles {
        if red(t) {
            let slot = (t / 36) as usize;
            ensure!(!reds[slot], "multiple red fives of one suit are unsupported");
            reds[slot] = true;
        }
    }
    Ok(())
}

struct Position<'a> {
    players: &'a [(&'a [u8], &'a [Meld])],
    observer: Option<u8>,
    current: u8,
    needs_tsumo: bool,
    pending_rinshan: bool,
    last_discard: Option<(u8, u8)>,
    done: bool,
}

fn validate(pos: &Position<'_>, event: &MjaiEvent, witness: Option<&[String]>) -> Result<()> {
    let np = pos.players.len();
    if pos.pending_rinshan {
        match event {
            MjaiEvent::Tsumo { actor, .. } => ensure!(*actor == pos.current as usize, "replacement draw for wrong actor"),
            MjaiEvent::Dahai { .. } => bail!("discard before replacement draw"),
            _ => {}
        }
    }
    // Our tile IDs and the models' aka flags represent one red per suit, not
    // four-aka rules with two indistinguishable 5pr IDs. Never claim support.
    match event {
        MjaiEvent::StartKyoku { tehais, .. } => {
            if let Some(seat) = pos.observer {
                if let Some(hand) = tehais.get(seat as usize) {
                    let known = hand.iter().filter(|s| s.as_str() != "?")
                        .map(|s| tile(s, np)).collect::<Result<Vec<_>>>()?;
                    single_red(known)?;
                }
            }
        }
        MjaiEvent::Tsumo { actor, pai } if Some(*actor as u8) == pos.observer => {
            let (hand, melds) = pos.players.get(*actor).ok_or_else(|| anyhow::anyhow!("invalid draw actor"))?;
            let t = tile(pai, np)?;
            single_red(hand.iter().copied().chain(melds.iter().flat_map(|m| m.tiles.iter().copied())).chain([t]))?;
        }
        MjaiEvent::Pon { pai, consumed, .. } | MjaiEvent::Chi { pai, consumed, .. } => {
            let tiles = consumed.iter().chain(std::iter::once(pai))
                .map(|s| tile(s, np)).collect::<Result<Vec<_>>>()?;
            single_red(tiles)?;
        }
        _ => {}
    }
    let (actor, consumed, added, target) = match event {
        MjaiEvent::Ankan { actor, consumed } => (*actor, consumed.as_slice(), None, None),
        MjaiEvent::Kan { actor, consumed, pai, target } => (*actor, consumed.as_slice(), Some(pai), Some(*target)),
        MjaiEvent::Kakan { actor, pai } => (*actor, witness.unwrap_or(&[]), Some(pai), None),
        _ => return Ok(()),
    };
    ensure!(!pos.done && actor < np, "kan outside active round or invalid actor");
    let (hand, melds) = pos.players[actor];
    let kakan = matches!(event, MjaiEvent::Kakan { .. });
    let kan_count = pos.players.iter().flat_map(|(_, ms)| ms.iter())
        .filter(|m| matches!(m.meld_type, MeldType::Ankan | MeldType::Daiminkan | MeldType::Kakan)).count();
    ensure!(kan_count < 4, "more than four kans");
    ensure!(melds.len() <= 4 && (kakan || melds.len() < 4), "too many melds");
    let mut taken = consumed.iter().map(|s| tile(s, np)).collect::<Result<Vec<_>>>()?;
    let mut all = taken.clone();
    let mut remove = taken.clone();
    if let Some(pai) = added { all.push(tile(pai, np)?); }
    if kakan {
        let t = *all.last().ok_or_else(|| anyhow::anyhow!("missing kakan tile"))?;
        let mut pons = melds.iter().filter(|m| m.meld_type == MeldType::Pon
            && m.tiles.first().is_some_and(|&p| p / 4 == t / 4));
        let pon = pons.next().ok_or_else(|| anyhow::anyhow!("kakan has no old pon"))?;
        ensure!(pons.next().is_none() && pon.opened && pon.tiles.len() == 3, "invalid old pon");
        ensure!(pon.tiles.iter().all(|&p| p < 136 && p / 4 == t / 4), "invalid old pon tiles");
        if witness.is_some() {
            ensure!(taken.len() == 3 && identities(&taken) == identities(&pon.tiles), "kakan consumed differs from old pon");
        }
        taken = pon.tiles.clone();
        all = taken;
        all.push(t);
        remove = vec![t];
    } else {
        ensure!(consumed.len() == if target.is_some() { 3 } else { 4 }, "invalid kan consumed count");
    }
    ensure!(all.len() == 4 && all.iter().all(|&t| t / 4 == all[0] / 4), "kan tiles differ");
    single_red(all.iter().copied())?;
    if let Some(target) = target {
        ensure!(target < np && target != actor, "invalid daiminkan target");
        ensure!(pos.last_discard.is_some_and(|(pid, t)| pid as usize == target
            && identity(t) == identity(*all.last().unwrap())), "daiminkan differs from last discard");
    } else if pos.observer == Some(actor as u8) {
        // Only our draw history is authoritative. Restores may omit an
        // opponent's hidden draw; public kan evidence must not be rejected
        // merely because that placeholder turn was absent.
        ensure!(pos.current as usize == actor && !pos.needs_tsumo, "kan before draw or out of turn");
    }
    // Hidden opponents contain placeholder raw 0 (and inflated lengths in the
    // dependency). Their PUBLIC meld evidence is checked, never their fake hand.
    if pos.observer == Some(actor as u8) {
        let expected = 14usize.checked_sub(3 * melds.len()).ok_or_else(|| anyhow::anyhow!("invalid meld count"))?;
        let before = if target.is_some() { expected - 1 } else { expected };
        ensure!(hand.len() == before, "kan hand size disagrees with melds");
        let mut remaining = identities(hand);
        for t in remove {
            let Some(i) = remaining.iter().position(|&h| h == identity(t)) else { bail!("kan consumed tile absent from own hand"); };
            remaining.remove(i);
        }
    }
    Ok(())
}

fn apply_four(state: &mut GameState, event: MjaiEvent) { state.apply_mjai_event(event); }
fn apply_three(state: &mut GameState3P, event: MjaiEvent) { crate::mjai_compat::apply_sanma_event(state, event); }

macro_rules! checked_adapter {
    ($name:ident, $ty:ty, $apply:ident) => {
        /// Validate atomically before applying; caller latches sync loss on Err.
        /// `witness` is kakan.consumed if the original schema supplied it.
        pub fn $name(state: &mut $ty, event: MjaiEvent, observer: Option<u8>, witness: Option<&[String]>) -> Result<()> {
            let players: Vec<_> = state.players.iter().map(|p| (p.hand.as_slice(), p.melds.as_slice())).collect();
            validate(&Position { players: &players, observer, current: state.current_player,
                needs_tsumo: state.needs_tsumo, pending_rinshan: state.needs_tsumo && state.is_after_kan, last_discard: state.last_discard, done: state.is_done }, &event, witness)?;
            let kan = matches!(event, MjaiEvent::Kan { .. } | MjaiEvent::Ankan { .. } | MjaiEvent::Kakan { .. });
            let rinshan = matches!(&event, MjaiEvent::Tsumo { actor, .. }
                if state.is_after_kan && state.needs_tsumo && *actor == state.current_player as usize);
            let clear_rinshan = matches!(event, MjaiEvent::Dahai { .. } | MjaiEvent::Tsumo { .. });
            $apply(state, event);
            if kan {
                state.drawn_tile = None;
                state.last_discard = None;
                state.current_claims.clear();
                state.active_players.clear();
                state.is_after_kan = true;
                state.is_rinshan_flag = false;
                // Keep pending_kan unset on replay; chankan uses its existing
                // explicit response window, not a permanently pending action.
            } else if clear_rinshan {
                state.is_rinshan_flag = rinshan;
                state.is_after_kan = false;
            }
            Ok(())
        }
    };
}
checked_adapter!(apply_4p, GameState, apply_four);
checked_adapter!(apply_3p, GameState3P, apply_three);
