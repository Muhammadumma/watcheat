//! JSON wire protocol translating 1:1 between Kotlin and `backend::BackendCommand` /
//! `backend::BackendEvent`. Binary payloads travel as standard Base64 strings.

use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use backend::{
    AccountRestriction, AccountRestrictionKind, BackendCommand, BackendEvent, CallAudioControl,
    CallControl, CallParticipant, CallPhase, CallRecord, CallWaitingUser, ChatAction,
    CommunityOverview, CommunitySubgroupInfo, DeliveryState, DocumentRef, EventRsvp,
    HistoryShareReport, LabelAction, LiveBusinessCategory, LiveBusinessDayHours,
    LiveBusinessHoursUpdate, LiveBusinessProfile, LiveBusinessProfileUpdate, LiveButton,
    LiveButtonAction, LiveButtonsFlavor, LiveCard, LiveCardImageRef, LiveChannel,
    LiveChannelCounters, LiveChannelInfo, LiveChannelRole, LiveChat, LiveChatKind, LiveCollection,
    LiveLabel, LiveListRow, LiveListSection, LiveMessage, LiveMessageKind, LiveNoticeKind,
    LiveOrder, LiveOrderItem, LivePreview, LiveProduct, LiveQuickReply, LiveStatus, MediaKind,
    OwnProfile, ParticipantOp, PhotoRef, PinDuration, PosterRef, QuotedRef, ReceiptKind,
    ReportedMessageEntry, SavedContact, SendFailure, SendFailureKind, SendFailureStage, StickerRef,
    VideoRef, VoiceRef,
};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

fn b64_enc(bytes: &[u8]) -> String {
    B64.encode(bytes)
}

fn b64_dec(s: &str) -> Result<Vec<u8>, String> {
    B64.decode(s.trim()).map_err(|e| format!("invalid base64: {e}"))
}

fn opt_b64_enc(bytes: &Option<Vec<u8>>) -> Value {
    match bytes {
        Some(b) => Value::String(b64_enc(b)),
        None => Value::Null,
    }
}

fn opt_b64_dec(v: Option<&str>) -> Result<Option<Vec<u8>>, String> {
    match v {
        Some(s) if !s.is_empty() => Ok(Some(b64_dec(s)?)),
        _ => Ok(None),
    }
}

fn get_str<'a>(v: &'a Value, key: &str) -> Option<&'a str> {
    v.get(key).and_then(|x| x.as_str())
}

fn req_str(v: &Value, key: &str) -> Result<String, String> {
    get_str(v, key)
        .map(str::to_owned)
        .ok_or_else(|| format!("missing string field '{key}'"))
}

fn get_bool(v: &Value, key: &str) -> bool {
    v.get(key).and_then(|x| x.as_bool()).unwrap_or(false)
}

fn get_i64(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(|x| x.as_i64()).unwrap_or(0)
}

fn get_u64(v: &Value, key: &str) -> u64 {
    v.get(key).and_then(|x| x.as_u64()).unwrap_or(0)
}

fn get_u32(v: &Value, key: &str) -> u32 {
    get_u64(v, key) as u32
}

fn get_f64(v: &Value, key: &str) -> f64 {
    v.get(key).and_then(|x| x.as_f64()).unwrap_or(0.0)
}

fn get_str_vec(v: &Value, key: &str) -> Vec<String> {
    v.get(key)
        .and_then(|x| x.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|i| i.as_str().map(str::to_owned))
                .collect()
        })
        .unwrap_or_default()
}

fn get_usize_vec(v: &Value, key: &str) -> Vec<usize> {
    v.get(key)
        .and_then(|x| x.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|i| i.as_u64().map(|n| n as usize))
                .collect()
        })
        .unwrap_or_default()
}

fn parse_media_kind(s: &str) -> MediaKind {
    match s {
        "Photo" | "photo" => MediaKind::Photo,
        "Video" | "video" => MediaKind::Video,
        "Voice" | "voice" => MediaKind::Voice,
        "Audio" | "audio" => MediaKind::Audio,
        "Sticker" | "sticker" => MediaKind::Sticker,
        _ => MediaKind::Document,
    }
}

fn media_kind_str(k: MediaKind) -> &'static str {
    match k {
        MediaKind::Photo => "Photo",
        MediaKind::Video => "Video",
        MediaKind::Voice => "Voice",
        MediaKind::Audio => "Audio",
        MediaKind::Document => "Document",
        MediaKind::Sticker => "Sticker",
    }
}

fn parse_rsvp(s: &str) -> EventRsvp {
    match s {
        "Going" | "going" => EventRsvp::Going,
        "Maybe" | "maybe" => EventRsvp::Maybe,
        _ => EventRsvp::NotGoing,
    }
}

fn rsvp_str(r: EventRsvp) -> &'static str {
    match r {
        EventRsvp::Going => "Going",
        EventRsvp::Maybe => "Maybe",
        EventRsvp::NotGoing => "NotGoing",
    }
}

fn parse_pin_duration(s: &str) -> PinDuration {
    match s {
        "Days7" | "days7" | "7d" => PinDuration::Days7,
        "Days30" | "days30" | "30d" => PinDuration::Days30,
        _ => PinDuration::Hours24,
    }
}

fn parse_buttons_flavor(s: &str) -> LiveButtonsFlavor {
    match s {
        "Template" | "template" => LiveButtonsFlavor::Template,
        "Interactive" | "interactive" => LiveButtonsFlavor::Interactive,
        _ => LiveButtonsFlavor::Buttons,
    }
}

fn buttons_flavor_str(f: LiveButtonsFlavor) -> &'static str {
    match f {
        LiveButtonsFlavor::Buttons => "Buttons",
        LiveButtonsFlavor::Template => "Template",
        LiveButtonsFlavor::Interactive => "Interactive",
    }
}

fn parse_participant_op(s: &str) -> ParticipantOp {
    match s {
        "Remove" | "remove" => ParticipantOp::Remove,
        "Promote" | "promote" => ParticipantOp::Promote,
        "Demote" | "demote" => ParticipantOp::Demote,
        _ => ParticipantOp::Add,
    }
}

fn participant_op_str(op: ParticipantOp) -> &'static str {
    match op {
        ParticipantOp::Add => "Add",
        ParticipantOp::Remove => "Remove",
        ParticipantOp::Promote => "Promote",
        ParticipantOp::Demote => "Demote",
    }
}

fn parse_chat_action(v: &Value) -> ChatAction {
    match get_str(v, "action").unwrap_or("") {
        "Archive" => ChatAction::Archive,
        "Unarchive" => ChatAction::Unarchive,
        "Pin" => ChatAction::Pin,
        "Unpin" => ChatAction::Unpin,
        "Mute" => ChatAction::Mute,
        "MuteUntil" => ChatAction::MuteUntil(get_i64(v, "until_ms")),
        "Unmute" => ChatAction::Unmute,
        "Lock" => ChatAction::Lock,
        "Unlock" => ChatAction::Unlock,
        "Favorite" => ChatAction::Favorite,
        _ => ChatAction::Unfavorite,
    }
}

fn chat_action_to_json(a: ChatAction) -> Value {
    match a {
        ChatAction::Archive => json!({"action": "Archive"}),
        ChatAction::Unarchive => json!({"action": "Unarchive"}),
        ChatAction::Pin => json!({"action": "Pin"}),
        ChatAction::Unpin => json!({"action": "Unpin"}),
        ChatAction::Mute => json!({"action": "Mute"}),
        ChatAction::MuteUntil(ms) => json!({"action": "MuteUntil", "until_ms": ms}),
        ChatAction::Unmute => json!({"action": "Unmute"}),
        ChatAction::Lock => json!({"action": "Lock"}),
        ChatAction::Unlock => json!({"action": "Unlock"}),
        ChatAction::Favorite => json!({"action": "Favorite"}),
        ChatAction::Unfavorite => json!({"action": "Unfavorite"}),
    }
}

fn parse_quoted(v: Option<&Value>) -> Option<QuotedRef> {
    let q = v?;
    if q.is_null() {
        return None;
    }
    Some(QuotedRef {
        message_id: get_str(q, "message_id")?.to_owned(),
        sender_jid: get_str(q, "sender_jid").map(str::to_owned),
        excerpt: get_str(q, "excerpt").unwrap_or("").to_owned(),
        remote_jid: get_str(q, "remote_jid").map(str::to_owned),
    })
}

fn parse_media_ref<T>(
    v: Option<&Value>,
    ctor: impl FnOnce(String, Vec<u8>, Vec<u8>, Vec<u8>, u64) -> T,
) -> Option<T> {
    let o = v?;
    if o.is_null() {
        return None;
    }
    Some(ctor(
        get_str(o, "direct_path")?.to_owned(),
        b64_dec(get_str(o, "media_key")?).ok()?,
        b64_dec(get_str(o, "file_sha256")?).ok()?,
        b64_dec(get_str(o, "file_enc_sha256")?).ok()?,
        get_u64(o, "file_length"),
    ))
}

fn ref_to_json(dp: &str, mk: &[u8], sha: &[u8], enc_sha: &[u8], len: u64) -> Value {
    json!({
        "direct_path": dp,
        "media_key": b64_enc(mk),
        "file_sha256": b64_enc(sha),
        "file_enc_sha256": b64_enc(enc_sha),
        "file_length": len,
    })
}

fn poster_ref_to_json(p: &PosterRef) -> Value {
    json!({
        "direct_path": p.direct_path,
        "media_key": b64_enc(&p.media_key),
        "file_sha256": b64_enc(&p.file_sha256),
        "file_enc_sha256": b64_enc(&p.file_enc_sha256),
    })
}

fn parse_poster_ref(v: Option<&Value>) -> Option<PosterRef> {
    let o = v?;
    if o.is_null() {
        return None;
    }
    Some(PosterRef {
        direct_path: get_str(o, "direct_path")?.to_owned(),
        media_key: b64_dec(get_str(o, "media_key")?).ok()?,
        file_sha256: b64_dec(get_str(o, "file_sha256")?).ok()?,
        file_enc_sha256: b64_dec(get_str(o, "file_enc_sha256")?).ok()?,
    })
}

fn parse_business_day_hours(v: &Value) -> Option<LiveBusinessDayHours> {
    Some(LiveBusinessDayHours {
        day: get_str(v, "day")?.to_owned(),
        mode: get_str(v, "mode")?.to_owned(),
        open_minutes: v.get("open_minutes").and_then(|x| x.as_u64()).map(|n| n as u32),
        close_minutes: v.get("close_minutes").and_then(|x| x.as_u64()).map(|n| n as u32),
    })
}

