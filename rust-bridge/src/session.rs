//! Session registry managing active `backend::BackendChannels` instances.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};

use backend::{
    spawn_backend, BackendChannels, BackendCommand, BackendConfig, FakeBackend, WhatsappBackend,
};

use crate::protocol::{event_to_json, parse_command};

struct SessionEntry {
    channels: BackendChannels,
}

static NEXT_ID: Mutex<i64> = Mutex::new(1);
static SESSIONS: OnceLock<Mutex<HashMap<i64, SessionEntry>>> = OnceLock::new();

fn registry() -> &'static Mutex<HashMap<i64, SessionEntry>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn parse_db_key(key_hex: &str) -> [u8; 32] {
    let mut out = [0u8; 32];
    if let Ok(bytes) = hex::decode(key_hex.trim()) {
        let len = bytes.len().min(32);
        out[..len].copy_from_slice(&bytes[..len]);
    }
    out
}

pub fn start_session(data_dir: String, account_id: String, db_key_hex: String, use_fake: bool) -> i64 {
    let config = BackendConfig {
        data_dir: PathBuf::from(data_dir),
        account_id,
        db_key: parse_db_key(&db_key_hex),
    };
    let wake = Arc::new(|| {});
    let channels = if use_fake {
        spawn_backend(|| Box::new(FakeBackend::default()), config, wake)
    } else {
        spawn_backend(|| Box::new(WhatsappBackend), config, wake)
    };
    let mut id_guard = NEXT_ID.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    let id = *id_guard;
    *id_guard += 1;
    drop(id_guard);

    let mut map = registry().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    map.insert(id, SessionEntry { channels });
    id
}

pub fn send_command(session_id: i64, json_cmd: &str) -> Result<(), String> {
    let cmd = parse_command(json_cmd)?;
    let map = registry().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    let entry = map.get(&session_id).ok_or_else(|| format!("unknown session {session_id}"))?;
    entry
        .channels
        .commands
        .send(cmd)
        .map_err(|_| "backend command channel closed".to_owned())
}

pub fn poll_events(session_id: i64, max_events: usize) -> String {
    let map = registry().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    let Some(entry) = map.get(&session_id) else {
        return "[]".to_owned();
    };
    let mut out = Vec::new();
    let limit = max_events.clamp(1, 512);
    for _ in 0..limit {
        match entry.channels.events.try_recv() {
            Ok(ev) => out.push(event_to_json(&ev)),
            Err(_) => break,
        }
    }
    serde_json::to_string(&out).unwrap_or_else(|_| "[]".to_owned())
}

pub fn stop_session(session_id: i64) {
    let entry = {
        let mut map = registry().lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        map.remove(&session_id)
    };
    if let Some(entry) = entry {
        let _ = entry.channels.commands.send(BackendCommand::Shutdown);
        drop(entry);
    }
}
