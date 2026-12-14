//! Shared legal kan matrix for native inference and Akagi's tracker.
use serde_json::{json, Value};

pub struct Case {
    pub players: u8,
    pub suit: &'static str,
    pub actor: u8,
    pub kind: &'static str,
}

pub fn cases() -> Vec<Case> {
    let mut cases = vec![];
    for players in [4, 3] {
        for suit in ["m", "p", "s"] {
            if players == 3 && suit == "m" { continue; }
            for actor in [0, 1] {
                for kind in ["ankan", "daiminkan", "kakan"] {
                    cases.push(Case { players, suit, actor, kind });
                }
            }
        }
    }
    cases
}

impl Case {
    pub fn events(&self) -> Vec<Value> {
        let (np, actor, suit, kind) = (self.players, self.actor, self.suit, self.kind);
        let normal = format!("5{suit}");
        let red = format!("5{suit}r");
        let filler = ["1p", "2p", "3p", "7p", "8p", "9p", "1s", "2s", "3s", "E", "S", "W", "N"];
        let mut own: Vec<_> = filler.iter().map(|s| s.to_string()).collect();
        if actor == 0 {
            let n = if kind == "kakan" { 2 } else { 3 };
            own = vec![normal.clone(); n];
            own.extend(filler.iter().take(13 - n).map(|s| s.to_string()));
        }
        let mut hands = vec![vec!["?".to_string(); 13]; np as usize];
        hands[0] = own;
        let mut events = vec![json!({"type":"start_kyoku", "bakaze":"E", "kyoku":1,
            "honba":0, "kyotaku":0, "oya":0, "dora_marker":"9p",
            "scores":vec![25000; np as usize], "tehais":hands, "num_players":np})];
        if kind == "ankan" {
            events.push(json!({"type":"tsumo", "actor":actor, "pai":if actor == 0 { red.clone() } else { "?".into() }}));
            events.push(json!({"type":"ankan", "actor":actor, "consumed":[normal.clone(), normal.clone(), normal, red]}));
        } else {
            let called = if kind == "kakan" { normal.clone() } else { red.clone() };
            events.push(json!({"type":"tsumo", "actor":2, "pai":"?"}));
            events.push(json!({"type":"dahai", "actor":2, "pai":called, "tsumogiri":true}));
            if kind == "daiminkan" {
                events.push(json!({"type":"daiminkan", "actor":actor, "target":2,
                    "pai":called, "consumed":[normal.clone(), normal.clone(), normal]}));
            } else {
                events.push(json!({"type":"pon", "actor":actor, "target":2, "pai":called,
                    "consumed":[normal.clone(), normal.clone()]}));
                events.push(json!({"type":"dahai", "actor":actor, "pai":"1p", "tsumogiri":false}));
                events.push(json!({"type":"tsumo", "actor":actor, "pai":if actor == 0 { red.clone() } else { "?".into() }}));
                events.push(json!({"type":"kakan", "actor":actor, "pai":red,
                    "consumed":[normal.clone(), normal.clone(), normal]}));
            }
        }
        events
    }
}
