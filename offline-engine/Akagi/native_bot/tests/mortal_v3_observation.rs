//! Contract regressions for Mortal 0cff2b52982be5b1163aa9a62fb01f03ce91e0d2.
//! Offsets/widths come from libriichi/src/state/obs_repr.rs and consts.rs,
//! independently of native_bot's Layout, cursor, and channel constants.
//! RBF expectations are fixed evaluations of the upstream parameters, not a
//! second implementation of IntegerEncoder. Synthetic views isolate encoding
//! from the still-incomplete GameState -> MortalSeatView derivation.
#![cfg(feature = "infer")]

use native_bot::mortal::{encode_mortal_obs_4p, mortal_action_index};
use native_bot::mortal_obs::{
    encode_mortal_obs, encode_mortal_obs_v3, encode_mortal_obs_with, KawaItem, Layout,
    SpCandidate,
};
use native_bot::state_features::MortalSeatView;
use riichienv_core::{
    action::{Action, ActionType, Phase},
    rule::GameRule,
    state::GameState,
};

const WIDTH: usize = 34;
const V3_ROWS: usize = 934;
const SCORE: usize = 7;
const HONBA: usize = 55;
const KYOTAKU: usize = 57;
const OWNED: usize = 752;
const UNSEEN: usize = 764;
const CALL: usize = 916;
const DISCARD: usize = 919;
const LAST: usize = 933;

fn row(obs: &[f32], channel: usize) -> &[f32] {
    &obs[channel * WIDTH..(channel + 1) * WIDTH]
}

fn assert_value(actual: f32, expected: f32, channel: usize, tile: usize) {
    // Relative tolerance also protects tiny, nonzero RBFs against accidental
    // clamping to zero; exact zero is required when upstream underflows.
    let tolerance = expected.abs() * 3.0e-6;
    assert!(
        actual.is_finite() && (actual - expected).abs() <= tolerance,
        "channel {channel}, tile {tile}: {actual:?} != {expected:?}"
    );
}

fn assert_plane(obs: &[f32], channel: usize, expected: f32) {
    for (tile, &actual) in row(obs, channel).iter().enumerate() {
        assert_value(actual, expected, channel, tile);
    }
}

fn assert_planes(obs: &[f32], first: usize, expected: &[f32]) {
    for (offset, &value) in expected.iter().enumerate() {
        assert_plane(obs, first + offset, value);
    }
}

fn assert_tiles(obs: &[f32], channel: usize, tiles: &[usize]) {
    for (tile, &actual) in row(obs, channel).iter().enumerate() {
        assert_eq!(actual, f32::from(tiles.contains(&tile)), "row {channel}, tile {tile}");
    }
}

#[test]
fn v3_budget_and_populated_anchors_match_the_upstream_934_by_34_contract() {
    // (section, independent width, expected exclusive end). The final action
    // row is exercised below, so allocating/padding 934 empty rows cannot pass.
    let sections = [
        ("hand and red fives", 4 + 3, 7),
        ("four score blocks", 4 * (1 + 9), 47),
        ("rank and kyoku", 4 + 4, 55),
        ("honba and kyotaku RBF", 2 + 2, 59),
        ("winds and round progress", 2 + 1, 62),
        ("dora indicators", 4 + 3, 69),
        ("self river and decay", (6 + 18) * 4 + 1, 166),
        ("other rivers and decay", 3 * ((6 + 18) * 8 + 3), 751),
        ("tiles left", 1, 752),
        ("doras owned", 4 * (1 + 2), 764),
        ("doras unseen", 1 + 3, 768),
        ("river overview", 4 * (4 + 3), 796),
        ("open melds", 4 * 4 * 5, 876),
        ("concealed kans", 4, 880),
        ("tiles seen", 1, 881),
        ("last tedashi and riichi discards", 2 * 3 * 3, 899),
        ("others' riichi flags", 3 + 3, 905),
        ("waits and furiten", 1 + 1, 907),
        ("shanten one hot", 7, 914),
        ("own riichi and kan selection", 1 + 1, 916),
        ("last call tile, red, dora", 3, 919),
        ("discard masks", 5, 924),
        ("riichi", 1, 925),
        ("chi, pon, daiminkan", 3 + 1 + 1, 930),
        ("ankan, kakan, agari, ryukyoku", 1 + 1 + 1 + 1, 934),
    ];
    let mut total = 0;
    for (name, width, end) in sections {
        total += width;
        assert_eq!(total, end, "upstream section {name}");
    }
    assert_eq!(total, V3_ROWS);

    let mut view = MortalSeatView::default();
    view.tehai[33] = 4;
    view.akas_in_hand = [true, false, true];
    view.rank = 2;
    view.kyoku = 3;
    view.round_wind = 1;
    view.seat_wind = 2;
    view.dora_indicators = vec![16]; // raw red 5m
    view.tiles_left = 23;
    view.tiles_seen[33] = 3;
    view.waits[30] = true;
    view.shanten = 4;
    view.can_ryukyoku = true;
    let obs = encode_mortal_obs_v3(&view);
    assert_eq!(obs.len(), 934 * 34);
    for channel in 0..4 {
        assert_tiles(&obs, channel, &[33]);
    }
    assert_planes(&obs, 4, &[1.0, 0.0, 1.0]);
    assert_planes(&obs, 47, &[0.0, 0.0, 1.0, 0.0]);
    assert_planes(&obs, 51, &[0.0, 0.0, 0.0, 1.0]);
    assert_tiles(&obs, 59, &[28]);
    assert_tiles(&obs, 60, &[29]);
    assert_plane(&obs, 61, 1.0);
    assert_tiles(&obs, 62, &[4]);
    assert_planes(&obs, 66, &[1.0, 0.0, 0.0]);
    assert_plane(&obs, 751, 0.33333334);
    assert_eq!(row(&obs, 880)[33], 0.75);
    assert_tiles(&obs, 905, &[30]);
    assert_planes(&obs, 907, &[0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0]);
    assert_plane(&obs, LAST, 1.0);
    assert!(obs.iter().all(|v| (0.0..=1.0).contains(v)));
}

