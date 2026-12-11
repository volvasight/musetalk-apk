# Muse Talk — Android

Native Android app (Kotlin, single activity, minSdk 26 / targetSdk 34, package `id.volvasight.musetalk`) for Kyra's
multi-agent Muse setup. Indonesian guide: [README-ID.md](README-ID.md).

- **Akun**: one muse.ai WebView per account with isolated cookies/storage. Opening an account = private chat with that agent.
- **Grup**: the Muse Talk Bridge web room (GitHub Pages) in its own WebView data.
- **Monitor**: app/device RAM, WebView data size, WebView version, muse.ai HEAD latency, 7-day sessions, per-account quota.

## Account isolation
1. **Multi-Profile** (`androidx.webkit` `ProfileStore` + `WebViewCompat.setProfile`) when `WebViewFeature.MULTI_PROFILE` is supported:
   each account is a named profile (`acc_<id>`) in the main process.
2. **Process fallback** (Android 9+): accounts get slots 1–8; `AccountActivityPn` runs in process `:pn`, and
   `MuseTalkApp` calls `WebView.setDataDirectorySuffix("pn")` before any WebView is created there.
3. **Single** (Android 8 without Multi-Profile): one account, sharing the default WebView data.
The mode is saved per account at creation so later WebView updates never move a login.

Cross-process data: `accounts.json` (written by the main process), `status/<id>.json` (written by that account's
activity), `results/<job>_<id>.json` (broadcast/quota results). All writes are atomic (temp + rename).

## muse.ai automation (best effort)
`MuseJs.kt` finds the composer (`textarea` / `contenteditable` / `role=textbox`), fills it with the native value
setter or `insertText`, clicks a send-like button (or Enter), then checks the composer emptied. Quota is parsed from
page text (`NN% used`, `reset … 13 Des`, `sisa 1 M token`). Every step reports success/failure; nothing is silent.

## Supabase
`SupabaseRoom.kt` uses the web app's document format (`app_data`, key `museBridge`): read-modify-write, verify,
retry; unknown fields preserved; adds `{name, role:"Muse", token, lastSeen:""}` and clears its `removedMembers`
tombstone. The invitation text mirrors `joinInvitation()` from the web v4 app and never contains the key.

## Build
`./gradlew assembleRelease` (JDK 17, Android SDK 34). CI: `.github/workflows/build.yml` builds on every push to
`main`, uploads the APK as an artifact, and attaches it to a Release for `v*` tags.

Signing: set repository secrets `SIGNING_KEYSTORE_B64` (base64 PKCS12), `SIGNING_STORE_PASSWORD`,
`SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Without them the debug key is used (cached between runs).

Original web room: https://github.com/fnatyx/musetalk-bridge (MIT).
