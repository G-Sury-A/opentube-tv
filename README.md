# OpenTube TV

A lightweight, native, **ad-free YouTube client for Android TV** built with **Jetpack Compose for TV** and **AndroidX Media3 (ExoPlayer)** — with built-in **SponsorBlock**, **For You** recommendations, **Watch History resume**, **YouTube link handling**, and optional **multi-account Google TV OAuth sign-in**.

---

## Features

- **Zero Ads & Clean Streams:** Extracts direct adaptive video/audio streams using [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) with a modular InnerTube (`/youtubei/v1/player`) fallback — ignoring ad pods and `adPlacements`.
- **Smooth Hardware-Friendly Playback:** Media3 `MergingMediaSource` pairs video-only + Opus/AAC audio tracks, caps **Auto** quality to your TV's display resolution (no choppy 4K decode on 1080p TVs), and prioritizes **H.264 / VP9** over **AV1** for older Android TV devices.
- **SponsorBlock Auto-Skip:** Automatically queries SponsorBlock (`sponsor`, `selfpromo`, `interaction`, `intro`, `outro`) in the background without blocking playback and skips sponsored segments with a subtle toast.
- **10-Foot D-Pad UI:** Collapsible left side panel for **Sign In**, **Search**, **For You** *(default)*, **Home**, **Shorts**, **Music**, **Gaming**, **Subs**, **Liked**, **History**, and **Refresh** — zero touch-only patterns and crisp focus rings.
- **Dedicated Search with Live Suggestions:** Two-pane Search with YouTube autocomplete suggestions (plus recent/personalized picks) that auto-collapses into a full-width results grid once submitted, keeping a compact Search pill at top-left to edit or start a new search.
- **Endless For You & True Scrollable Shorts:** Endless pagination across **For You**, **Home**, **Music**, **Gaming**, and **Search**. **For You** inserts a vertical **Shorts** shelf after every two video rows, backed by real YouTube channel Shorts tabs, and opens a minimal centered vertical Shorts player (`Up`/`Down` to scroll, `OK` to play/pause, `Left`/`Right` to seek ±5s).
- **Personalized Ranking & Engagement Weighting:** Learns per-channel long-form vs. Shorts watch habits locally (boosting channels whose Shorts you watch more than their long-form videos) and ranks Search by relevance first, personalization second, and views/engagement third.
- **Optional Multi-Account Google Sign-In:** Official Google OAuth 2.0 **TV & Limited-Input Device** flow with a scannable **QR code** (no password typing on TV). Add, switch, or remove multiple accounts; all credentials and tokens are encrypted with **Android Keystore (AES-256/GCM)**.
- **Local Watch History & Resume:** Automatically saves progress locally and resumes videos where you left off.
- **Default YouTube Link Handler:** Opens `youtube.com`, `m.youtube.com`, `music.youtube.com`, `youtu.be`, and `vnd.youtube:` links directly in the player.

---

## Easy Install (Android TV)

### Prerequisites on Your TV
1. Go to **Settings → System → About** and tap **Android TV OS build** **7 times** to unlock Developer Options.
2. Go to **Settings → System → Developer options** and turn on **USB debugging** (or **Wireless debugging**).
3. Find your TV's IP address under **Settings → Network & Internet** (e.g. `192.168.1.42`).

### Option 1 — One-Command Build & Install over Wi-Fi
Requires **JDK 17** and the **Android SDK** (`compileSdk 36`, `minSdk 26`).

```bash
git clone https://github.com/G-Sury-A/opentube-tv.git
cd opentube-tv
chmod +x gradlew install.sh
./install.sh 192.168.1.42
```

Accept the **"Allow USB debugging?"** prompt on your TV when it appears. OpenTube TV will install and launch straight onto the **For You** tab.