#[test]
fn score_rbf_uses_raw_score_and_integer_hundreds_before_encoding() {
    let mut view = MortalSeatView::default();
    view.scores = [25_000, 60_000, 24_999, 125_000];
    let obs = encode_mortal_obs_v3(&view);
    assert_planes(&obs, SCORE, &[
        0.25, 0.00033546263, 0.011108996, 0.13533528, 0.60653067,
        1.0, 0.60653067, 0.13533528, 0.011108996, 0.00033546263,
    ]);
    // 600 > RBF cap 500: the last center is still 450, not 500/600.
    assert_planes(&obs, SCORE + 10, &[
        0.6, 5.3110923e-27, 1.9287499e-22, 2.5767572e-18, 1.2664166e-14,
        2.2897349e-11, 1.5229979e-8, 3.7266532e-6, 0.00033546263, 0.011108996,
    ]);
    // 24_999 / 100 is 249, not 249.99 or a rounded 250.
    assert_planes(&obs, SCORE + 20, &[
        0.24999, 0.00036332966, 0.01179358, 0.14083025, 0.6186597,
        0.9998, 0.59440166, 0.1300027, 0.010459967, 0.0003096091,
    ]);
    assert_planes(&obs, SCORE + 30, &[1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]);
}

#[test]
fn negative_score_is_cast_to_usize_before_dividing_by_100() {
    let mut view = MortalSeatView::default();
    view.scores = [-1, -99, -100, 0];
    let obs = encode_mortal_obs_v3(&view);
    // (-1 / 100) as usize would be zero, incorrectly producing the same RBF
    // as the fourth score. Upstream's (-1 as usize) / 100 underflows all RBFs.
    for first in [SCORE, SCORE + 10, SCORE + 20] {
        assert_planes(&obs, first, &[0.0; 10]);
    }
    assert_plane(&obs, SCORE + 30, 0.0);
    assert_plane(&obs, SCORE + 31, 0.60653067);
    assert_plane(&obs, SCORE + 39, 2.5767572e-18);
}

#[test]
fn honba_and_kyotaku_rbf_have_no_rescale_plane_and_do_not_clamp() {
    let mut view = MortalSeatView::default();
    for (count, expected) in [
        (0, [0.60653067, 0.13533528]),
        (2, [1.0, 0.60653067]),
        (6, [0.13533528, 0.60653067]),
        (8, [0.011108996, 0.13533528]),
        (10, [0.00033546263, 0.011108996]),
    ] {
        view.honba = count;
        view.kyotaku = count as u32;
        let obs = encode_mortal_obs_v3(&view);
        assert_planes(&obs, HONBA, &expected);
        assert_planes(&obs, KYOTAKU, &expected);
        assert_tiles(&obs, 59, &[27]);
    }
}