fn parse_opt_opt_str(v: &Value, key: &str) -> Option<Option<String>> {
    match v.get(key) {
        None => None,
        Some(Value::Null) => Some(None),
        Some(Value::String(s)) => Some(Some(s.clone())),
        _ => None,
    }
}

/// Converts a JSON command object `{ "type": "...", ... }` into a `BackendCommand`.
pub fn parse_command(json_str: &str) -> Result<BackendCommand, String> {
    let v: Value = serde_json::from_str(json_str).map_err(|e| format!("invalid command JSON: {e}"))?;
    let ty = req_str(&v, "type")?;
    Ok(match ty.as_str() {
        "ConnectQr" => BackendCommand::ConnectQr,
        "ConnectPairCode" => BackendCommand::ConnectPairCode { phone: req_str(&v, "phone")? },
        "SubmitPasskeyAssertion" => BackendCommand::SubmitPasskeyAssertion {
            assertion_json: b64_dec(&req_str(&v, "assertion_json")?)?,
            credential_id: b64_dec(&req_str(&v, "credential_id")?)?,
        },
        "ConfirmPasskeyLink" => BackendCommand::ConfirmPasskeyLink,
        "Disconnect" => BackendCommand::Disconnect,
        "Shutdown" => BackendCommand::Shutdown,
        "SendText" => BackendCommand::SendText {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            body: req_str(&v, "body")?,
            mentions: get_str_vec(&v, "mentions"),
            quoted: parse_quoted(v.get("quoted")),
            ephemeral_secs: get_u32(&v, "ephemeral_secs"),
        },
        "SendComment" => BackendCommand::SendComment {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            parent_id: req_str(&v, "parent_id")?,
            parent_sender_jid: get_str(&v, "parent_sender_jid").map(str::to_owned),
            parent_from_me: get_bool(&v, "parent_from_me"),
            body: req_str(&v, "body")?,
        },
        "SendMedia" => BackendCommand::SendMedia {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            kind: parse_media_kind(get_str(&v, "kind").unwrap_or("Document")),
            data: b64_dec(&req_str(&v, "data")?)?,
            mime: req_str(&v, "mime")?,
            caption: get_str(&v, "caption").unwrap_or("").to_owned(),
            file_name: get_str(&v, "file_name").map(str::to_owned),
            gif_playback: get_bool(&v, "gif_playback"),
            seconds: get_u32(&v, "seconds"),
            view_once: get_bool(&v, "view_once"),
            ephemeral_secs: get_u32(&v, "ephemeral_secs"),
        },
        "WarmChatCache" => BackendCommand::WarmChatCache { chat_jid: req_str(&v, "chat_jid")? },
        "SetDisappearingTimer" => BackendCommand::SetDisappearingTimer {
            chat_jid: req_str(&v, "chat_jid")?,
            duration_secs: get_u32(&v, "duration_secs"),
        },
        "SendLocation" => BackendCommand::SendLocation {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            name: get_str(&v, "name").unwrap_or("").to_owned(),
            latitude: get_f64(&v, "latitude"),
            longitude: get_f64(&v, "longitude"),
            ephemeral_secs: get_u32(&v, "ephemeral_secs"),
        },
        "SendContact" => BackendCommand::SendContact {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            name: req_str(&v, "name")?,
            phone: req_str(&v, "phone")?,
            ephemeral_secs: get_u32(&v, "ephemeral_secs"),
        },
        "PostTextStatus" => BackendCommand::PostTextStatus {
            text: req_str(&v, "text")?,
            recipients: get_str_vec(&v, "recipients"),
            privacy: get_str(&v, "privacy").unwrap_or("contacts").to_owned(),
            background_argb: get_u32(&v, "background_argb"),
            font: get_u32(&v, "font") as u8,
        },
        "PostMediaStatus" => BackendCommand::PostMediaStatus {
            kind: parse_media_kind(get_str(&v, "kind").unwrap_or("Photo")),
            data: b64_dec(&req_str(&v, "data")?)?,
            mime: req_str(&v, "mime")?,
            caption: get_str(&v, "caption").unwrap_or("").to_owned(),
            thumbnail: opt_b64_dec(get_str(&v, "thumbnail"))?.unwrap_or_default(),
            seconds: get_u32(&v, "seconds"),
            recipients: get_str_vec(&v, "recipients"),
            privacy: get_str(&v, "privacy").unwrap_or("contacts").to_owned(),
        },
        "SetStatusMute" => BackendCommand::SetStatusMute {
            author_jid: req_str(&v, "author_jid")?,
            muted: get_bool(&v, "muted"),
        },
        "SetStatusPrivacy" => BackendCommand::SetStatusPrivacy {
            mode: req_str(&v, "mode")?,
            jids: get_str_vec(&v, "jids"),
            share_to_fb: v.get("share_to_fb").and_then(|x| x.as_bool()),
            share_to_ig: v.get("share_to_ig").and_then(|x| x.as_bool()),
        },
        "FetchStatusPrivacy" => BackendCommand::FetchStatusPrivacy,
        "DeleteStatus" => BackendCommand::DeleteStatus {
            message_id: req_str(&v, "message_id")?,
            recipients: get_str_vec(&v, "recipients"),
        },
        "FetchChannels" => BackendCommand::FetchChannels,
        "FollowChannel" => BackendCommand::FollowChannel { jid: req_str(&v, "jid")? },
        "UnfollowChannel" => BackendCommand::UnfollowChannel { jid: req_str(&v, "jid")? },
        "CreateChannel" => BackendCommand::CreateChannel {
            name: req_str(&v, "name")?,
            description: get_str(&v, "description").unwrap_or("").to_owned(),
        },
        "FetchChannelHistory" => BackendCommand::FetchChannelHistory {
            jid: req_str(&v, "jid")?,
            channel_name: get_str(&v, "channel_name").unwrap_or("").to_owned(),
            count: get_u32(&v, "count").max(1),
            before: v.get("before").and_then(|x| x.as_u64()),
        },
        "WatchChannel" => BackendCommand::WatchChannel { jid: req_str(&v, "jid")? },
        "ReactToChannelUpdate" => BackendCommand::ReactToChannelUpdate {
            jid: req_str(&v, "jid")?,
            server_id: get_u64(&v, "server_id"),
            emoji: req_str(&v, "emoji")?,
        },
        "CreateChannelPoll" => BackendCommand::CreateChannelPoll {
            jid: req_str(&v, "jid")?,
            question: req_str(&v, "question")?,
            options: get_str_vec(&v, "options"),
            multiple: get_bool(&v, "multiple"),
        },
        "VoteChannelPoll" => BackendCommand::VoteChannelPoll {
            jid: req_str(&v, "jid")?,
            server_id: get_u64(&v, "server_id"),
            options: get_str_vec(&v, "options"),
        },
        "EditChannelUpdate" => BackendCommand::EditChannelUpdate {
            jid: req_str(&v, "jid")?,
            message_id: req_str(&v, "message_id")?,
            text: req_str(&v, "text")?,
        },
        "RevokeChannelUpdate" => BackendCommand::RevokeChannelUpdate {
            jid: req_str(&v, "jid")?,
            message_id: req_str(&v, "message_id")?,
        },
        "FetchChannelInfo" => BackendCommand::FetchChannelInfo { jid: req_str(&v, "jid")? },
        "FetchChannelDirectory" => BackendCommand::FetchChannelDirectory {
            query: get_str(&v, "query").map(str::to_owned),
            cursor: get_str(&v, "cursor").map(str::to_owned),
        },
        "SetChannelMuted" => BackendCommand::SetChannelMuted {
            jid: req_str(&v, "jid")?,
            muted: get_bool(&v, "muted"),
        },
        "UpdateChannelInfo" => BackendCommand::UpdateChannelInfo {
            jid: req_str(&v, "jid")?,
            name: get_str(&v, "name").map(str::to_owned),
            description: get_str(&v, "description").map(str::to_owned),
        },
        "SetChannelPicture" => BackendCommand::SetChannelPicture {
            jid: req_str(&v, "jid")?,
            image: opt_b64_dec(get_str(&v, "image"))?,
        },
        "TransferChannelOwnership" => BackendCommand::TransferChannelOwnership {
            jid: req_str(&v, "jid")?,
            user_jid: req_str(&v, "user_jid")?,
        },
        "DemoteChannelAdmin" => BackendCommand::DemoteChannelAdmin {
            jid: req_str(&v, "jid")?,
            user_jid: req_str(&v, "user_jid")?,
        },
        "SetChannelFollowerMuted" => BackendCommand::SetChannelFollowerMuted {
            jid: req_str(&v, "jid")?,
            muted: get_bool(&v, "muted"),
        },
        "StartCall" => BackendCommand::StartCall {
            chat_jid: req_str(&v, "chat_jid")?,
            video: get_bool(&v, "video"),
        },
        "AcceptCall" => BackendCommand::AcceptCall,
        "RejectCall" => BackendCommand::RejectCall,
        "EndCall" => BackendCommand::EndCall,
        "SetCallMuted" => BackendCommand::SetCallMuted { muted: get_bool(&v, "muted") },
        "SetCallSpeaker" => BackendCommand::SetCallSpeaker { speaker: get_bool(&v, "speaker") },
        "StartGroupCall" => BackendCommand::StartGroupCall {
            chat_jid: req_str(&v, "chat_jid")?,
            video: get_bool(&v, "video"),
        },
        "SetCallVideo" => BackendCommand::SetCallVideo { on: get_bool(&v, "on") },
        "SendCallReaction" => BackendCommand::SendCallReaction { emoji: req_str(&v, "emoji")? },
        "SetCallHandRaised" => BackendCommand::SetCallHandRaised { raised: get_bool(&v, "raised") },
        "InviteCallParticipant" => {
            BackendCommand::InviteCallParticipant { jid: req_str(&v, "jid")? }
        }
        "CreateCallLink" => BackendCommand::CreateCallLink { video: get_bool(&v, "video") },
        "PreviewCallLink" => BackendCommand::PreviewCallLink { link: req_str(&v, "link")? },
        "JoinCallLink" => BackendCommand::JoinCallLink {
            link: req_str(&v, "link")?,
            video: get_bool(&v, "video"),
        },
        "AdmitWaitingUser" => BackendCommand::AdmitWaitingUser { jid: req_str(&v, "jid")? },
        "DenyWaitingUser" => BackendCommand::DenyWaitingUser { jid: req_str(&v, "jid")? },
        "SetCallApproval" => BackendCommand::SetCallApproval { enabled: get_bool(&v, "enabled") },
        "CreatePoll" => BackendCommand::CreatePoll {
            chat_jid: req_str(&v, "chat_jid")?,
            question: req_str(&v, "question")?,
            options: get_str_vec(&v, "options"),
            multiple: get_bool(&v, "multiple"),
            correct: v.get("correct").and_then(|x| x.as_u64()).map(|n| n as usize),
        },
        "VotePoll" => BackendCommand::VotePoll {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            options: get_usize_vec(&v, "options"),
        },
        "RegisterPollSecret" => BackendCommand::RegisterPollSecret {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            creator_jid: req_str(&v, "creator_jid")?,
            secret: b64_dec(&req_str(&v, "secret")?)?,
            options: get_str_vec(&v, "options"),
        },
        "CreateEvent" => BackendCommand::CreateEvent {
            chat_jid: req_str(&v, "chat_jid")?,
            name: req_str(&v, "name")?,
            description: get_str(&v, "description").unwrap_or("").to_owned(),
            start_time: get_i64(&v, "start_time"),
            end_time: get_i64(&v, "end_time"),
            location: get_str(&v, "location").unwrap_or("").to_owned(),
            join_link: get_str(&v, "join_link").unwrap_or("").to_owned(),
            scheduled_call: get_bool(&v, "scheduled_call"),
            extra_guests: get_bool(&v, "extra_guests"),
        },
        "RespondEvent" => BackendCommand::RespondEvent {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            response: parse_rsvp(get_str(&v, "response").unwrap_or("Going")),
            extra_guest_count: v
                .get("extra_guest_count")
                .and_then(|x| x.as_i64())
                .map(|n| n as i32),
        },
        "RegisterEventSecret" => BackendCommand::RegisterEventSecret {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            creator_jid: req_str(&v, "creator_jid")?,
            secret: b64_dec(&req_str(&v, "secret")?)?,
        },
        "EditEvent" => BackendCommand::EditEvent {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            name: req_str(&v, "name")?,
            description: get_str(&v, "description").unwrap_or("").to_owned(),
            start_time: get_i64(&v, "start_time"),
            end_time: get_i64(&v, "end_time"),
            location: get_str(&v, "location").unwrap_or("").to_owned(),
            join_link: get_str(&v, "join_link").unwrap_or("").to_owned(),
            scheduled_call: get_bool(&v, "scheduled_call"),
            extra_guests: get_bool(&v, "extra_guests"),
            canceled: get_bool(&v, "canceled"),
        },
        "React" => BackendCommand::React {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            emoji: get_str(&v, "emoji").unwrap_or("").to_owned(),
        },
        "MarkAsRead" => BackendCommand::MarkAsRead {
            chat_jid: req_str(&v, "chat_jid")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            message_ids: get_str_vec(&v, "message_ids"),
        },
        "MarkAsPlayed" => BackendCommand::MarkAsPlayed {
            chat_jid: req_str(&v, "chat_jid")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            message_ids: get_str_vec(&v, "message_ids"),
        },
        "SetTyping" => BackendCommand::SetTyping {
            chat_jid: req_str(&v, "chat_jid")?,
            typing: get_bool(&v, "typing"),
        },
        "SetRecording" => BackendCommand::SetRecording {
            chat_jid: req_str(&v, "chat_jid")?,
            recording: get_bool(&v, "recording"),
        },
        "SetOwnPresence" => {
            BackendCommand::SetOwnPresence { available: get_bool(&v, "available") }
        }
        "SetPresenceSubscription" => BackendCommand::SetPresenceSubscription {
            chat_jid: req_str(&v, "chat_jid")?,
            subscribed: get_bool(&v, "subscribed"),
        },
        "EditMessage" => BackendCommand::EditMessage {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            new_body: req_str(&v, "new_body")?,
        },
        "RevokeMessage" => BackendCommand::RevokeMessage {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
        },
        "DeleteMessageForMe" => BackendCommand::DeleteMessageForMe {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            delete_media: get_bool(&v, "delete_media"),
            message_timestamp: v.get("message_timestamp").and_then(|x| x.as_i64()),
        },
        "KeepMessage" => BackendCommand::KeepMessage {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            keep: get_bool(&v, "keep"),
        },
        "SetPrivacy" => BackendCommand::SetPrivacy {
            category: req_str(&v, "category")?,
            value: req_str(&v, "value")?,
        },
        "SetPrivacyExceptions" => BackendCommand::SetPrivacyExceptions {
            category: req_str(&v, "category")?,
            jids: get_str_vec(&v, "jids"),
        },
        "FetchOwnProfile" => BackendCommand::FetchOwnProfile,
        "UpdateOwnProfile" => BackendCommand::UpdateOwnProfile {
            name: get_str(&v, "name").map(str::to_owned),
            about: get_str(&v, "about").map(str::to_owned),
            about_emoji: get_str(&v, "about_emoji").map(str::to_owned),
            about_expiry_secs: v.get("about_expiry_secs").and_then(|x| x.as_u64()),
            photo: match v.get("photo") {
                None => None,
                Some(Value::Null) => Some(None),
                Some(Value::String(s)) => Some(Some(b64_dec(s)?)),
                _ => None,
            },
        },
        "ForwardMessage" => BackendCommand::ForwardMessage {
            from_chat_jid: req_str(&v, "from_chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            to_chat_jid: req_str(&v, "to_chat_jid")?,
        },
        "StarMessage" => BackendCommand::StarMessage {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            star: get_bool(&v, "star"),
        },
        "PinMessage" => BackendCommand::PinMessage {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            pin: get_bool(&v, "pin"),
            duration: parse_pin_duration(get_str(&v, "duration").unwrap_or("Hours24")),
        },
        "ChatAction" => BackendCommand::ChatAction {
            chat_jid: req_str(&v, "chat_jid")?,
            action: parse_chat_action(&v),
        },
        "BlockContact" => BackendCommand::BlockContact {
            chat_jid: req_str(&v, "chat_jid")?,
            block: get_bool(&v, "block"),
        },
        "CreateCommunity" => BackendCommand::CreateCommunity {
            name: req_str(&v, "name")?,
            description: get_str(&v, "description").map(str::to_owned),
        },
        "LinkCommunityGroups" => BackendCommand::LinkCommunityGroups {
            community_jid: req_str(&v, "community_jid")?,
            group_jids: get_str_vec(&v, "group_jids"),
        },
        "UnlinkCommunityGroups" => BackendCommand::UnlinkCommunityGroups {
            community_jid: req_str(&v, "community_jid")?,
            group_jids: get_str_vec(&v, "group_jids"),
        },
        "CreateCommunitySubgroup" => BackendCommand::CreateCommunitySubgroup {
            community_jid: req_str(&v, "community_jid")?,
            name: req_str(&v, "name")?,
        },
        "RemoveCommunityParticipants" => BackendCommand::RemoveCommunityParticipants {
            community_jid: req_str(&v, "community_jid")?,
            participants: get_str_vec(&v, "participants"),
        },
        "DeactivateCommunity" => {
            BackendCommand::DeactivateCommunity { community_jid: req_str(&v, "community_jid")? }
        }
        "FetchParticipatingCommunities" => BackendCommand::FetchParticipatingCommunities,
        "FetchCommunitySubgroups" => {
            BackendCommand::FetchCommunitySubgroups { community_jid: req_str(&v, "community_jid")? }
        }
        "JoinCommunitySubgroup" => BackendCommand::JoinCommunitySubgroup {
            community_jid: req_str(&v, "community_jid")?,
            subgroup_jid: req_str(&v, "subgroup_jid")?,
        },
        "FetchCommunityLinkedParticipants" => BackendCommand::FetchCommunityLinkedParticipants {
            community_jid: req_str(&v, "community_jid")?,
        },
        "CreateGroup" => BackendCommand::CreateGroup {
            name: req_str(&v, "name")?,
            participants: get_str_vec(&v, "participants"),
        },
        "GroupParticipants" => BackendCommand::GroupParticipants {
            chat_jid: req_str(&v, "chat_jid")?,
            participants: get_str_vec(&v, "participants"),
            op: parse_participant_op(get_str(&v, "op").unwrap_or("Add")),
        },
        "SetOwnMemberLabel" => BackendCommand::SetOwnMemberLabel {
            chat_jid: req_str(&v, "chat_jid")?,
            label: get_str(&v, "label").unwrap_or("").to_owned(),
        },
        "ReportMessageToAdmins" => BackendCommand::ReportMessageToAdmins {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
        },
        "FetchReportedMessages" => {
            BackendCommand::FetchReportedMessages { chat_jid: req_str(&v, "chat_jid")? }
        }
        "SendInteractiveResponse" => BackendCommand::SendInteractiveResponse {
            chat_jid: req_str(&v, "chat_jid")?,
            send_id: get_str(&v, "send_id").map(str::to_owned),
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            from_me: get_bool(&v, "from_me"),
            is_list: get_bool(&v, "is_list"),
            flavor: parse_buttons_flavor(get_str(&v, "flavor").unwrap_or("Buttons")),
            choice_index: get_u32(&v, "choice_index"),
            choice_id: req_str(&v, "choice_id")?,
            choice_text: req_str(&v, "choice_text")?,
        },
        "SetGroupInfo" => BackendCommand::SetGroupInfo {
            chat_jid: req_str(&v, "chat_jid")?,
            subject: get_str(&v, "subject").map(str::to_owned),
            description: get_str(&v, "description").map(str::to_owned),
        },
        "FetchGroupMembers" => {
            BackendCommand::FetchGroupMembers { chat_jid: req_str(&v, "chat_jid")? }
        }
        "FetchGroupInviteLink" => BackendCommand::FetchGroupInviteLink {
            chat_jid: req_str(&v, "chat_jid")?,
            reset: get_bool(&v, "reset"),
        },
        "SetMembershipApproval" => BackendCommand::SetMembershipApproval {
            chat_jid: req_str(&v, "chat_jid")?,
            enabled: get_bool(&v, "enabled"),
        },
        "FetchJoinRequests" => {
            BackendCommand::FetchJoinRequests { chat_jid: req_str(&v, "chat_jid")? }
        }
        "ReviewJoinRequest" => BackendCommand::ReviewJoinRequest {
            chat_jid: req_str(&v, "chat_jid")?,
            participant: req_str(&v, "participant")?,
            approve: get_bool(&v, "approve"),
        },
        "SetDefaultDisappearingTimer" => {
            BackendCommand::SetDefaultDisappearingTimer { duration_secs: get_u32(&v, "duration_secs") }
        }
        "SetLinkPreviews" => BackendCommand::SetLinkPreviews { enabled: get_bool(&v, "enabled") },
        "SetGroupAnnounce" => BackendCommand::SetGroupAnnounce {
            chat_jid: req_str(&v, "chat_jid")?,
            announce: get_bool(&v, "announce"),
        },
        "SetGroupLocked" => BackendCommand::SetGroupLocked {
            chat_jid: req_str(&v, "chat_jid")?,
            locked: get_bool(&v, "locked"),
        },
        "SetGroupMemberAddMode" => BackendCommand::SetGroupMemberAddMode {
            chat_jid: req_str(&v, "chat_jid")?,
            admins_only: get_bool(&v, "admins_only"),
        },
        "SetGroupMemberLinkMode" => BackendCommand::SetGroupMemberLinkMode {
            chat_jid: req_str(&v, "chat_jid")?,
            admins_only: get_bool(&v, "admins_only"),
        },
        "SetGroupNoFrequentlyForwarded" => BackendCommand::SetGroupNoFrequentlyForwarded {
            chat_jid: req_str(&v, "chat_jid")?,
            restrict: get_bool(&v, "restrict"),
        },
        "SetGroupAllowAdminReports" => BackendCommand::SetGroupAllowAdminReports {
            chat_jid: req_str(&v, "chat_jid")?,
            allow: get_bool(&v, "allow"),
        },
        "SetGroupLimitSharing" => BackendCommand::SetGroupLimitSharing {
            chat_jid: req_str(&v, "chat_jid")?,
            enabled: get_bool(&v, "enabled"),
        },
        "FetchGroupInviteInfo" => {
            BackendCommand::FetchGroupInviteInfo { link: req_str(&v, "link")? }
        }
        "JoinGroupByLink" => BackendCommand::JoinGroupByLink { link: req_str(&v, "link")? },
        "LeaveGroup" => BackendCommand::LeaveGroup { chat_jid: req_str(&v, "chat_jid")? },
        "DownloadMedia" => BackendCommand::DownloadMedia {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            document_ref: parse_media_ref(v.get("document_ref"), |dp, mk, s, es, fl| DocumentRef {
                direct_path: dp,
                media_key: mk,
                file_sha256: s,
                file_enc_sha256: es,
                file_length: fl,
            }),
        },
        "FetchPhoto" => BackendCommand::FetchPhoto {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            photo_ref: parse_media_ref(v.get("photo_ref"), |dp, mk, s, es, fl| PhotoRef {
                direct_path: dp,
                media_key: mk,
                file_sha256: s,
                file_enc_sha256: es,
                file_length: fl,
            }),
        },
        "FetchVoice" => BackendCommand::FetchVoice {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            voice_ref: parse_media_ref(v.get("voice_ref"), |dp, mk, s, es, fl| VoiceRef {
                direct_path: dp,
                media_key: mk,
                file_sha256: s,
                file_enc_sha256: es,
                file_length: fl,
            }),
        },
        "FetchVideo" => BackendCommand::FetchVideo {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            video_ref: parse_media_ref(v.get("video_ref"), |dp, mk, s, es, fl| VideoRef {
                direct_path: dp,
                media_key: mk,
                file_sha256: s,
                file_enc_sha256: es,
                file_length: fl,
            }),
            view_once: get_bool(&v, "view_once"),
        },
        "FetchSticker" => BackendCommand::FetchSticker {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sticker_ref: parse_media_ref(v.get("sticker_ref"), |dp, mk, s, es, fl| StickerRef {
                direct_path: dp,
                media_key: mk,
                file_sha256: s,
                file_enc_sha256: es,
                file_length: fl,
            }),
        },
        "FetchVideoPoster" => BackendCommand::FetchVideoPoster {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            poster_ref: parse_poster_ref(v.get("poster_ref")),
        },
        "FetchAvatar" => BackendCommand::FetchAvatar {
            jid: req_str(&v, "jid")?,
            community: get_bool(&v, "community"),
            generation: get_u64(&v, "generation"),
        },
        "FetchVerifiedName" => BackendCommand::FetchVerifiedName { jid: req_str(&v, "jid")? },
        "ResolveTitles" => BackendCommand::ResolveTitles { jids: get_str_vec(&v, "jids") },
        "FetchOlderMessages" => BackendCommand::FetchOlderMessages {
            chat_jid: req_str(&v, "chat_jid")?,
            oldest_message_id: req_str(&v, "oldest_message_id")?,
            oldest_from_me: get_bool(&v, "oldest_from_me"),
            oldest_timestamp_ms: get_i64(&v, "oldest_timestamp_ms"),
        },
        "SetGroupPicture" => BackendCommand::SetGroupPicture {
            chat_jid: req_str(&v, "chat_jid")?,
            image: opt_b64_dec(get_str(&v, "image"))?,
        },
        "LookupContact" => BackendCommand::LookupContact { phone: req_str(&v, "phone")? },
        "LookupUsername" => BackendCommand::LookupUsername {
            username: req_str(&v, "username")?,
            username_key: get_str(&v, "username_key").map(str::to_owned),
        },
        "SaveContact" => BackendCommand::SaveContact {
            phone: req_str(&v, "phone")?,
            full_name: req_str(&v, "full_name")?,
            first_name: get_str(&v, "first_name").unwrap_or("").to_owned(),
            save_on_primary: get_bool(&v, "save_on_primary"),
            request_id: get_u64(&v, "request_id"),
        },
        "RemoveContact" => BackendCommand::RemoveContact {
            phone: req_str(&v, "phone")?,
            request_id: get_u64(&v, "request_id"),
        },
        "ClearChat" => BackendCommand::ClearChat {
            chat_jid: req_str(&v, "chat_jid")?,
            keep_starred: get_bool(&v, "keep_starred"),
        },
        "DeleteChat" => BackendCommand::DeleteChat { chat_jid: req_str(&v, "chat_jid")? },
        "MarkChatUnread" => BackendCommand::MarkChatUnread { chat_jid: req_str(&v, "chat_jid")? },
        "MarkChatRead" => BackendCommand::MarkChatRead { chat_jid: req_str(&v, "chat_jid")? },
        "ReportSpam" => BackendCommand::ReportSpam {
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            sender_jid: get_str(&v, "sender_jid").map(str::to_owned),
            message_timestamp: get_i64(&v, "message_timestamp"),
        },
        "FetchBusinessProfile" => {
            BackendCommand::FetchBusinessProfile { chat_jid: req_str(&v, "chat_jid")? }
        }
        "FetchContactAbout" => {
            BackendCommand::FetchContactAbout { chat_jid: req_str(&v, "chat_jid")? }
        }
        "FetchContactInfo" => {
            BackendCommand::FetchContactInfo { chat_jid: req_str(&v, "chat_jid")? }
        }
        "FetchCatalog" => BackendCommand::FetchCatalog {
            chat_jid: req_str(&v, "chat_jid")?,
            after: get_str(&v, "after").map(str::to_owned),
        },
        "FetchCollections" => {
            BackendCommand::FetchCollections { chat_jid: req_str(&v, "chat_jid")? }
        }
        "FetchProductImage" => BackendCommand::FetchProductImage { url: req_str(&v, "url")? },
        "FetchOrderDetails" => BackendCommand::FetchOrderDetails {
            chat_jid: req_str(&v, "chat_jid")?,
            order_id: req_str(&v, "order_id")?,
            token: req_str(&v, "token")?,
        },
        "FetchOwnBusinessProfile" => BackendCommand::FetchOwnBusinessProfile,
        "UpdateOwnBusinessProfile" => BackendCommand::UpdateOwnBusinessProfile {
            update: LiveBusinessProfileUpdate {
                description: parse_opt_opt_str(&v, "description"),
                email: parse_opt_opt_str(&v, "email"),
                address: parse_opt_opt_str(&v, "address"),
                websites: v.get("websites").and_then(|x| x.as_array()).map(|a| {
                    a.iter().filter_map(|i| i.as_str().map(str::to_owned)).collect()
                }),
                categories: v.get("categories").and_then(|x| x.as_array()).map(|a| {
                    a.iter().filter_map(|i| i.as_str().map(str::to_owned)).collect()
                }),
                hours: v.get("hours").and_then(|h| {
                    if h.is_null() {
                        return None;
                    }
                    Some(LiveBusinessHoursUpdate {
                        timezone: get_str(h, "timezone").map(str::to_owned),
                        note: get_str(h, "note").map(str::to_owned),
                        days: h
                            .get("days")
                            .and_then(|d| d.as_array())
                            .map(|a| a.iter().filter_map(parse_business_day_hours).collect())
                            .unwrap_or_default(),
                    })
                }),
            },
        },
        "FetchBusinessCategories" => BackendCommand::FetchBusinessCategories {
            query: get_str(&v, "query").map(str::to_owned),
        },
        "SaveLabel" => BackendCommand::SaveLabel {
            label_id: req_str(&v, "label_id")?,
            name: req_str(&v, "name")?,
            color: get_i64(&v, "color") as i32,
        },
        "DeleteLabel" => BackendCommand::DeleteLabel { label_id: req_str(&v, "label_id")? },
        "SetChatLabel" => BackendCommand::SetChatLabel {
            label_id: req_str(&v, "label_id")?,
            chat_jid: req_str(&v, "chat_jid")?,
            labeled: get_bool(&v, "labeled"),
        },
        "SetMessageLabel" => BackendCommand::SetMessageLabel {
            label_id: req_str(&v, "label_id")?,
            chat_jid: req_str(&v, "chat_jid")?,
            message_id: req_str(&v, "message_id")?,
            labeled: get_bool(&v, "labeled"),
        },
        "RebuildLabels" => BackendCommand::RebuildLabels,
        "SaveQuickReply" => BackendCommand::SaveQuickReply {
            id: req_str(&v, "id")?,
            shortcut: req_str(&v, "shortcut")?,
            message: req_str(&v, "message")?,
            keywords: get_str_vec(&v, "keywords"),
            count: get_i64(&v, "count") as i32,
        },
        "DeleteQuickReply" => BackendCommand::DeleteQuickReply { id: req_str(&v, "id")? },
        other => return Err(format!("unknown command type '{other}'")),
    })
}

fn chat_to_json(c: &LiveChat) -> Value {
    json!({
        "jid": c.jid,
        "title": c.title,
        "kind": match c.kind {
            LiveChatKind::Dm => "Dm",
            LiveChatKind::Group => "Group",
            LiveChatKind::Channel => "Channel",
            LiveChatKind::Broadcast => "Broadcast",
        },
        "preview": c.preview,
        "preview_sender": c.preview_sender,
        "timestamp": c.timestamp,
        "unread": c.unread,
        "unread_reported": c.unread_reported,
        "archived": c.archived,
        "locked": c.locked,
        "pinned": c.pinned,
        "ephemeral_secs": c.ephemeral_secs,
        "muted": c.muted,
        "mute_until": c.mute_until,
        "parent_jid": c.parent_jid,
        "is_parent": c.is_parent,
        "from_history": c.from_history,
    })
}

fn preview_to_json(p: &LivePreview) -> Value {
    json!({
        "title": p.title,
        "description": p.description,
        "url": p.url,
        "thumbnail": opt_b64_enc(&p.thumbnail),
    })
}

fn kind_to_json(k: &LiveMessageKind) -> Value {
    match k {
        LiveMessageKind::Text => json!({"kind": "Text"}),
        LiveMessageKind::Poll { question, options, multiple, my_votes, correct } => json!({
            "kind": "Poll",
            "question": question,
            "options": options.iter().map(|(l, v)| json!({"label": l, "votes": v})).collect::<Vec<_>>(),
            "multiple": multiple,
            "my_votes": my_votes,
            "correct": correct,
        }),
        LiveMessageKind::Event {
            name, description, start_time, end_time, location, join_link,
            scheduled_call, extra_guests, canceled, my_rsvp, going, maybe, not_going,
        } => json!({
            "kind": "Event",
            "name": name,
            "description": description,
            "start_time": start_time,
            "end_time": end_time,
            "location": location,
            "join_link": join_link,
            "scheduled_call": scheduled_call,
            "extra_guests": extra_guests,
            "canceled": canceled,
            "my_rsvp": my_rsvp.map(rsvp_str),
            "going": going,
            "maybe": maybe,
            "not_going": not_going,
        }),
        LiveMessageKind::Location { name, latitude, longitude } => json!({
            "kind": "Location",
            "name": name,
            "latitude": latitude,
            "longitude": longitude,
        }),
        LiveMessageKind::Order { order_id, token, item_count, total_amount_1000, currency, status } => json!({
            "kind": "Order",
            "order_id": order_id,
            "token": token,
            "item_count": item_count,
            "total_amount_1000": total_amount_1000,
            "currency": currency,
            "status": status,
        }),
        LiveMessageKind::Product {
            title, description, price_amount_1000, currency, retailer_id, url,
            catalog_title, footer, thumbnail,
        } => json!({
            "kind": "Product",
            "title": title,
            "description": description,
            "price_amount_1000": price_amount_1000,
            "currency": currency,
            "retailer_id": retailer_id,
            "url": url,
            "catalog_title": catalog_title,
            "footer": footer,
            "thumbnail": opt_b64_enc(thumbnail),
        }),
        LiveMessageKind::Contact { name, phone } => json!({
            "kind": "Contact",
            "name": name,
            "phone": phone,
        }),
        LiveMessageKind::Carousel { body, cards } => json!({
            "kind": "Carousel",
            "body": body,
            "cards": cards.iter().map(card_to_json).collect::<Vec<_>>(),
        }),
        LiveMessageKind::Buttons { footer, buttons, flavor } => json!({
            "kind": "Buttons",
            "footer": footer,
            "flavor": buttons_flavor_str(*flavor),
            "buttons": buttons.iter().map(button_to_json).collect::<Vec<_>>(),
        }),
        LiveMessageKind::ListMsg { description, button_label, footer, sections } => json!({
            "kind": "ListMsg",
            "description": description,
            "button_label": button_label,
            "footer": footer,
            "sections": sections.iter().map(section_to_json).collect::<Vec<_>>(),
        }),
        LiveMessageKind::Media { media, caption, seconds, size_bytes } => json!({
            "kind": "Media",
            "media": media_kind_str(*media),
            "caption": caption,
            "seconds": seconds,
            "size_bytes": size_bytes,
        }),
        LiveMessageKind::Other(label) => json!({"kind": "Other", "label": label}),
        LiveMessageKind::Unsupported(label) => json!({"kind": "Unsupported", "label": label}),
        LiveMessageKind::Unavailable => json!({"kind": "Unavailable"}),
        LiveMessageKind::Notice(nk) => json!({
            "kind": "Notice",
            "notice": match nk {
                LiveNoticeKind::Encryption => "Encryption",
                LiveNoticeKind::Business => "Business",
                LiveNoticeKind::MetaAi => "MetaAi",
                LiveNoticeKind::OneTimeCode => "OneTimeCode",
            }
        }),
    }
}

fn card_to_json(c: &LiveCard) -> Value {
    json!({
        "title": c.title,
        "body": c.body,
        "image": c.image,
        "thumbnail": opt_b64_enc(&c.thumbnail),
        "buttons": c.buttons,
    })
}

fn button_to_json(b: &LiveButton) -> Value {
    json!({
        "id": b.id,
        "text": b.text,
        "index": b.index,
        "action": b.action.as_ref().map(|a| match a {
            LiveButtonAction::Url(u) => json!({"type": "Url", "value": u}),
            LiveButtonAction::Call(c) => json!({"type": "Call", "value": c}),
            LiveButtonAction::CopyCode(c) => json!({"type": "CopyCode", "value": c}),
        }),
    })
}

fn section_to_json(s: &LiveListSection) -> Value {
    json!({
        "title": s.title,
        "rows": s.rows.iter().map(|r: &LiveListRow| json!({
            "id": r.id,
            "title": r.title,
            "description": r.description,
        })).collect::<Vec<_>>(),
    })
}

fn delivery_str(d: DeliveryState) -> &'static str {
    match d {
        DeliveryState::Sending => "Sending",
        DeliveryState::Failed => "Failed",
        DeliveryState::Sent => "Sent",
        DeliveryState::Delivered => "Delivered",
        DeliveryState::Read => "Read",
    }
}

