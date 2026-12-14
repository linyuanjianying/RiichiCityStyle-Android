//! Four-player v4 adapter for Mortal's `PlayerState::single_player_tables`.
//! Derived from Equim-chan/Mortal (AGPLv3); see NOTICE-Mortal.

use crate::{mortal_obs::SpCandidate, state_features::MortalSeatView};
use mortal_sp::{
    algo::{agari::AgariCalculator, point::Point, shanten, sp::{CandidateColumn, InitState, SPCalculator}},
    tile::Tile,
};
use riichienv_core::{state::GameState, types::MeldType};

// The observation encoder expects physical tile IDs, not Mortal's 37 tile IDs.
fn raw(t: Tile) -> u8 {
    match t.as_u8() {
        34 => 16,
        35 => 52,
        36 => 88,
        37 => 0, // dummy discard in a draw-only row
        id => id * 4 + u8::from(matches!(id, 4 | 13 | 22)),
    }
}

fn tile(raw: u8) -> Tile {
    Tile::new_unchecked(match raw {
        16 => 34,
        52 => 35,
        88 => 36,
        t => t / 4,
    })
}

pub(crate) fn build_sp_candidates(view: &mut MortalSeatView, state: &GameState, seat: u8) {
    view.sp_best_required = None;
    view.sp_candidates.clear();
    view.max_ev = 0.;
    let me = &state.players[seat as usize];
    let remaining = if view.can_discard {
        view.tiles_left
    } else {
        let target = state.last_discard.map_or(0, |(pid, _)| (pid + 4 - seat) % 4);
        view.tiles_left.saturating_sub(4 - target)
    };
    let turns = remaining / 4;
    let mut hand = view.tehai;
    let len = hand.iter().sum::<u8>();
    let span = len / 3;
    if len > 14 || len % 3 != 1 + u8::from(view.can_discard)
        || view.dora_indicators.is_empty() || view.dora_indicators.len() > 5
        || view.tiles_seen.iter().zip(hand).any(|(&seen, n)| seen > 4 || seen < n)
    {
        return;
    }
    let cur_shanten = shanten::calc_all(&hand, span);
    let mut akas = view.akas_in_hand;
    let after_riichi = view.can_discard && (view.riichi_accepted[0]
        || (me.riichi_declared && state.riichi_pending_acceptance != Some(seat)));
    let forced = if after_riichi {
        let Some(t) = state.drawn_tile else { return };
        let Some(n) = hand[(t / 4) as usize].checked_sub(1) else { return };
        hand[(t / 4) as usize] = n;
        if tile(t).is_aka() { akas[(t / 36) as usize] = false; }
        Some(t)
    } else { None };

    let mut seen_red = [false; 3];
    for &t in me.hand.iter().chain(&view.dora_indicators)
        .chain(state.players.iter().flat_map(|p| &p.discards))
        .chain(state.players.iter().flat_map(|p| &p.melds).flat_map(|m| &m.tiles)) {
        if tile(t).is_aka() { seen_red[(t / 36) as usize] = true; }
    }
    let (mut chis, mut pons, mut minkans, mut ankans) = (vec![], vec![], vec![], vec![]);
    let mut fuuro_doras = 0;
    for m in &me.melds {
        let Some(&base) = m.tiles.iter().min() else { return };
        match m.meld_type {
            MeldType::Chi => &mut chis,
            MeldType::Pon => &mut pons,
            MeldType::Daiminkan | MeldType::Kakan => &mut minkans,
            MeldType::Ankan => &mut ankans,
        }.push(base / 4);
        for &t in &m.tiles {
            fuuro_doras += view.dora_factor[(t / 4) as usize] + u8::from(tile(t).is_aka());
        }
    }
    let indicators: Vec<_> = view.dora_indicators.iter().copied().map(tile).collect();
    let calculator = SPCalculator {
        tehai_len_div3: span,
        is_menzen: me.melds.iter().all(|m| !m.opened),
        chis: &chis, pons: &pons, minkans: &minkans, ankans: &ankans,
        bakaze: 27 + view.round_wind, jikaze: 27 + view.seat_wind,
        num_doras_in_fuuro: fuuro_doras, dora_indicators: &indicators,
        prefer_riichi: me.score >= 1000,
        calc_double_riichi: view.can_discard && me.discards.is_empty()
            && state.players.iter().all(|p| p.melds.is_empty()),
        calc_haitei: remaining % 4 == 0,
        sort_result: true, maximize_win_prob: false, calc_tegawari: false, calc_shanten_down: false,
    };
    let init = InitState { tehai: hand, akas_in_hand: akas, tiles_seen: view.tiles_seen, akas_seen: seen_red };
    let Ok(mut candidates) = calculator.calc_yonma(init, view.can_discard && !after_riichi, turns, cur_shanten) else {
        // On a winning hand or exhausted horizon Mortal encodes just the
        // minimum (no uradora) tsumo payment, even for a legal ron.
        if view.can_agari {
            let dealer = view.seat_wind == 0;
            let ron = !view.can_discard;
            let winning = if ron { state.last_discard.map(|(_, t)| t) } else { state.drawn_tile };
            let Some(t) = winning else { return };
            let point = if calculator.calc_double_riichi {
                Point::yakuman(dealer, 1)
            } else {
                let mut complete = view.tehai;
                let mut doras = view.doras_owned[0];
                if ron {
                    let id = (t / 4) as usize;
                    if complete[id] >= 4 { return }
                    complete[id] += 1;
                    doras += view.dora_factor[id] + u8::from(tile(t).is_aka());
                }
                let hans = u8::from(view.riichi_accepted[0] || (me.riichi_declared && state.riichi_pending_acceptance != Some(seat)))
                    + u8::from(me.double_riichi_declared) + u8::from(me.ippatsu_cycle)
                    + u8::from(view.tiles_left == 0 && (ron || !state.is_rinshan_flag))
                    + if ron { u8::from(state.pending_kan.is_some()) } else { u8::from(calculator.is_menzen) + u8::from(state.is_rinshan_flag) };
                let scorer = AgariCalculator {
                    tehai: &complete, is_menzen: calculator.is_menzen,
                    chis: &chis, pons: &pons, minkans: &minkans, ankans: &ankans,
                    bakaze: calculator.bakaze, jikaze: calculator.jikaze,
                    winning_tile: t / 4, is_ron: ron,
                };
                let Some(agari) = scorer.agari(hans, doras) else { return };
                agari.point(dealer)
            };
            view.max_ev = (point.tsumo_total(dealer) + point.tsumo_ko) as f32;
        }
        return;
    };
    if let (Some(t), Some(c)) = (forced, candidates.first_mut()) { c.tile = tile(t); }
    view.max_ev = candidates.first().and_then(|c| c.exp_values.first()).copied().unwrap_or_default();
    view.sp_best_required = candidates.iter().max_by(|a,b| a.cmp(b, CandidateColumn::NotShantenDown)).map(|c| raw(c.tile));
    view.sp_candidates = candidates.into_iter().map(|c| SpCandidate {
        tile: raw(c.tile), shanten_down: c.shanten_down,
        required_tiles: c.required_tiles.iter().map(|r| raw(r.tile)).collect(),
        tenpai_probs: c.tenpai_probs.to_vec(), win_probs: c.win_probs.to_vec(), exp_values: c.exp_values.to_vec(),
    }).collect();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn late_response_counts_relative_draws_and_live_waits() {
        let mut state = GameState::new(0, true, Some(1), 0, Default::default());
        // 123456789m 123p E, waiting on one of three unseen Easts.
        let mut v = MortalSeatView::default();
        v.can_discard = false;
        for t in (0..12).chain([27]) { v.tehai[t] = 1; }
        v.tiles_seen = v.tehai;
        v.dora_indicators.push(132);
        v.tiles_seen[33] += 1;
        v.tiles_left = 5;
        state.last_discard = Some((3, 132));
        build_sp_candidates(&mut v, &state, 0);
        assert_eq!(v.sp_candidates.len(), 1);
        let c = &v.sp_candidates[0];
        assert_eq!(c.required_tiles, [108]);
        assert_eq!(c.tenpai_probs, [1.]);
        assert!((c.win_probs[0] - 3. / 122.).abs() < 1e-6);
        assert_eq!(v.max_ev, c.exp_values[0]);
        state.last_discard = Some((1, 132));
        build_sp_candidates(&mut v, &state, 0);
        assert!(v.sp_candidates.is_empty());
        assert_eq!(v.max_ev, 0.);
    }
}