#[test]
fn dora_rbf_uses_raw_counts_but_rescaled_planes_still_cap() {
    let mut view = MortalSeatView::default();
    view.doras_owned = [0, 4, 12, 16];
    view.dora_indicators = vec![0, 4, 8, 12, 16];
    let obs = encode_mortal_obs_v3(&view);
    assert_planes(&obs, OWNED, &[
        0.0, 0.60653067, 0.13533528,
        0.33333334, 1.0, 0.60653067,
        1.0, 0.13533528, 0.60653067,
        1.0, 0.011108996, 0.13533528,
    ]);
    assert_planes(&obs, UNSEEN, &[1.0, 0.011108996, 0.13533528, 0.60653067]);

    // Five indicators * four copies + three reds - six visible dora = 17.
    view.doras_seen = 6;
    assert_planes(&encode_mortal_obs_v3(&view), UNSEEN,
        &[0.73913044, 0.14749092, 0.63288474, 0.99905527]);

    // Deliberately synthetic six-indicator input probes IntegerEncoder's
    // beyond-cap behavior: 27 unseen. This is not a legal-round fixture.
    view.dora_indicators.push(20);
    view.doras_seen = 0;
    assert_planes(&encode_mortal_obs_v3(&view), UNSEEN,
        &[1.0, 0.0010820234, 0.02642961, 0.23749276]);
}

#[test]
fn last_call_context_and_final_action_masks_have_fixed_v3_offsets() {
    let mut view = MortalSeatView::default();
    view.last_kawa_tile = Some(KawaItem {
        tile: 13, is_aka: true, is_dora: false, ..Default::default()
    });
    view.dora_factor[13] = 2;
    assert_planes(&encode_mortal_obs_v3(&view), CALL, &[0.0; 3]);
    view.can_pass = true;
    view.discard_candidates = vec![16, 17, 132];
    view.keep_shanten_discards = vec![17];
    view.next_shanten_discards = vec![132];
    view.unconditional_tenpai_discards = vec![16];
    view.shanten = 1;
    view.riichi_declared[0] = true;
    view.can_riichi = true;
    view.can_chi_low = true;
    view.can_chi_high = true;
    view.can_daiminkan = true;
    view.can_ankan = true;
    view.ankan_candidates = vec![16];
    view.can_kakan = true;
    view.kakan_candidates = vec![132];
    view.can_agari = true;
    view.can_ryukyoku = true;
    let obs = encode_mortal_obs_v3(&view);
    assert_tiles(&obs, CALL, &[13]);
    assert_planes(&obs, CALL + 1, &[1.0, 1.0]);
    assert_tiles(&obs, DISCARD, &[4, 33]);
    assert_tiles(&obs, DISCARD + 1, &[4]);
    assert_tiles(&obs, DISCARD + 2, &[33]);
    assert_tiles(&obs, DISCARD + 3, &[4]);
    assert_planes(&obs, 923, &[1.0, 1.0, 1.0, 0.0, 1.0, 0.0, 1.0]);
    assert_tiles(&obs, 930, &[4]);
    assert_tiles(&obs, 931, &[33]);
    assert_planes(&obs, 932, &[1.0, 1.0]);
    assert_eq!(obs.len(), (LAST + 1) * WIDTH);

    view.can_chi_low = false;
    view.can_chi_mid = true;
    view.can_chi_high = false;
    view.can_pon = true;
    view.can_daiminkan = false;
    view.can_ankan = false;
    view.can_kakan = false;
    view.can_agari = false;
    view.can_ryukyoku = false;
    view.can_discard = false;
    let obs = encode_mortal_obs_v3(&view);
    assert_planes(&obs, DISCARD, &[0.0; 5]);
    assert_planes(&obs, 925, &[0.0, 1.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0]);
}

fn add_sp(view: &mut MortalSeatView) {
    view.max_ev = 15_000.0;
    view.sp_best_required = Some(16);
    view.sp_candidates = vec![SpCandidate {
        tile: 16,
        shanten_down: false,
        required_tiles: vec![36, 132],
        tenpai_probs: vec![0.5; 17],
        win_probs: vec![0.25; 17],
        exp_values: vec![7_500.0; 17],
    }];
}

#[test]
fn v3_has_no_sp_tail_in_either_discard_or_response_context() {
    for can_discard in [false, true] {
        let mut view = MortalSeatView::default();
        view.can_discard = can_discard;
        let before = encode_mortal_obs_v3(&view);
        let v4_before = encode_mortal_obs(&view);
        add_sp(&mut view);
        assert_eq!(encode_mortal_obs_v3(&view), before, "SP leaked into v3");
        let v4_after = encode_mortal_obs(&view);
        assert_eq!(v4_after.len(), 1012 * WIDTH);
        assert_eq!(&v4_before[..889 * WIDTH], &v4_after[..889 * WIDTH]);
        assert_ne!(&v4_before[889 * WIDTH..], &v4_after[889 * WIDTH..]);
        assert_eq!(row(&v4_after, 1011)[4], 0.5);
    }
}

