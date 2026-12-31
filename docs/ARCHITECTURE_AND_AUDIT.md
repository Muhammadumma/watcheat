# P Life — Architecture, Audit & Capability Reference

## 1. Repository Audit (Phase 1)

- **Repository Path**: `c:\Users\DEV MUHAMMAD\Music\zip\public\assets\images\apk`
- **Technology Stack**:
  - Android: Kotlin `2.0.21`, Jetpack Compose BOM `2024.12.01`, Material 3, AGP `8.7.3`, Gradle `8.11.1`, JDK 17, `minSdk 26`, `compileSdk 35`, `targetSdk 35`
  - Multimedia & Security: AndroidX Media3 `1.5.1` (`exoplayer`, `ui`, `transformer`, `effect`, `common`), AndroidX Biometric `1.1.0`, AndroidX Fragment `1.8.5`, Android Keystore AES-256-GCM, `MediaStore`, `Storage Access Framework`, `MediaExtractor`/`MediaMuxer`/`MediaMetadataRetriever`/`MediaCodecList`
  - Native Bridge: Rust JNI library `libwhatnext_android.so` (`arm64-v8a` & `x86_64`) wrapping `whatsapp-rust` via JSON command/event channels (`NativeBridge.kt`)
  - Persistence: Per-account SQLite WAL databases (`ArchiveDb.kt` v3 for WhatsApp chats/messages/calls/labels/quick replies/statuses; `StudioProjectDb.kt` for non-destructive studio projects, drafts, autosave, export history, and favorites) + `AppSettingsStore.kt` (`SharedPreferences`)
- **Current WhatsApp Connection Method**:
  - Multi-device companion linking via QR code (`ConnectQr`) or 8-digit pairing code (`ConnectPairCode`), racing WebSocket endpoints on port 443 and 5222 with upfront Rustls initialization, kept alive in background by `WhatsAppKeepAliveService` (`foregroundServiceType="dataSync"`).
  - Events polled in batches of up to 256 via `nativePollEvents`, reduced atomically into `AppState`, and persisted in single SQLite WAL transactions.

## 2. Broken Features Found & Repaired

1. **Status Updates & Viewer**:
   - `StatusCardTile` only decoded bundled demo `assetName` and ignored `thumbnailB64` and `localPath`.
   - `StatusViewerDialog` only displayed one item without grouping by contact, Recent/Viewed sections, swipe/tap navigation, pause/resume, mute/unmute audio, ExoPlayer video playback, or save/share/repost/edit actions.
   - `WhatNextRepository.postTextStatus` omitted `recipients`, causing Rust `dispatch_status.rs` to reject every post.
   - `toggleStatusMute` never emitted `SetStatusMute` to Rust.
   - `PhotoBytes`/`VideoBytes`/`VideoReady`/`MediaSaved` only updated `messagesByChat`, ignoring `status@broadcast` statuses.
   - Statuses were not persisted in `ArchiveDb`, losing synced statuses on restart.
   - `rust-bridge/src/protocol.rs` `status_to_json` omitted media refs (updated in source for future native rebuilds; live statuses fetch via `proto_cache`).
2. **Online Presence & Privacy**:
   - `PresenceReceived` dropped `last_seen`; Settings privacy rows did not send `SetPrivacy` / `SetOwnPresence` to Rust.
   - Added transparent Privacy Dashboard distinguishing P Life connection activity from legitimately received WhatsApp presence, biometric unlock, inactivity auto-lock, sensitive preview masking, and AES-256-GCM local Private Vault.
3. **Contact Names & Profiles**:
   - `Chat` merged all name sources into a single `title`. Added distinct `savedContactName`, `pushName`, `businessName`, `customDisplayName`, and `phoneNumber` fields with configurable `ContactNameFormat` and searchable/sortable Contacts Directory.
4. **Studio, Export & Smart Media Tools**:
   - Replaced the single-photo-only staging dialog with a modular CapCut-inspired Studio (`StudioHomeScreen`, `VideoEditorScreen`, `PhotoEditorScreen`, `ExportConfigSheet`) backed by non-destructive models, Media3 `Transformer` export, real `PhotoRenderEngine`, and real `SmartMediaToolsEngine`.

