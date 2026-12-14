#![cfg(feature = "infer")]

use native_bot::state_features::MortalSeatView;
use riichienv_core::{rule::GameRule, state::GameState};

fn state() -> GameState {
    GameState::new(0, true, Some(0), 0, GameRule::default())
}

#[test]
fn rank_breaks_ties_by_absolute_seat() {
    let mut st = state();
    st.oya = 2;
    for (scores, ranks) in [
        ([25000; 4], [0, 1, 2, 3]),
        ([25000, 25000, 30000, 20000], [1, 2, 0, 3]),
    ] {
        for (player, score) in st.players.iter_mut().zip(scores) {
            player.score = score;
        }
        assert_eq!(
            [0, 1, 2, 3].map(|s| MortalSeatView::from_state(&st, s).rank),
            ranks
        );
    }
}

#[test]
fn pending_reach_does_not_hide_another_players_accepted_reach() {
    let mut st = state();
    st.players[1].riichi_declared = true;
    st.players[0].riichi_stage = true;
    let view = |st: &GameState| MortalSeatView::from_state(st, 3);
    assert_eq!(view(&st).riichi_declared, [false, true, true, false]);
    assert_eq!(view(&st).riichi_accepted, [false, false, true, false]);

    st.players[0].riichi_stage = false;
    st.players[0].riichi_declared = true;
    st.riichi_pending_acceptance = Some(0);
    assert_eq!(view(&st).riichi_accepted, [false, false, true, false]);
    st.riichi_pending_acceptance = None;
    assert_eq!(view(&st).riichi_accepted, [false, true, true, false]);
}

#[test]
fn tiles_left_excludes_dead_wall_and_preserves_pre_draw_count() {
    let mut st = state();
    for remaining in [70, 69, 38, 1, 0] {
        st.wall.tiles.resize(remaining as usize + 14, 0);
        st.wall.drawable_count = remaining;
        assert_eq!(MortalSeatView::from_state(&st, 0).tiles_left, remaining);
    }
}

#[test]
fn improving_draw_uses_pre_draw_shanten_for_discard_quality() {
    let mut st = state();
    // 123m 123p 123s EE W C, draw W: discard C to reach tenpai.
    st.players[0].hand = vec![0, 4, 8, 36, 40, 44, 72, 76, 80, 108, 109, 116, 132, 117];
    st.current_player = 0;
    st.active_players = vec![0];
    st.drawn_tile = Some(117);
    let view = MortalSeatView::from_state(&st, 0).with_legal_actions(&mut st, 0);
    assert_eq!(view.shanten, 1);
    assert_eq!(view.next_shanten_discards, [132]);
    assert!(view.keep_shanten_discards.iter().any(|t| t / 4 == 29));
}

#[test]
fn opening_river_slots_follow_dealer_relative_to_viewer() {
    let mut st = state();
    for (pid, player) in st.players.iter_mut().enumerate() {
        player.discards = vec![4 * pid as u8];
    }
    for dealer in 0..4 {
        st.oya = dealer;
        for seat in 0..4 {
            let view = MortalSeatView::from_state(&st, seat);
            let mut before_dealer = true;
            for r in 0..4 {
                let pid = (seat as usize + r) % 4;
                before_dealer &= pid != dealer as usize;
                let river = &view.kawa[r];
                assert_eq!(river.len(), 1 + usize::from(before_dealer));
                assert_eq!(river[0].is_none(), before_dealer);
                assert_eq!(river.last().unwrap().as_ref().unwrap().tile, pid);
                assert_eq!(view.kawa_overview[r], [4 * pid as u8]);
            }
        }
    }
}