fn message_to_json(m: &LiveMessage) -> Value {
    json!({
        "id": m.id,
        "server_id": m.server_id,
        "chat_jid": m.chat_jid,
        "sender": m.sender,
        "sender_jid": m.sender_jid,
        "body": m.body,
        "timestamp": m.timestamp,
        "from_me": m.from_me,
        "kind": kind_to_json(&m.kind),
        "reactions": m.reactions.iter().map(|(e, c)| json!({"emoji": e, "count": c})).collect::<Vec<_>>(),
        "my_reaction": m.my_reaction,
        "views_count": m.views_count,
        "quoted_sender": m.quoted_sender,
        "quoted_body": m.quoted_body,
        "quoted_id": m.quoted_id,
        "link_preview": m.link_preview.as_ref().map(preview_to_json),
        "edited": m.edited,
        "forwarded": m.forwarded,
        "forwarding_score": m.forwarding_score,
        "starred": m.starred,
        "pinned": m.pinned,
        "view_once": m.view_once,
        "expires_at": m.expires_at,
        "mentions": m.mentions,
        "photo_thumbnail": opt_b64_enc(&m.photo_thumbnail),
        "video_thumbnail": opt_b64_enc(&m.video_thumbnail),
        "video_width": m.video_width,
        "video_height": m.video_height,
        "voice_waveform": opt_b64_enc(&m.voice_waveform),
        "gif_playback": m.gif_playback,
        "video_note": m.video_note,
        "sticker_animated": m.sticker_animated,
        "sticker_lottie": m.sticker_lottie,
        "sticker_thumbnail": opt_b64_enc(&m.sticker_thumbnail),
        "document_name": m.document_name,
        "document_page_count": m.document_page_count,
        "document_thumbnail": opt_b64_enc(&m.document_thumbnail),
        "location_thumbnail": opt_b64_enc(&m.location_thumbnail),
        "photo_ref": m.photo_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "voice_ref": m.voice_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "video_ref": m.video_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "poster_ref": m.poster_ref.as_ref().map(poster_ref_to_json),
        "sticker_ref": m.sticker_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "document_ref": m.document_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "sender_verified_name": m.sender_verified_name,
        "sender_verified_level": m.sender_verified_level,
        "delivery": m.delivery.map(delivery_str),
        "from_history": m.from_history,
        "comment_parent_id": m.comment_parent_id,
    })
}