## 3. Modular Package Structure

```
com.whatnext.android
├── bridge/          # JNI bridge to libwhatnext_android.so
├── data/            # ArchiveDb (v3 WAL), AppSettingsStore, WhatNextRepository, DemoData
├── model/           # AppState, Chat, Message, StatusPost, ContactNameFormat, AppSettings
├── service/         # WhatsAppKeepAliveService
├── status/          # StatusMediaManager (MediaStore/SAF), StatusViewerOverlay (ExoPlayer)
├── contacts/        # ContactNameResolver, ContactsDirectoryScreen
├── privacy/         # SecurityVaultManager (Keystore AES-GCM + Biometric), PrivacyDashboardScreen
├── studio/
│   ├── model/       # StudioModels (non-destructive project, tracks, clips, keyframes, export)
│   ├── engine/      # TimelineEngine, KeyframeInterpolator, SpeedCurveEngine, SrtCodec,
│   │                # ExportEngine, StudioRenderPipeline (Media3), PhotoRenderEngine, StudioProjectDb
│   └── ui/          # StudioHomeScreen, VideoEditorScreen, PhotoEditorScreen, ExportConfigSheet
├── tools/           # SmartMediaToolsEngine (real MediaExtractor/Muxer/Hash/Bitmap), SmartToolsScreen
└── ui/              # MainShell, ChatsTab, UpdatesTab, CommunitiesTab, CallsTab, ConversationScreen,
                     # InfoScreens, BusinessScreens, SettingsScreens, AppLockScreen, ConnectScreen
```

## 4. Supported vs Unsupported WhatsApp Capabilities

| Capability | Status | Notes |
| --- | --- | --- |
| Companion link (QR / 8-digit code) | Supported | Standard multi-device protocol via `whatsapp-rust` |
| Recent & historical chats/messages | Supported | Batched `HistorySync` ingestion + `FetchOlderMessages` |
| Accessible statuses (image/video/text) | Supported | Only statuses legitimately delivered to the linked companion |
| Posting text/media status | Supported | Requires non-empty audience; Business linked devices blocked by WhatsApp protocol |
| Saving accessible status media | Supported | Uses `MediaStore` (`Pictures/P Life Statuses`, `Movies/P Life Statuses`) or app folder; no recompression when full file is available |
| Contact online / last seen | Partial / Authorized only | Only displayed when WhatsApp actually delivers `PresenceReceived` under the contact's privacy settings |
| Bypassing privacy / viewing hidden online status | Unsupported (Not implemented) | Intentionally never bypassed |
| Guaranteed total invisibility | Unsupported | WhatsApp server controls companion presence visibility |
| Local Vault encryption | Supported | Android Keystore AES-256-GCM inside app-private storage |
| Cloud backup of Studio projects | Not configured | Projects are stored locally with autosave & draft recovery |
| On-device AI speech-to-text / AI super-resolution | Not bundled | Manual captions + `.srt` import/export supported; no fake AI simulation |
| H.264 / H.265 MP4 hardware export | Supported | Probed dynamically via `MediaCodecList` with safe fallback |

## 5. Release Build & Signing Instructions

```powershell
# Using JDK 17, Android SDK 35, and clean Gradle 8.11.1
$env:JAVA_HOME = "C:\AndroidToolchain\jdk-17"
$env:ANDROID_HOME = "C:\AndroidToolchain\android-sdk"
C:\AndroidToolchain\gradle-8.11.1\gradle-8.11.1\bin\gradle.bat testDebugUnitTest assembleDebug --no-daemon
```

For production release signing:
1. Generate a release keystore (`keytool -genkey -v -keystore plife-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias plife`).
2. Configure `signingConfigs.create("release")` in `app/build.gradle.kts` reading `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from environment variables or an untracked `keystore.properties` file.
3. Run `gradle assembleRelease --no-daemon` and verify with `apksigner verify --print-certs`.
4. Never commit `.jks` keystores or signing passwords to source control.
