//! Regressions for physical red identity, atomic validation and rinshan gates.
#![cfg(feature = "infer")]
#[path = "common/red5_kan.rs"]
mod matrix;
use native_bot::{adapt, defaults, kan, mjai_compat::parse_line, mortal};
use riichienv_core::{action::{ActionType, Phase}, replay::MjaiEvent, state::GameState, state_3p::GameState3P};
use serde_json::{json, Value};

enum State { Four(GameState), Three(GameState3P) }
impl State {
    fn new(np: u8) -> Self {
        if np == 4 { Self::Four(GameState::new(0, true, None, 0, Default::default())) }
        else { Self::Three(GameState3P::new(0, true, None, 0, Default::default())) }
    }
    fn apply(&mut self, v: &Value) -> anyhow::Result<()> {
        let line = v.to_string();
        let witness = kan::kakan_consumed(&line)?;
        match self {
            Self::Four(s) => kan::apply_4p(s, parse_line(&line, 4).unwrap(), Some(0), witness.as_deref()),
            Self::Three(s) => kan::apply_3p(s, parse_line(&line, 3).unwrap(), Some(0), witness.as_deref()),
        }
    }
    fn fingerprint(&self) -> String {
        match self { Self::Four(s) => format!("{s:?}"), Self::Three(s) => format!("{s:?}") }
    }
    fn check_waiting(&mut self) {
        macro_rules! check { ($s:expr, $adapt:path, $mortal:path, $channels:expr) => {{
            let s = $s;
            assert!(s.needs_tsumo && s.is_after_kan);
            assert_eq!(s.drawn_tile, None);
            assert!(s.active_players.is_empty() && s.current_claims.is_empty());
            assert_eq!(s.last_discard, None);
            assert!($adapt(s, 0).1.is_empty());
            assert!($mortal(s, 0, $channels).1.is_empty());
        }}; }
        match self {
            Self::Four(s) => {
                check!(&mut *s, adapt::obs_and_legal_4p, mortal::encode_mortal_obs_4p, 1012);
                assert!(mortal::encode_mortal_obs_4p(s, 0, 934).1.is_empty());
            }
            Self::Three(s) => { check!(s, adapt::obs_and_legal_3p, mortal::encode_mortal_obs_3p, 775); }
        }
    }
    fn check_rinshan(&mut self, actor: u8) {
        macro_rules! check { ($s:expr, $mortal:path, $channels:expr, $np:expr) => {{
            let s = $s;
            assert!(!s.needs_tsumo && s.is_rinshan_flag && !s.is_after_kan);
            if actor == 0 {
                let (obs, legal) = $mortal(s, 0, $channels);
                assert_eq!(obs.len(), $channels * 34);
                assert!(obs.iter().all(|v| v.is_finite()));
                assert!(!legal.is_empty());
                let mut mask = vec![false; if $np == 4 { 46 } else { 44 }];
                for a in &legal { mask[mortal::mortal_action_index(a, $np).expect("mapped native action")] = true; }
                for (i, &set) in mask.iter().enumerate() {
                    assert_eq!(set, legal.iter().any(|a| mortal::mortal_action_index(a, $np) == Some(i)));
                }
            }
        }}; }
        match self {
            Self::Four(s) => check!(s, mortal::encode_mortal_obs_4p, 1012, 4),
            Self::Three(s) => check!(s, mortal::encode_mortal_obs_3p, 775, 3),
        }
    }
}

#[test]
fn thirty_legal_red_kan_cases_wait_for_rinshan_and_resume() {
    let cases = matrix::cases();
    assert_eq!(cases.len(), 30);
    for c in cases {
        let mut state = State::new(c.players);
        let mut engine = defaults::engine(c.players, 0).unwrap();
        for event in c.events() {
            state.apply(&event).unwrap();
            assert!(engine.feed_line(&event.to_string()), "{event}");
        }
        assert!(!engine.is_sync_lost());
        state.check_waiting();
        assert!(engine.decide().unwrap().is_none());
        assert!(engine.reach_discard().is_none());
        // Dora alone is not a draw and must not resurrect the pre-kan decision.
        let dora = json!({"type":"dora", "dora_marker":"8s"});
        state.apply(&dora).unwrap();
        assert!(engine.feed_line(&dora.to_string()));
        state.check_waiting();
        assert!(engine.decide().unwrap().is_none());
        let draw = json!({"type":"tsumo", "actor":c.actor, "pai":if c.actor == 0 { "C" } else { "?" }});
        state.apply(&draw).unwrap();
        assert!(engine.feed_line(&draw.to_string()));
        state.check_rinshan(c.actor);
        assert_eq!(engine.decide().unwrap().is_some(), c.actor == 0);
    }
}