fn status_to_json(s: &LiveStatus) -> Value {
    json!({
        "id": s.id,
        "author_jid": s.author_jid,
        "author_name": s.author_name,
        "body": s.body,
        "timestamp": s.timestamp,
        "from_me": s.from_me,
        "kind": kind_to_json(&s.kind),
        "background_argb": s.background_argb,
        "reactions": s.reactions.iter().map(|(e, c)| json!({"emoji": e, "count": c})).collect::<Vec<_>>(),
        "my_reaction": s.my_reaction,
        "photo_thumbnail": opt_b64_enc(&s.photo_thumbnail),
        "video_thumbnail": opt_b64_enc(&s.video_thumbnail),
        "video_width": s.video_width,
        "video_height": s.video_height,
        "photo_ref": s.photo_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "video_ref": s.video_ref.as_ref().map(|r| ref_to_json(&r.direct_path, &r.media_key, &r.file_sha256, &r.file_enc_sha256, r.file_length)),
        "poster_ref": s.poster_ref.as_ref().map(poster_ref_to_json),
    })
}

fn channel_to_json(c: &LiveChannel) -> Value {
    json!({
        "jid": c.jid,
        "name": c.name,
        "description": c.description,
        "followers": c.followers,
        "verified": c.verified,
        "role": match c.role {
            LiveChannelRole::Guest => "Guest",
            LiveChannelRole::Follower => "Follower",
            LiveChannelRole::Admin => "Admin",
            LiveChannelRole::Owner => "Owner",
        },
        "muted": c.muted,
        "follower_muted": c.follower_muted,
        "invite_code": c.invite_code,
        "created_at": c.created_at,
    })
}