#[test]
fn four_player_v4_and_775_sanma_keep_their_values_offsets_and_sp_tail() {
    for (players, layout, rows, honba, owned, unseen, last, sp) in [
        (4, Layout::V4, 1012, 23, 718, 722, 888, 961),
        (3, Layout::SANMA, 775, 19, 519, 523, 651, 724),
    ] {
        let mut view = MortalSeatView::default();
        view.n_players = players;
        view.scores = [25_000, 60_000, -99, 125_000];
        view.honba = 8;
        view.kyotaku = 12;
        view.doras_owned = [0, 4, 12, 16];
        view.dora_indicators = vec![0];
        view.doras_seen = 2;
        view.can_ryukyoku = true;
        add_sp(&mut view);
        let obs = encode_mortal_obs_with(&view, layout);
        assert_eq!(obs.len(), rows * WIDTH);
        let scores: &[f32] = if players == 4 {
            &[0.25, 0.8333333, 0.6, 1.0, 0.0, 0.0, 1.0, 1.0]
        } else {
            &[0.23809524, 0.625, 0.5714286, 1.0, 0.0, 0.0]
        };
        assert_planes(&obs, SCORE, scores);
        assert_planes(&obs, honba, &[0.8, 1.0]);
        assert_planes(&obs, owned, &[0.0, 0.33333334, 1.0, 1.0]);
        assert_plane(&obs, unseen, 0.2173913);
        assert_plane(&obs, last, 1.0);
        assert_planes(&obs, last + 1, if players == 4 { &[0.15, 0.5] } else { &[0.14285715, 0.375] });
        for (offset, value) in [(0, 0.5), (17, 0.25), (34, 0.5)] {
            for turn in 0..17 {
                assert_eq!(row(&obs, sp + offset + turn)[4], value);
                assert_eq!(row(&obs, sp + offset + turn)[33], 0.0);
            }
        }
        assert_eq!(sp + 51, rows);
    }
}

#[test]
fn live_dora_counts_include_reds_duplicates_and_count_a_called_tile_once() {
    use riichienv_core::types::{Meld, MeldType};
    let mut state = GameState::new(0, true, Some(934), 1, GameRule::default());
    for player in &mut state.players {
        player.hand.clear();
        player.melds.clear();
        player.discards.clear();
    }
    state.players[2].hand = vec![17, 52, 0, 4, 8, 36, 40, 44, 72, 76, 80, 108, 112];
    state.players[1].melds.push(Meld::new(
        MeldType::Pon, vec![16, 18, 19], true, 3, Some(16),
    ));
    state.players[3].discards = vec![16];
    // Duplicate 4m indicators: every 5m is worth two dora, plus aka.
    state.wall.dora_indicators = vec![12, 13];
    let view = MortalSeatView::from_state(&state, 2);
    assert_eq!(view.tiles_seen[4], 4);
    assert_eq!(view.dora_factor[4], 2);
    assert_eq!(view.doras_owned, [3, 0, 0, 7]);
    assert_eq!(view.doras_seen, 10); // Four 5m * 2 + red 5m + red 5p.
    assert_eq!(view.kawa_overview[1], vec![16]); // Raw identity survives rotation.
    let obs = encode_mortal_obs_v3(&view);
    assert_plane(&obs, UNSEEN, 1.0 / 23.0);
    assert_eq!(row(&obs, 775)[4], 1.0); // Right-hand opponent's raw red 5m river.
    assert_plane(&obs, 779, 1.0);
}

#[test]
fn live_owned_dora_keeps_raw_above_cap_counts_for_v3_rbf() {
    let mut state = GameState::new(0, true, Some(934), 1, GameRule::default());
    for player in &mut state.players { player.hand.clear(); }
    state.players[0].hand = vec![16, 17, 18, 19, 0, 4, 8, 36, 40, 44, 72, 76, 80];
    state.wall.dora_indicators = vec![12, 13, 14, 15];
    let view = MortalSeatView::from_state(&state, 0);
    assert_eq!(view.doras_owned[0], 17); // Four dora each, plus the red five.
    assert_eq!(view.doras_seen, 17);
    let obs = encode_mortal_obs_v3(&view);
    assert_plane(&obs, OWNED, 1.0); // Rescale caps, RBF does not.
    assert_plane(&obs, OWNED + 2, 0.07955951);
}