#[test]
fn bad_kan_is_atomic_latched_and_only_a_new_round_recovers() {
    for np in [4, 3] {
        let c = matrix::Case { players:np, suit:"p", actor:0, kind:"ankan" };
        let mut events = c.events();
        events.pop();
        let bad = [
            json!({"type":"ankan", "actor":0, "consumed":[]}),
            json!({"type":"ankan", "actor":0, "consumed":["5p","5p","5p"]}),
            json!({"type":"ankan", "actor":0, "consumed":["5p","5p","5p","5p"]}),
            json!({"type":"ankan", "actor":0, "consumed":["5pr","5pr","5p","5p"]}),
            json!({"type":"ankan", "actor":0, "consumed":["5p","5p","5pr","6p"]}),
            json!({"type":"ankan", "actor":np, "consumed":["5p","5p","5pr","5p"]}),
            json!({"type":"ankan", "actor":0, "consumed":["5p","5p","5pr","5pJUNK"]}),
            json!({"type":"kakan", "actor":0, "pai":"5pr", "consumed":["5p","5p","5p"]}),
            json!({"type":"daiminkan", "actor":0, "target":np, "pai":"5pr", "consumed":["5p","5p","5p"]}),
        ];
        for event in bad {
            let mut state = State::new(np);
            let mut engine = defaults::engine(np, 0).unwrap();
            for e in &events { state.apply(e).unwrap(); assert!(engine.feed_line(&e.to_string())); }
            assert!(engine.decide().unwrap().is_some(), "precondition: an old decision exists");
            let before = state.fingerprint();
            assert!(state.apply(&event).is_err(), "{event}");
            assert_eq!(state.fingerprint(), before, "validation must precede mutation");
            assert!(!engine.feed_line(&event.to_string()), "{event}");
            assert!(engine.is_sync_lost());
            assert!(engine.decide().unwrap().is_none() && engine.reach_discard().is_none());
            assert!(!engine.feed_line(r#"{"type":"tsumo","actor":0,"pai":"C"}"#));
            assert!(engine.is_sync_lost());
            assert!(engine.feed_line(&events[0].to_string()));
            assert!(!engine.is_sync_lost());
        }
    }
}

#[test]
fn kakan_consumed_witness_and_old_pon_red_identity_are_checked() {
    for np in [4, 3] {
        let c = matrix::Case { players:np, suit:"p", actor:1, kind:"kakan" };
        let mut events = c.events();
        let correct = events.pop().unwrap();
        for consumed in [json!([]), json!(["5p","5p","5pr"]), json!(["5p","5p","6p"]), Value::Null] {
            let mut state = State::new(np);
            let mut engine = defaults::engine(np, 0).unwrap();
            for e in &events { state.apply(e).unwrap(); assert!(engine.feed_line(&e.to_string())); }
            let mut bad = correct.clone(); bad["consumed"] = consumed;
            let before = state.fingerprint();
            assert!(state.apply(&bad).is_err());
            assert_eq!(before, state.fingerprint());
            assert!(!engine.feed_line(&bad.to_string()));
            assert!(engine.is_sync_lost());
        }
    }
}

#[test]
fn standalone_empty_ankan_feed_no_longer_creates_a_panicking_meld() {
    for np in [4, 3] {
        let mut engine = defaults::engine(np, 0).unwrap();
        for e in (matrix::Case { players:np, suit:"p", actor:0, kind:"ankan" }).events().into_iter().take(2) {
            assert!(engine.feed_line(&e.to_string()));
        }
        engine.feed(MjaiEvent::Ankan { actor:0, consumed:vec![] });
        assert!(engine.is_sync_lost());
        assert!(engine.decide().unwrap().is_none());
    }
}

#[test]
fn duplicate_red_fives_are_explicitly_unsupported_not_coerced_to_one() {
    for np in [4, 3] {
        let mut opening = matrix::Case { players:np, suit:"p", actor:0, kind:"ankan" }.events().remove(0);
        opening["tehais"][0][0] = json!("5pr");
        opening["tehais"][0][1] = json!("5pr");
        let mut state = State::new(np);
        let before = state.fingerprint();
        let error = state.apply(&opening).unwrap_err().to_string();
        assert!(error.contains("multiple red fives"));
        assert_eq!(before, state.fingerprint());
        let mut engine = defaults::engine(np, 0).unwrap();
        assert!(!engine.feed_line(&opening.to_string()));
        assert!(engine.is_sync_lost());
    }
}

#[test]
fn another_players_robable_kakan_keeps_ron_and_pass_response_window() {
    for np in [4, 3] {
        let c = matrix::Case { players:np, suit:"p", actor:1, kind:"kakan" };
        let mut events = c.events();
        // 123s 789s 123p 46p EE; a gap wait does not require a fifth copy.
        events[0]["tehais"][0] = json!(["1s","2s","3s","7s","8s","9s","1p","2p","3p","4p","6p","E","E"]);
        let mut state = State::new(np);
        let mut engine = defaults::engine(np, 0).unwrap();
        for e in &events { state.apply(e).unwrap(); assert!(engine.feed_line(&e.to_string())); }
        let (phase, legal) = match &mut state {
            State::Four(s) => { assert!(native_bot::chankan::open_on_kakan(s, 1, "5pr", 0)); (s.phase, adapt::obs_and_legal_4p(s, 0).1) }
            State::Three(s) => { assert!(native_bot::chankan::open_on_kakan_3p(s, 1, "5pr", 0)); (s.phase, adapt::obs_and_legal_3p(s, 0).1) }
        };
        assert_eq!(phase, Phase::WaitResponse);
        assert!(legal.iter().any(|a| a.action_type == ActionType::Ron));
        assert!(legal.iter().any(|a| a.action_type == ActionType::Pass));
        assert!(!engine.is_sync_lost());
        assert!(engine.decide().unwrap().is_some());
    }
}

#[test]
fn pending_kan_rejects_a_discard_or_another_players_draw_atomically() {
    for np in [4, 3] {
        for event in [json!({"type":"tsumo", "actor":1, "pai":"?"}),
            json!({"type":"dahai", "actor":0, "pai":"1p", "tsumogiri":false})] {
            let mut state = State::new(np);
            let mut engine = defaults::engine(np, 0).unwrap();
            for e in (matrix::Case { players:np, suit:"p", actor:0, kind:"ankan" }).events() {
                state.apply(&e).unwrap(); assert!(engine.feed_line(&e.to_string()));
            }
            let before = state.fingerprint();
            assert!(state.apply(&event).is_err());
            assert_eq!(before, state.fingerprint());
            assert!(!engine.feed_line(&event.to_string()));
            assert!(engine.is_sync_lost() && engine.decide().unwrap().is_none());
        }
    }
}

#[test]
fn malformed_kan_field_types_also_mute_a_previous_decision() {
    for np in [4, 3] {
        for event in [json!({"type":"ankan", "actor":0, "consumed":"not-an-array"}),
            json!({"type":"ankan", "actor":"wrong-type", "consumed":["5p","5p","5p","5pr"]})] {
            let mut engine = defaults::engine(np, 0).unwrap();
            for e in (matrix::Case { players:np, suit:"p", actor:0, kind:"ankan" }).events().into_iter().take(2) {
                assert!(engine.feed_line(&e.to_string()));
            }
            assert!(engine.decide().unwrap().is_some());
            assert!(!engine.feed_line(&event.to_string()));
            assert!(engine.is_sync_lost() && engine.decide().unwrap().is_none());
        }
    }
}

#[test]
fn hidden_opponent_kan_restore_does_not_require_a_placeholder_draw() {
    for np in [4, 3] {
        let events = (matrix::Case { players:np, suit:"p", actor:1, kind:"ankan" }).events();
        let mut state = State::new(np);
        let mut engine = defaults::engine(np, 0).unwrap();
        for e in [&events[0], &events[2]] {
            state.apply(e).unwrap();
            assert!(engine.feed_line(&e.to_string()));
        }
        state.check_waiting();
        assert!(!engine.is_sync_lost() && engine.decide().unwrap().is_none());
    }
}