fn business_profile_to_json(p: &LiveBusinessProfile) -> Value {
    json!({
        "description": p.description,
        "email": p.email,
        "websites": p.websites,
        "categories": p.categories.iter().map(|c: &LiveBusinessCategory| json!({"id": c.id, "name": c.name})).collect::<Vec<_>>(),
        "address": p.address,
        "hours_timezone": p.hours_timezone,
        "hours": p.hours.iter().map(|h| json!({
            "day": h.day, "mode": h.mode, "open_minutes": h.open_minutes, "close_minutes": h.close_minutes,
        })).collect::<Vec<_>>(),
    })
}

fn product_to_json(p: &LiveProduct) -> Value {
    json!({
        "id": p.id,
        "name": p.name,
        "description": p.description,
        "price_amount_1000": p.price_amount_1000,
        "sale_amount_1000": p.sale_amount_1000,
        "price_currency": p.price_currency,
        "availability": p.availability,
        "hidden": p.hidden,
        "image_url": p.image_url,
    })
}

fn send_failure_to_json(f: &SendFailure) -> Value {
    json!({
        "kind": match f.kind {
            SendFailureKind::Timeout => "Timeout",
            SendFailureKind::Offline => "Offline",
            SendFailureKind::Rejected => "Rejected",
            SendFailureKind::Other => "Other",
        },
        "stage": match f.stage {
            SendFailureStage::PrepLid => "PrepLid",
            SendFailureStage::PrepDevices => "PrepDevices",
            SendFailureStage::PrepGroup => "PrepGroup",
            SendFailureStage::Write => "Write",
            SendFailureStage::Other => "Other",
        },
    })
}

