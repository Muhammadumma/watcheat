# P Life for Android (`0.3.1`)

A native Android messaging app (**P Life**) built with **Kotlin + Jetpack Compose + Material 3** on top of WhatNext's actual **Rust `core` and `backend` (`whatsapp-rust`) crates** over JNI.

## Output APKs
- `p-life.apk` — release APK (`arm64-v8a` and `x86_64`, `minSdk 26`, `targetSdk 35`)
- `p-life-debug.apk` — debug APK (`arm64-v8a` and `x86_64`, `minSdk 26`, `targetSdk 35`)

## Build & Test on GitHub Actions
This repository includes `.github/workflows/android-apk.yml` (**Build P Life Android APK**):
1. Push a commit to `main`/`master`/`staging`, open a PR touching `apk/**`, or open the **Actions** tab → **Build P Life Android APK** → **Run workflow**.
2. Choose `both`, `debug`, or `release`.
3. The workflow runs:
   - Rust JNI bridge unit tests (`cargo test --lib` in `apk/rust-bridge`)
   - Android cross-compilation for `arm64-v8a` and `x86_64` with NDK r27c + `llvm-nm` JNI symbol checks
   - Android unit tests (`./gradlew testDebugUnitTest`)
   - APK assembly (`assembleDebug` / `assembleRelease`), `apksigner verify`, `aapt2 dump badging`, and zip content audit
4. Download the installable APK from the **`p-life-apk`** artifact on the completed workflow run (or from **Releases** on `v*` / `android-*` tag pushes).

## Features & Architecture
- **`rust-bridge/`** — Standalone Cargo crate (`cdylib` -> `libwhatnext_android.so`) linking `../../crates/core` and `../../crates/backend` (`features = ["whatsapp"]`) with bundled SQLite3 (`libsqlite3-sys`) and JNI bindings for `com.whatnext.android.bridge.NativeBridge`.
- **`app/`** — Jetpack Compose Material 3 Android app implementing:
  - **Phone-Number Sign Up** (default onboarding flow): 3-step WhatsApp-style wizard (`Enter phone` with 230-country dial picker → confirmation dialog → `6-digit verification code` with resend countdown → `Profile info` with avatar preview + name + About status) persisted locally in per-account storage with a welcome self-chat
  - **Link Existing Device**: live QR matrix canvas, Phone number 8-tile pairing code, Passkey confirmation gate, and **Demo session** mode
  - Exact Dark & Light token tables + `portrait_ground()` derivation + opt-in **Custom Theme Studio** (accent presets, gradient, corner radius scale, saturation/contrast, WCAG contrast warnings, wallpaper presets)
  - Exact **EN / ID** localization catalogs (2,337 keys each, 1:1 parity generated from `crates/gpui/src/`)
  - **App Lock PIN** gate (20,000-round salted SHA-256 matching `crates/core/src/lockcode.rs`)
  - **Chats**: filter chips, custom label chips, pinned/muted/unread/`@` mention badges, archived & locked folders, long-press action sheet, 3-dot overflow menu, Meta AI & New Chat FABs
  - **Conversation**: rich markdown/link/mention text, quote jump, photo/video tiles & viewer, 4-tool photo staging editor (Crop, Pen w/ 6 colors, Text, Sticker, Rotate 90°, Undo/Redo, HD, View Once), voice notes with waveform & `1x/1.5x/2x` speed, 3-tab Emoji/Stickers/GIFs picker, documents, polls (live voting), events (RSVP & tallies), location/contact/order/product/carousel/button cards, `/quick-reply` popup, in-chat search strip, pinned message bar, detailed message info receipt timeline, forward, edit, star, pin, delete for me/everyone
  - **Updates**: Status feed with collapsible Muted updates, full-screen Status viewer (mute/heart/reply) & text status composer, Status privacy dialog, Channels list, searchable Find channels directory with category filter chips, Create channel
  - **Communities**: Community overview, dedicated Community Home view (expandable description, Announcements + subgroups, Add group, Join via link, Copy invite link, Exit community), Create community
  - **Calls**: All/Missed filter, T9 Dialpad, Favorites, Call link creation, Call history detail, full-screen active/incoming call overlay
  - **Info**: Contact / Business Profile / Catalog / Product Detail, 3-tab Media/Docs/Links gallery, Starred, Notifications, Disappearing timer, 60-digit + QR Encryption, Chat Lock, Group Settings/Invite/Add Participants/Join Requests/Reported, Channel Admin/Followers
  - **Business Tools (17 pages)**: Tools, Profile, Hours, Catalog, Product Detail, Item Editor, Cart, Orders, Order Detail, Away Message, Greeting Message, Quick Replies, Quick Reply Editor, Labels (20-swatch native palette), Label Editor, Custom Lists, Payments
  - **Global Search**: kind filter chips (`All`, `Photos`, `Videos`, `Links`, `Gifs`, `Audio`, `Documents`, `Polls`), recent searches, sectioned Chats & Messages results
  - **Settings (25+ pages)**: Mobile doodle header + thought bubble + 128dp own avatar, My QR code, multi-account slots, Privacy, Chats, Wallpaper Studio, Font Size, Notifications, Storage breakdown bar, Cache, Advanced (Language, Custom Theme Studio, App Icon, App Lock, Debug Logging, Bug Center, Diagnostics), Update Check, Help, and About

## Install on a Device
```powershell
adb install -r p-life.apk
```
Or copy `p-life.apk` to your Android phone and tap it to install (enable *Install unknown apps* if prompted).

## Local Rebuild
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```
Or run `.\build-apk.ps1` (with NDK r27c installed).
