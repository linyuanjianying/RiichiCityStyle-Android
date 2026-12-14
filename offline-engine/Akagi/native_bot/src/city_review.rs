//! Offline replay adapter. AGPL-3.0-only. See NOTICE-Mortal.
use crate::{defaults, mortal, model::ExternalInferenceFn};
use anyhow::{ensure, Result};
use serde::Deserialize;
use std::{panic::catch_unwind, slice, sync::Mutex};

static LOCK: Mutex<()> = Mutex::new(());
unsafe extern "C" fn activate(_: u8) -> i32 { 0 }

#[derive(Deserialize)]
struct Request {
    players: u8, seat: u8, wind: u8, hand: Vec<String>, from: i32, tile: String,
    channels: usize, path: String, events: String,
}

fn review(bytes: &[u8], infer: ExternalInferenceFn) -> Result<Vec<u8>> {
    let r: Request = serde_json::from_slice(bytes)?;
    let n = r.players;
    ensure!(matches!(n,3|4) && r.seat<n && r.wind<n && r.hand.len()<=14);
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    if r.channels==0 {
        ensure!(mortal::load_and_activate_pth(n,&r.path)==i32::from(n), "checkpoint");
    } else {
        let actions=if n==3 {44} else {46};
        let version=if r.channels==934 {3} else {4};
        ensure!(mortal::supported_mortal_contract(n,version,r.channels,actions));
        mortal::set_custom_onnx_contract(n,1,version,r.channels,actions);
    }
    let mut engine=defaults::engine_with_external(n,r.seat,infer,activate)?;
    ensure!(engine.uses_experimental_policy());
    let mut lines = r.events.lines();
    let first=lines.next().ok_or_else(||anyhow::anyhow!("empty round"))?;
    ensure!(serde_json::from_str::<serde_json::Value>(first)?["type"]=="start_kyoku");
    for (i,event) in std::iter::once(first).chain(lines).enumerate() {
        ensure!(i<512 && engine.feed_line(event) && !engine.is_sync_lost(), "event {} rejected", i);
    }
    ensure!(engine.matches_review(r.wind,&r.hand,r.from,&r.tile),"snapshot mismatch");
    let d=engine.decide()?.ok_or_else(||anyhow::anyhow!("no decision"))?;
    ensure!(!d.custom_fallback && d.logits.len()==if n==3 {44} else {46},"policy fallback");
    Ok(serde_json::to_vec(&d.candidates)?)
}

/// Caller supplies non-overlapping buffers and a synchronous callback valid until return.
#[no_mangle]
pub unsafe extern "C" fn city_review(src:*const u8,len:usize, dst:*mut u8, cap:usize, infer:ExternalInferenceFn) -> i32 {
    if src.is_null() || dst.is_null() || len>1048576 {return -1;}
    let bytes=slice::from_raw_parts(src,len);
    match catch_unwind(||review(bytes,infer)) {
        Ok(Ok(out)) if out.len()<=cap => {
            std::ptr::copy_nonoverlapping(out.as_ptr(),dst,out.len()); out.len() as i32
        }
        Ok(Err(err)) => { #[cfg(not(target_os="android"))] eprintln!("review: {err}"); let _=err; -2 }
        _ => -3,
    }
}

#[no_mangle]
pub extern "C" fn city_release() {
    let _guard=LOCK.lock().unwrap_or_else(|e|e.into_inner());
    for n in [3,4] {mortal::set_custom_onnx_contract(n,0,0,0,0);}
}