### Option 2 — Manual Build & Sideload
```bash
./gradlew assembleDebug
```
Then install `app/build/outputs/apk/debug/app-debug.apk` using:
- **ADB:** `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- **No PC:** Copy the APK to a USB drive or send it with **Send Files to TV**, then open it on your TV to install.

### Set as Default YouTube App
Open any `youtube.com` or `youtu.be` link on your TV and select **OpenTube TV → Always**.

---

## Optional: Enable Google Sign-In (Multi-Account)

OpenTube TV works **out of the box without signing in**.  
To unlock **Subscriptions**, **Liked Videos**, and account-synced **For You** feeds, bring your own free Google Cloud OAuth credentials (no credentials are bundled in this repo):

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create/select a project.
2. Go to **APIs & Services → Library** and enable **YouTube Data API v3**.
3. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - Application type: **TVs and Limited Input devices**
4. Open **OpenTube TV → Sign In** and paste your **Client ID** and **Client Secret** directly on the TV (stored encrypted via Android Keystore) — or set them in `app/src/main/kotlin/com/opentube/tv/core/config/OAuthConfig.kt` before building.
5. Scan the **QR code** with your phone to sign in. Use **Account → + Add Another Account** anytime to add more accounts.

> **Privacy Note:** Only the read-only `youtube.readonly` scope is requested. All tokens stay encrypted locally on your TV inside Android Keystore.

---

## Remote / D-Pad Controls

| Key | Action (Overlay Hidden) | Action (Overlay Visible) |
| :--- | :--- | :--- |
| **OK / Center / Enter** | Play / Pause (briefly shows overlay) | Activate focused button |
| **Left / Right** | Seek `-10s` / `+10s` (stacks on repeat) | Move between controls |
| **Up / Down** | Show player controls & quality menu | Navigate controls / quality row |
| **Back / Escape** | Exit player & release ExoPlayer | Close quality menu / hide overlay |

---

## Auto-Update & Remote Hot-Patching

- **Instant YouTube API / Header Fixes (No Rebuild Needed):** On startup, OpenTube TV silently checks [`config/innertube_override.json`](config/innertube_override.json) on GitHub and caches the latest User-Agent / InnerTube client version / ad-blocklist patterns. If YouTube rotates a check, edit that single JSON file on GitHub and every TV picks it up automatically on next launch.
- **In-App APK Updates:** On startup, OpenTube TV checks the latest [GitHub Release](https://github.com/G-Sury-A/opentube-tv/releases/latest). When a newer release tag (e.g. `v1.2.0`) with an `.apk` asset is published, an **Install Update** banner appears on the Home screen and opens the Android TV installer directly.

---

## Customization

All tunable constants are isolated in four clean files:
- **InnerTube / User-Agent / Client Versions:** `app/src/main/kotlin/com/opentube/tv/core/config/InnerTubeConfig.kt`
- **Recommendations / Search Weights / Shorts Channels:** `app/src/main/kotlin/com/opentube/tv/core/config/RecommendationConfig.kt`
- **SponsorBlock Categories & Messages:** `app/src/main/kotlin/com/opentube/tv/core/config/SponsorBlockConfig.kt`
- **Google OAuth Device Flow Endpoints:** `app/src/main/kotlin/com/opentube/tv/core/config/OAuthConfig.kt`

---

## Tech Stack
- **Language:** Kotlin, Coroutines & Flow
- **UI:** Jetpack Compose for TV (`androidx.tv:tv-material`), Navigation Compose, Coil 3
- **Player:** AndroidX Media3 (`media3-exoplayer`, `media3-exoplayer-dash`, `media3-exoplayer-hls`, `media3-ui`)
- **Extraction & Networking:** NewPipeExtractor, OkHttp, Kotlinx Serialization, ZXing QR
- **Compatibility:** `minSdk 26`, `targetSdk 35`, `compileSdk 36`, Java 17 + NIO Core Library Desugaring

---

## Disclaimer
OpenTube TV is an independent open-source project and is not affiliated with or endorsed by Google LLC or YouTube. Users are responsible for complying with applicable terms of service and local laws.

## License
[MIT](LICENSE)
