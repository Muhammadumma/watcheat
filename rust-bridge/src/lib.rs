#![recursion_limit = "256"]
//! JNI entry points for `com.whatnext.android.bridge.NativeBridge`.

pub mod protocol;
pub mod session;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn read_string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s)
        .map(|js| js.into())
        .unwrap_or_default()
}

fn new_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeInit(
    _env: JNIEnv,
    _class: JClass,
) {
    #[cfg(target_os = "android")]
    {
        android_logger::init_once(
            android_logger::Config::default()
                .with_max_level(log::LevelFilter::Info)
                .with_tag("WhatNextRust"),
        );
    }
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeStartSession(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    account_id: JString,
    db_key_hex: JString,
    use_fake: jboolean,
) -> jlong {
    let dir = read_string(&mut env, &data_dir);
    let acc = read_string(&mut env, &account_id);
    let key = read_string(&mut env, &db_key_hex);
    session::start_session(dir, acc, key, use_fake == JNI_TRUE) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeSendCommand(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    command_json: JString,
) -> jstring {
    let json = read_string(&mut env, &command_json);
    match session::send_command(session_id as i64, &json) {
        Ok(()) => new_jstring(&mut env, ""),
        Err(e) => new_jstring(&mut env, &e),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativePollEvents(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    max_events: jint,
) -> jstring {
    let json = session::poll_events(session_id as i64, max_events.max(1) as usize);
    new_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeStopSession(
    _env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) {
    session::stop_session(session_id as i64);
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeComputeQrMatrix(
    mut env: JNIEnv,
    _class: JClass,
    payload: JString,
) -> jstring {
    let p = read_string(&mut env, &payload);
    match protocol::encode_qr_matrix(&p) {
        Ok(m) => new_jstring(&mut env, &serde_json::to_string(&m).unwrap_or_default()),
        Err(_) => new_jstring(&mut env, ""),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeScrubDisplay(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
) -> jstring {
    let t = read_string(&mut env, &text);
    let scrubbed = core::crash::scrub_for_display(&t);
    new_jstring(&mut env, &scrubbed)
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeFormatPhoneDigits(
    mut env: JNIEnv,
    _class: JClass,
    raw: JString,
) -> jstring {
    let r = read_string(&mut env, &raw);
    let out = backend::phone_digits(&r).unwrap_or_default();
    new_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_whatnext_android_bridge_NativeBridge_nativeIsMetaAiJid(
    mut env: JNIEnv,
    _class: JClass,
    jid: JString,
) -> jboolean {
    let j = read_string(&mut env, &jid);
    if j.ends_with("@bot") || j == "13135550002@s.whatsapp.net" {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{Duration, Instant};

    #[test]
    fn qr_matrix_encodes_valid_square() {
        let m = protocol::encode_qr_matrix("whatnext-android-test").unwrap();
        assert!(m.size >= 21);
        assert_eq!(m.modules.len(), m.size * m.size);
        assert!(m.modules.contains('1') && m.modules.contains('0'));
    }

    #[test]
    fn fake_backend_round_trip_emits_events() {
        let dir = std::env::temp_dir().join("whatnext_android_bridge_test");
        let _ = std::fs::create_dir_all(&dir);
        let sid = session::start_session(
            dir.to_string_lossy().into_owned(),
            "test-slot".to_owned(),
            "00".repeat(32),
            true,
        );
        session::send_command(sid, r#"{"type":"ConnectQr"}"#).expect("send ConnectQr");
        let deadline = Instant::now() + Duration::from_secs(5);
        let mut saw_connected = false;
        while Instant::now() < deadline && !saw_connected {
            let raw = session::poll_events(sid, 64);
            if raw.contains("\"Connected\"") {
                saw_connected = true;
                break;
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        assert!(saw_connected, "expected Connected event from FakeBackend");
        session::stop_session(sid);
    }

    #[test]
    fn scrub_and_phone_digits_work() {
        assert_eq!(backend::phone_digits("+62 812-3456-7890").as_deref(), Some("6281234567890"));
        assert_eq!(backend::phone_digits("123"), None);
        let s = core::crash::scrub_for_display("hello world");
        assert!(!s.is_empty());
    }
}