#[test]
#[should_panic(expected = "Mortal v3 requires a four-player view")]
fn v3_rejects_a_sanma_view() {
    let mut view = MortalSeatView::default();
    view.n_players = 3;
    encode_mortal_obs_v3(&view);
}

fn route_state() -> GameState {
    let mut state = GameState::new(0, true, Some(934), 1, GameRule::default());
    for (player, score) in state.players.iter_mut().zip([10_000, 24_999, 25_000, 60_000]) {
        player.hand.clear();
        player.score = score;
    }
    // Seat two exercises relative seat rotation; eleven terminal/honor kinds
    // make the final ryukyoku plane observable through real legal actions.
    state.players[2].hand = vec![0, 16, 32, 36, 52, 68, 72, 88, 104, 108, 112, 116, 120, 132];
    state.current_player = 2;
    state.oya = 1;
    state.kyoku_idx = 2;
    state.honba = 8;
    state.riichi_sticks = 10;
    state.drawn_tile = Some(132);
    state.wall.dora_indicators = vec![28];
    state
}

#[test]
fn four_player_934_route_uses_v3_values_rotated_seats_and_legal_actions() {
    let mut state = route_state();
    let expected_legal = state.get_observation(2).legal_actions_method();
    let view = MortalSeatView::from_state(&state, 2).with_legal_actions(&mut state, 2);
    let (v3, legal) = encode_mortal_obs_4p(&mut state, 2, 934);
    assert_eq!(v3.len(), 934 * 34);
    assert_eq!(v3, encode_mortal_obs_v3(&view));
    assert_eq!(legal, expected_legal);
    assert!(legal.iter().any(|a| a.action_type == ActionType::Discard));
    assert!(legal.iter().any(|a| a.action_type == ActionType::KyushuKyuhai));
    // Fixed upstream features prevent a shared fallback/empty buffer from
    // satisfying only the direct-encoder comparison above.
    assert_plane(&v3, SCORE, 0.25);
    assert_plane(&v3, SCORE + 5, 1.0);
    assert_plane(&v3, SCORE + 10, 0.6);
    assert_planes(&v3, HONBA, &[0.011108996, 0.13533528]);
    assert_planes(&v3, KYOTAKU, &[0.00033546263, 0.011108996]);
    assert_tiles(&v3, 60, &[28]);
    assert_plane(&v3, LAST, 1.0);

    let (v4, legal_v4) = encode_mortal_obs_4p(&mut state, 2, 1012);
    assert_eq!(v4.len(), 1012 * 34);
    assert_eq!(v4, encode_mortal_obs(&view));
    assert_eq!(legal_v4, legal);
    assert_plane(&v4, SCORE + 1, 0.8333333);
    assert_plane(&v4, 888, 1.0);
    assert_ne!(v3, v4[..934 * 34], "934 must not truncate a v4 buffer");
}

#[test]
fn four_player_934_response_preserves_call_planes_and_the_final_pass_action() {
    let mut state = route_state();
    state.players[2].hand = vec![17, 18, 0, 4, 8, 36, 40, 44, 72, 76, 80, 108, 112];
    state.phase = Phase::WaitResponse;
    state.current_player = 1;
    state.active_players = vec![2];
    state.drawn_tile = None;
    state.is_first_turn = false;
    state.last_discard = Some((1, 16));
    state.wall.dora_indicators = vec![12]; // 4m -> 5m, including red 5m
    state.current_claims.insert(2, vec![
        Action::new(ActionType::Pon, Some(16), vec![17, 18], Some(2)),
    ]);
    let expected_legal = state.get_observation(2).legal_actions_method();
    let view = MortalSeatView::from_state(&state, 2).with_legal_actions(&mut state, 2);
    let (obs, legal) = encode_mortal_obs_4p(&mut state, 2, 934);
    assert_eq!(obs, encode_mortal_obs_v3(&view));
    assert_eq!(legal, expected_legal);
    assert_tiles(&obs, CALL, &[4]);
    assert_planes(&obs, CALL + 1, &[1.0, 1.0]);
    assert_planes(&obs, DISCARD, &[0.0; 5]);
    assert_planes(&obs, 925, &[0.0, 0.0, 0.0, 1.0, 0.0]);
    assert_plane(&obs, LAST, 0.0);
    let mut mask = [false; 46];
    for action in &legal {
        mask[mortal_action_index(action, 4).expect("supported 4p action")] = true;
    }
    let set: Vec<_> = mask.iter().enumerate().filter_map(|(i, &on)| on.then_some(i)).collect();
    assert_eq!(set, vec![41, 45]); // pon and pass; 45 is ACTION_SPACE - 1.
}