fn restriction_to_json(r: &AccountRestriction) -> Value {
    json!({
        "kind": match r.kind {
            AccountRestrictionKind::ReachoutTimelock => "ReachoutTimelock",
            AccountRestrictionKind::NewChatCap => "NewChatCap",
        },
        "ends_at": r.ends_at,
    })
}

fn own_profile_to_json(p: &OwnProfile) -> Value {
    json!({
        "name": p.name,
        "jid": p.jid,
        "lid": p.lid,
        "about": p.about,
        "username": p.username,
        "photo": opt_b64_enc(&p.photo),
    })
}

fn call_record_to_json(r: &CallRecord) -> Value {
    json!({
        "id": r.id,
        "call_id": r.call_id,
        "chat_jid": r.chat_jid,
        "video": r.video,
        "outgoing": r.outgoing,
        "missed": r.missed,
        "duration_secs": r.duration_secs,
        "started_at": r.started_at,
    })
}

fn group_members_to_json(members: &[(String, String, bool, Option<String>)]) -> Vec<Value> {
    members
        .iter()
        .map(|(jid, name, is_admin, label)| json!({"jid": jid, "name": name, "is_admin": is_admin, "label": label}))
        .collect()
}

/// Converts a `BackendEvent` into a JSON object `{ "type": "...", ... }`.
pub fn event_to_json(event: &BackendEvent) -> Value {
    match event {
        BackendEvent::QrCode { payload, valid_for } => {
            let matrix = backend::qr_matrix(payload).ok().map(|m| {
                let bits: String = m.modules.iter().map(|&b| if b { '1' } else { '0' }).collect();
                json!({"size": m.size, "modules": bits})
            });
            json!({
                "type": "QrCode",
                "payload": payload,
                "valid_for_ms": valid_for.as_millis() as u64,
                "matrix": matrix,
            })
        }
        BackendEvent::QrExpired => json!({"type": "QrExpired"}),
        BackendEvent::PairCode { code } => json!({"type": "PairCode", "code": code}),
        BackendEvent::PasskeyRequired { request_options_json } => {
            json!({"type": "PasskeyRequired", "request_options_json": request_options_json})
        }
        BackendEvent::PasskeyConfirmation { code, skip_handoff_ux } => {
            json!({"type": "PasskeyConfirmation", "code": code, "skip_handoff_ux": skip_handoff_ux})
        }
        BackendEvent::PasskeyFailed { message, continuation } => {
            json!({"type": "PasskeyFailed", "message": message, "continuation": continuation})
        }
        BackendEvent::Connected { account } => json!({"type": "Connected", "account": account}),
        BackendEvent::LoggedOut => json!({"type": "LoggedOut"}),
        BackendEvent::TemporaryBan { code } => json!({"type": "TemporaryBan", "code": code}),
        BackendEvent::AccountRestricted { restriction } => {
            json!({"type": "AccountRestricted", "restriction": restriction_to_json(restriction)})
        }
        BackendEvent::MetaAiOffered { chat_jid } => {
            json!({"type": "MetaAiOffered", "chat_jid": chat_jid})
        }
        BackendEvent::ChatUpsert(chat) => json!({"type": "ChatUpsert", "chat": chat_to_json(chat)}),
        BackendEvent::MessageUpsert(msg) => json!({"type": "MessageUpsert", "message": message_to_json(msg)}),
        BackendEvent::MessageSent { chat_jid, message_id, echo_id, link_preview } => json!({
            "type": "MessageSent",
            "chat_jid": chat_jid,
            "message_id": message_id,
            "echo_id": echo_id,
            "link_preview": link_preview.as_ref().map(preview_to_json),
        }),
        BackendEvent::MessageSendFailed { chat_jid, message_id, failure } => json!({
            "type": "MessageSendFailed",
            "chat_jid": chat_jid,
            "message_id": message_id,
            "failure": send_failure_to_json(failure),
        }),
        BackendEvent::Receipt { chat_jid, message_ids, kind, at, actor } => json!({
            "type": "Receipt",
            "chat_jid": chat_jid,
            "message_ids": message_ids,
            "kind": match kind {
                ReceiptKind::Sent => "Sent",
                ReceiptKind::Delivered => "Delivered",
                ReceiptKind::Read => "Read",
                ReceiptKind::Played => "Played",
                ReceiptKind::ReadSelf => "ReadSelf",
                ReceiptKind::PlayedSelf => "PlayedSelf",
            },
            "at": at,
            "actor": actor,
        }),
        BackendEvent::ReactionUpdate { chat_jid, message_id, actor, emoji } => json!({
            "type": "ReactionUpdate", "chat_jid": chat_jid, "message_id": message_id,
            "actor": actor, "emoji": emoji,
        }),
        BackendEvent::ReactionFailed { chat_jid, message_id, message } => json!({
            "type": "ReactionFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::StarFailed { chat_jid, message_id, message } => json!({
            "type": "StarFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::PinFailed { chat_jid, message_id, message } => json!({
            "type": "PinFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::KeepFailed { chat_jid, message_id, message } => json!({
            "type": "KeepFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::MessageKept { chat_jid, message_id, kept } => json!({
            "type": "MessageKept", "chat_jid": chat_jid, "message_id": message_id, "kept": kept,
        }),
        BackendEvent::StatusPosted { text, message_id } => json!({
            "type": "StatusPosted", "text": text, "message_id": message_id,
        }),
        BackendEvent::StatusMediaPosted { status } => json!({
            "type": "StatusMediaPosted", "status": status_to_json(status),
        }),
        BackendEvent::StatusReceived { status } => json!({
            "type": "StatusReceived", "status": status_to_json(status),
        }),
        BackendEvent::StatusDeleted { message_id } => json!({"type": "StatusDeleted", "message_id": message_id}),
        BackendEvent::StatusPostFailed { message } => json!({"type": "StatusPostFailed", "message": message}),
        BackendEvent::StatusMuteChanged { author_jid, muted } => json!({
            "type": "StatusMuteChanged", "author_jid": author_jid, "muted": muted,
        }),
        BackendEvent::ChannelsListed { channels } => json!({
            "type": "ChannelsListed",
            "channels": channels.iter().map(channel_to_json).collect::<Vec<_>>(),
        }),
        BackendEvent::ChannelsListFailed { message } => json!({"type": "ChannelsListFailed", "message": message}),
        BackendEvent::ChannelFollowed { channel } => json!({"type": "ChannelFollowed", "channel": channel_to_json(channel)}),
        BackendEvent::ChannelUnfollowed { jid } => json!({"type": "ChannelUnfollowed", "jid": jid}),
        BackendEvent::ChannelCreated { channel } => json!({"type": "ChannelCreated", "channel": channel_to_json(channel)}),
        BackendEvent::ChannelHistoryFetched { jid, added, end_of_history } => json!({
            "type": "ChannelHistoryFetched", "jid": jid, "added": added, "end_of_history": end_of_history,
        }),
        BackendEvent::ChannelCountersUpdated { counters: LiveChannelCounters { jid, server_id, reactions, poll_votes } } => json!({
            "type": "ChannelCountersUpdated", "jid": jid, "server_id": server_id,
            "reactions": reactions.iter().map(|(e, c)| json!({"emoji": e, "count": c})).collect::<Vec<_>>(),
            "poll_votes": poll_votes.iter().map(|(h, c)| json!({"hash": hex::encode(h), "votes": c})).collect::<Vec<_>>(),
        }),
        BackendEvent::ChannelInfoFetched { info: LiveChannelInfo { channel, admin_count, follower_names } } => json!({
            "type": "ChannelInfoFetched", "channel": channel_to_json(channel),
            "admin_count": admin_count, "follower_names": follower_names,
        }),
        BackendEvent::ChannelDirectoryFetched { query, cursor, entries, next_cursor } => json!({
            "type": "ChannelDirectoryFetched", "query": query, "cursor": cursor,
            "entries": entries.iter().map(channel_to_json).collect::<Vec<_>>(),
            "next_cursor": next_cursor,
        }),
        BackendEvent::ChannelMuteSet { jid, muted } => json!({"type": "ChannelMuteSet", "jid": jid, "muted": muted}),
        BackendEvent::ChannelInfoUpdated { channel } => json!({"type": "ChannelInfoUpdated", "channel": channel_to_json(channel)}),
        BackendEvent::ChannelFollowerMuteSet { jid, muted } => json!({"type": "ChannelFollowerMuteSet", "jid": jid, "muted": muted}),
        BackendEvent::PollVote { chat_jid, message_id, voter_jid, from_me, selected } => json!({
            "type": "PollVote", "chat_jid": chat_jid, "message_id": message_id,
            "voter_jid": voter_jid, "from_me": from_me, "selected": selected,
        }),
        BackendEvent::PollVoteFailed { chat_jid, message_id, message } => json!({
            "type": "PollVoteFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::EventResponse { chat_jid, message_id, responder_jid, from_me, response, extra_guest_count } => json!({
            "type": "EventResponse", "chat_jid": chat_jid, "message_id": message_id,
            "responder_jid": responder_jid, "from_me": from_me, "response": rsvp_str(*response),
            "extra_guest_count": extra_guest_count,
        }),
        BackendEvent::EventEdited {
            chat_jid, message_id, name, description, start_time, end_time,
            location, join_link, scheduled_call, extra_guests, canceled,
        } => json!({
            "type": "EventEdited", "chat_jid": chat_jid, "message_id": message_id,
            "name": name, "description": description, "start_time": start_time, "end_time": end_time,
            "location": location, "join_link": join_link, "scheduled_call": scheduled_call,
            "extra_guests": extra_guests, "canceled": canceled,
        }),
        BackendEvent::MessageEdited { chat_jid, message_id, new_body } => json!({
            "type": "MessageEdited", "chat_jid": chat_jid, "message_id": message_id, "new_body": new_body,
        }),
        BackendEvent::MessageRevoked { chat_jid, message_id } => json!({
            "type": "MessageRevoked", "chat_jid": chat_jid, "message_id": message_id,
        }),
        BackendEvent::EditMessageFailed { chat_jid, message_id, message } => json!({
            "type": "EditMessageFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::RevokeMessageFailed { chat_jid, message_id, message } => json!({
            "type": "RevokeMessageFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::DisappearingChanged { chat_jid, duration_secs } => json!({
            "type": "DisappearingChanged", "chat_jid": chat_jid, "duration_secs": duration_secs,
        }),
        BackendEvent::DefaultDisappearingTimerChanged { duration_secs } => json!({
            "type": "DefaultDisappearingTimerChanged", "duration_secs": duration_secs,
        }),
        BackendEvent::MuteChanged { chat_jid, muted, mute_until } => json!({
            "type": "MuteChanged", "chat_jid": chat_jid, "muted": muted, "mute_until": mute_until,
        }),
        BackendEvent::PinChanged { chat_jid, pinned } => json!({"type": "PinChanged", "chat_jid": chat_jid, "pinned": pinned}),
        BackendEvent::ArchiveChanged { chat_jid, archived } => json!({"type": "ArchiveChanged", "chat_jid": chat_jid, "archived": archived}),
        BackendEvent::LockChanged { chat_jid, locked } => json!({"type": "LockChanged", "chat_jid": chat_jid, "locked": locked}),
        BackendEvent::StarChanged { chat_jid, message_id, starred } => json!({
            "type": "StarChanged", "chat_jid": chat_jid, "message_id": message_id, "starred": starred,
        }),
        BackendEvent::ChatReadChanged { chat_jid, read, unread_count } => json!({
            "type": "ChatReadChanged", "chat_jid": chat_jid, "read": read, "unread_count": unread_count,
        }),
        BackendEvent::ChatDeleted { chat_jid } => json!({"type": "ChatDeleted", "chat_jid": chat_jid}),
        BackendEvent::ChatCleared { chat_jid, delete_starred, last_message_timestamp } => json!({
            "type": "ChatCleared", "chat_jid": chat_jid, "delete_starred": delete_starred,
            "last_message_timestamp": last_message_timestamp,
        }),
        BackendEvent::MessageDeletedForMe { chat_jid, message_id } => json!({
            "type": "MessageDeletedForMe", "chat_jid": chat_jid, "message_id": message_id,
        }),
        BackendEvent::ChatActionFailed { chat_jid, action, message } => json!({
            "type": "ChatActionFailed", "chat_jid": chat_jid, "action": chat_action_to_json(*action), "message": message,
        }),
        BackendEvent::MessagePinChanged { chat_jid, message_id, pinned } => json!({
            "type": "MessagePinChanged", "chat_jid": chat_jid, "message_id": message_id, "pinned": pinned,
        }),
        BackendEvent::PrivacyState(map) => json!({"type": "PrivacyState", "settings": map}),
        BackendEvent::OwnProfile(p) => json!({"type": "OwnProfile", "profile": own_profile_to_json(p)}),
        BackendEvent::OwnProfileSaveFailed { message } => json!({"type": "OwnProfileSaveFailed", "message": message}),
        BackendEvent::Blocklist(list) => json!({"type": "Blocklist", "jids": list}),
        BackendEvent::IncomingCall { call_id, chat_jid, video, group_jid } => json!({
            "type": "IncomingCall", "call_id": call_id, "chat_jid": chat_jid, "video": video, "group_jid": group_jid,
        }),
        BackendEvent::CallAudioState { muted, speaker } => json!({
            "type": "CallAudioState", "muted": muted, "speaker": speaker,
        }),
        BackendEvent::CallAudioFailed { control, message } => json!({
            "type": "CallAudioFailed",
            "control": match control { CallAudioControl::Mute => "Mute", CallAudioControl::Speaker => "Speaker" },
            "message": message,
        }),
        BackendEvent::CallChanged { call_id, chat_jid, phase, seconds, reason } => json!({
            "type": "CallChanged", "call_id": call_id, "chat_jid": chat_jid,
            "phase": match phase {
                CallPhase::Ringing => "Ringing",
                CallPhase::Connecting => "Connecting",
                CallPhase::Active => "Active",
                CallPhase::Ended => "Ended",
            },
            "seconds": seconds, "reason": reason,
        }),
        BackendEvent::CallMissed { call_id, chat_jid, at } => json!({
            "type": "CallMissed", "call_id": call_id, "chat_jid": chat_jid, "at": at,
        }),
        BackendEvent::CallHistoryRecord { record } => json!({
            "type": "CallHistoryRecord", "record": call_record_to_json(record),
        }),
        BackendEvent::CallParticipants { participants } => json!({
            "type": "CallParticipants",
            "participants": participants.iter().map(|p: &CallParticipant| json!({
                "jid": p.jid, "state": p.state, "hand_raised": p.hand_raised, "sharing": p.sharing,
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::CallWaitingRoom { is_admin, approval_required, users } => json!({
            "type": "CallWaitingRoom", "is_admin": is_admin, "approval_required": approval_required,
            "users": users.iter().map(|u: &CallWaitingUser| json!({"jid": u.jid, "phone": u.phone})).collect::<Vec<_>>(),
        }),
        BackendEvent::CallControlFailed { control, message } => json!({
            "type": "CallControlFailed",
            "control": match control {
                CallControl::Reaction => "Reaction",
                CallControl::Approval => "Approval",
                CallControl::WaitingAdmit => "WaitingAdmit",
                CallControl::Video => "Video",
                CallControl::Hand => "Hand",
                CallControl::Invite => "Invite",
            },
            "message": message,
        }),
        BackendEvent::MediaSaved { chat_jid, message_id, path } => json!({
            "type": "MediaSaved", "chat_jid": chat_jid, "message_id": message_id, "path": path,
        }),
        BackendEvent::MediaDownloadFailed { chat_jid, message_id, message } => json!({
            "type": "MediaDownloadFailed", "chat_jid": chat_jid, "message_id": message_id, "message": message,
        }),
        BackendEvent::PhotoBytes { chat_jid, message_id, bytes } => json!({
            "type": "PhotoBytes", "chat_jid": chat_jid, "message_id": message_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::VoiceBytes { chat_jid, message_id, bytes } => json!({
            "type": "VoiceBytes", "chat_jid": chat_jid, "message_id": message_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::VideoBytes { chat_jid, message_id, bytes } => json!({
            "type": "VideoBytes", "chat_jid": chat_jid, "message_id": message_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::VideoReady { chat_jid, message_id, path } => json!({
            "type": "VideoReady", "chat_jid": chat_jid, "message_id": message_id, "path": path,
        }),
        BackendEvent::VideoPosterBytes { chat_jid, message_id, bytes } => json!({
            "type": "VideoPosterBytes", "chat_jid": chat_jid, "message_id": message_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::StickerBytes { chat_jid, message_id, bytes } => json!({
            "type": "StickerBytes", "chat_jid": chat_jid, "message_id": message_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::AvatarBytes { jid, generation, picture_id, bytes } => json!({
            "type": "AvatarBytes", "jid": jid, "generation": generation, "picture_id": picture_id, "bytes": b64_enc(bytes),
        }),
        BackendEvent::AvatarMissing { jid, generation } => json!({
            "type": "AvatarMissing", "jid": jid, "generation": generation,
        }),
        BackendEvent::AvatarChanged { jid } => json!({"type": "AvatarChanged", "jid": jid}),
        BackendEvent::TypingReceived { chat_jid, typing } => json!({
            "type": "TypingReceived", "chat_jid": chat_jid, "typing": typing,
        }),
        BackendEvent::PresenceReceived { chat_jid, online, last_seen } => json!({
            "type": "PresenceReceived", "chat_jid": chat_jid, "online": online, "last_seen": last_seen,
        }),
        BackendEvent::GroupMembers { chat_jid, members, own_admin, own_label } => json!({
            "type": "GroupMembers", "chat_jid": chat_jid,
            "members": group_members_to_json(members), "own_admin": own_admin, "own_label": own_label,
        }),
        BackendEvent::GroupInviteLink { chat_jid, link } => json!({
            "type": "GroupInviteLink", "chat_jid": chat_jid, "link": link,
        }),
        BackendEvent::GroupModesState { chat_jid, announce, locked } => json!({
            "type": "GroupModesState", "chat_jid": chat_jid, "announce": announce, "locked": locked,
        }),
        BackendEvent::GroupApprovalState { chat_jid, enabled } => json!({
            "type": "GroupApprovalState", "chat_jid": chat_jid, "enabled": enabled,
        }),
        BackendEvent::JoinRequests { chat_jid, requests } => json!({
            "type": "JoinRequests", "chat_jid": chat_jid,
            "requests": requests.iter().map(|(j, n)| json!({"jid": j, "name": n})).collect::<Vec<_>>(),
        }),
        BackendEvent::ReportedMessages { chat_jid, reports } => json!({
            "type": "ReportedMessages", "chat_jid": chat_jid,
            "reports": reports.iter().map(|r: &ReportedMessageEntry| json!({
                "message_id": r.message_id, "reporters": r.reporters,
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::GroupHistoryReported { chat_jid, added, refused, report } => json!({
            "type": "GroupHistoryReported", "chat_jid": chat_jid, "added": added,
            "refused": refused.iter().map(|(j, r)| json!({"jid": j, "reason": r})).collect::<Vec<_>>(),
            "report": match report {
                HistoryShareReport::Shared { messages } => json!({"state": "Shared", "messages": messages}),
                HistoryShareReport::NotRequested => json!({"state": "NotRequested"}),
                HistoryShareReport::Skipped { reason } => json!({"state": "Skipped", "reason": reason}),
                HistoryShareReport::Failed { error, retryable } => json!({"state": "Failed", "error": error, "retryable": retryable}),
            }
        }),
        BackendEvent::ParticipantsRefused { chat_jid, op, refused } => json!({
            "type": "ParticipantsRefused", "chat_jid": chat_jid, "op": participant_op_str(*op),
            "refused": refused.iter().map(|(j, r)| json!({"jid": j, "reason": r})).collect::<Vec<_>>(),
        }),
        BackendEvent::CommunityCreated { jid, name } => json!({"type": "CommunityCreated", "jid": jid, "name": name}),
        BackendEvent::ParticipatingCommunities { communities } => json!({
            "type": "ParticipatingCommunities",
            "communities": communities.iter().map(|c: &CommunityOverview| json!({
                "jid": c.jid, "name": c.name, "description": c.description, "participant_count": c.participant_count,
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::CommunitySubgroups { community_jid, subgroups } => json!({
            "type": "CommunitySubgroups", "community_jid": community_jid,
            "subgroups": subgroups.iter().map(|s: &CommunitySubgroupInfo| json!({
                "jid": s.jid, "subject": s.subject, "participant_count": s.participant_count,
                "is_default_sub_group": s.is_default_sub_group, "is_general_chat": s.is_general_chat,
                "is_hidden_group": s.is_hidden_group,
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::CommunitySubgroupCreated { community_jid, group } => json!({
            "type": "CommunitySubgroupCreated", "community_jid": community_jid, "group": chat_to_json(group),
        }),
        BackendEvent::CommunitySubgroupJoined { community_jid, group } => json!({
            "type": "CommunitySubgroupJoined", "community_jid": community_jid, "group": chat_to_json(group),
        }),
        BackendEvent::CommunityDeactivated { community_jid } => json!({"type": "CommunityDeactivated", "community_jid": community_jid}),
        BackendEvent::CommunityLinkedParticipants { community_jid, members } => json!({
            "type": "CommunityLinkedParticipants", "community_jid": community_jid, "members": group_members_to_json(members),
        }),
        BackendEvent::ContactResolved { chat, alt_jid } => json!({
            "type": "ContactResolved", "chat": chat_to_json(chat), "alt_jid": alt_jid,
        }),
        BackendEvent::ContactNotFound { phone } => json!({"type": "ContactNotFound", "phone": phone}),
        BackendEvent::ContactAbout { chat_jid, about } => json!({"type": "ContactAbout", "chat_jid": chat_jid, "about": about}),
        BackendEvent::ContactInfo { chat_jid, info } => json!({
            "type": "ContactInfo", "chat_jid": chat_jid,
            "info": info.as_ref().map(|i| json!({
                "jid": i.jid, "pn_jid": i.pn_jid, "lid": i.lid, "about": i.about,
                "picture_id": i.picture_id, "is_business": i.is_business,
                "verified_name": i.verified_name, "username": i.username,
            })),
        }),
        BackendEvent::BusinessProfileFetched { chat_jid, profile } => json!({
            "type": "BusinessProfileFetched", "chat_jid": chat_jid,
            "profile": profile.as_ref().map(business_profile_to_json),
        }),
        BackendEvent::CatalogFetched { chat_jid, products, after_cursor } => json!({
            "type": "CatalogFetched", "chat_jid": chat_jid,
            "products": products.iter().map(product_to_json).collect::<Vec<_>>(),
            "after_cursor": after_cursor,
        }),
        BackendEvent::CollectionsFetched { chat_jid, collections } => json!({
            "type": "CollectionsFetched", "chat_jid": chat_jid,
            "collections": collections.iter().map(|c: &LiveCollection| json!({
                "id": c.id, "name": c.name,
                "products": c.products.iter().map(product_to_json).collect::<Vec<_>>(),
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::ProductImageBytes { url, bytes } => json!({
            "type": "ProductImageBytes", "url": url, "bytes": b64_enc(bytes),
        }),
        BackendEvent::OrderDetailsFetched { chat_jid, order_id, order: LiveOrder { items, subtotal_amount_1000, total_amount_1000, currency } } => json!({
            "type": "OrderDetailsFetched", "chat_jid": chat_jid, "order_id": order_id,
            "order": {
                "items": items.iter().map(|i: &LiveOrderItem| json!({
                    "name": i.name, "price_amount_1000": i.price_amount_1000,
                    "price_currency": i.price_currency, "quantity": i.quantity,
                    "variant": i.variant.iter().map(|(k, v)| json!({"dimension": k, "value": v})).collect::<Vec<_>>(),
                })).collect::<Vec<_>>(),
                "subtotal_amount_1000": subtotal_amount_1000,
                "total_amount_1000": total_amount_1000,
                "currency": currency,
            }
        }),
        BackendEvent::OwnBusinessProfileFetched { profile } => json!({
            "type": "OwnBusinessProfileFetched", "profile": profile.as_ref().map(business_profile_to_json),
        }),
        BackendEvent::OwnBusinessProfileSaved => json!({"type": "OwnBusinessProfileSaved"}),
        BackendEvent::BusinessCategoriesFetched { categories } => json!({
            "type": "BusinessCategoriesFetched",
            "categories": categories.iter().map(|c| json!({"id": c.id, "name": c.name})).collect::<Vec<_>>(),
        }),
        BackendEvent::LabelEdited { label_id, name, color, predefined_id, list_type, deleted } => json!({
            "type": "LabelEdited", "label_id": label_id, "name": name, "color": color,
            "predefined_id": predefined_id, "list_type": list_type, "deleted": deleted,
        }),
        BackendEvent::ChatLabelChanged { label_id, chat_jid, labeled } => json!({
            "type": "ChatLabelChanged", "label_id": label_id, "chat_jid": chat_jid, "labeled": labeled,
        }),
        BackendEvent::MessageLabelChanged { label_id, chat_jid, message_id, labeled } => json!({
            "type": "MessageLabelChanged", "label_id": label_id, "chat_jid": chat_jid,
            "message_id": message_id, "labeled": labeled,
        }),
        BackendEvent::LabelDeleted { label_id } => json!({"type": "LabelDeleted", "label_id": label_id}),
        BackendEvent::LabelsRebuilt { labels, chat_labels } => json!({
            "type": "LabelsRebuilt",
            "labels": labels.iter().map(|l: &LiveLabel| json!({
                "id": l.id, "name": l.name, "color": l.color,
                "predefined_id": l.predefined_id, "list_type": l.list_type,
            })).collect::<Vec<_>>(),
            "chat_labels": chat_labels.iter().map(|(c, l)| json!({"chat_jid": c, "label_id": l})).collect::<Vec<_>>(),
        }),
        BackendEvent::LabelActionFailed { action, message } => json!({
            "type": "LabelActionFailed",
            "action": match action {
                LabelAction::Save { label_id, name, color } => json!({"kind": "Save", "label_id": label_id, "name": name, "color": color}),
                LabelAction::SetChat { label_id, chat_jid, labeled } => json!({"kind": "SetChat", "label_id": label_id, "chat_jid": chat_jid, "labeled": labeled}),
                LabelAction::SetMessage { label_id, chat_jid, message_id, labeled } => json!({"kind": "SetMessage", "label_id": label_id, "chat_jid": chat_jid, "message_id": message_id, "labeled": labeled}),
            },
            "message": message,
        }),
        BackendEvent::QuickReplyEdited { id, shortcut, message, keywords, count, deleted } => json!({
            "type": "QuickReplyEdited", "id": id, "shortcut": shortcut, "message": message,
            "keywords": keywords, "count": count, "deleted": deleted,
        }),
        BackendEvent::QuickReplyDeleted { id } => json!({"type": "QuickReplyDeleted", "id": id}),
        BackendEvent::FavoritesSync { chat_jids } => json!({"type": "FavoritesSync", "chat_jids": chat_jids}),
        BackendEvent::HistoryPageFetched { chat_jid, added, end_of_history } => json!({
            "type": "HistoryPageFetched", "chat_jid": chat_jid, "added": added, "end_of_history": end_of_history,
        }),
        BackendEvent::HistoryBoundary { chat_jid, more_on_phone } => json!({
            "type": "HistoryBoundary", "chat_jid": chat_jid, "more_on_phone": more_on_phone,
        }),
        BackendEvent::HistoryFetchFailed { chat_jid, message } => json!({
            "type": "HistoryFetchFailed", "chat_jid": chat_jid, "message": message,
        }),
        BackendEvent::MessageUnavailable { chat_jid, message_id, sender_jid, from_me, timestamp } => json!({
            "type": "MessageUnavailable", "chat_jid": chat_jid, "message_id": message_id,
            "sender_jid": sender_jid, "from_me": from_me, "timestamp": timestamp,
        }),
        BackendEvent::ConnectionLost { reason } => json!({"type": "ConnectionLost", "reason": reason}),
        BackendEvent::SyncProgress { percent } => json!({"type": "SyncProgress", "percent": percent}),
        BackendEvent::SyncCompleted => json!({"type": "SyncCompleted"}),
        BackendEvent::SyncInterrupted => json!({"type": "SyncInterrupted"}),
        BackendEvent::ChatCommunity { chat_jid, parent_jid, is_parent } => json!({
            "type": "ChatCommunity", "chat_jid": chat_jid, "parent_jid": parent_jid, "is_parent": is_parent,
        }),
        BackendEvent::ChatRenamed { chat_jid, title, authoritative } => json!({
            "type": "ChatRenamed", "chat_jid": chat_jid, "title": title, "authoritative": authoritative,
        }),
        BackendEvent::SenderNamed { sender_jid, name } => json!({
            "type": "SenderNamed", "sender_jid": sender_jid, "name": name,
        }),
        BackendEvent::SavedContacts { contacts } => json!({
            "type": "SavedContacts",
            "contacts": contacts.iter().map(|c: &SavedContact| json!({
                "jid": c.jid, "name": c.name, "alt_jids": c.alt_jids,
            })).collect::<Vec<_>>(),
        }),
        BackendEvent::Crashed { summary, restarted } => json!({
            "type": "Crashed", "summary": summary, "restarted": restarted,
        }),
        BackendEvent::Error { message } => json!({"type": "Error", "message": message}),
        other => json!({"type": "RawEvent", "debug": format!("{other:?}").chars().take(500).collect::<String>()}),
    }
}

/// Computes a QR matrix JSON `{ "size": N, "modules": "0101..." }`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QrMatrixJson {
    pub size: usize,
    pub modules: String,
}

pub fn encode_qr_matrix(payload: &str) -> Result<QrMatrixJson, String> {
    let m = backend::qr_matrix(payload)?;
    let modules: String = m.modules.iter().map(|&b| if b { '1' } else { '0' }).collect();
    Ok(QrMatrixJson { size: m.size, modules })
}
