<div align="center">

# StudyBuddy

**100% Offline, Peer-to-Peer Notification Bridge & Distraction Blocker for Android + PC**

*Keep your phone silent on Do Not Disturb while studying. Forward only whitelisted family calls & messages straight to your PC over local Wi-Fi—and block Reels, Shorts, distracting apps, and websites across both devices.*

<br />

![Offline Only](https://img.shields.io/badge/Cloud-Zero%20%7C%20100%25%20Offline-30d158?style=for-the-badge)
![Encryption](https://img.shields.io/badge/Crypto-X25519%20%2B%20AES--256--GCM-0a84ff?style=for-the-badge)
![Android](https://img.shields.io/badge/Android-Kotlin%20%7C%20Compose%20(API%2026%2B)-5e5ce6?style=for-the-badge)
![Desktop](https://img.shields.io/badge/PC-Electron%20%2B%20TypeScript-ff9f0a?style=for-the-badge)
![License](https://img.shields.io/badge/License-MIT-white?style=for-the-badge)

<br />

[Features](#-features) • [Screenshots](#-screenshots) • [Security](#-privacy--cryptography) • [Quick Start](#-quick-start) • [Usage Guide](#-how-to-use) • [Troubleshooting](#-troubleshooting)

</div>

---

## Why StudyBuddy?

Most focus apps require cloud accounts, upload your notifications to third-party servers, or force you to miss urgent family calls while your phone is on silent. **StudyBuddy** solves both problems without touching the internet:

- **No cloud, no accounts, no login, no Firebase, no analytics.**
- **Your PC is the server**: runs a local WebSocket server (`ws://<lan-ip>:8787`) and advertises `_focusbridge._tcp` via mDNS/Bonjour.
- **Encrypted end-to-end on your LAN**: X25519 key exchange, HKDF-SHA256, and AES-256-GCM with per-frame replay protection.

---

## Screenshots

<table>
  <tr>
    <td align="center" width="50%">
      <strong>Focus & Forwarded Alerts (PC)</strong><br /><br />
      <img src="docs/screenshots/pc-dashboard.png" alt="PC Focus & Alerts" width="100%" />
    </td>
    <td align="center" width="50%">
      <strong>One-Time QR & 6-Digit PIN Pairing</strong><br /><br />
      <img src="docs/screenshots/pc-pair.png" alt="PC QR & PIN Pairing" width="100%" />
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <strong>Remote Phone Controls & Timed Access</strong><br /><br />
      <img src="docs/screenshots/pc-phone-controls.png" alt="PC Phone Controls" width="100%" />
    </td>
    <td align="center" width="50%">
      <strong>PC Website & App Blocker + Schedules</strong><br /><br />
      <img src="docs/screenshots/pc-blocker.png" alt="PC Distraction Guard" width="100%" />
    </td>
  </tr>
</table>

> Want to capture your own Android device screenshots into `docs/screenshots/`? Connect an unlocked Android phone via USB Debugging and run:
> `adb exec-out screencap -p > docs/screenshots/android-status.png`

---

## Architecture

```mermaid
flowchart LR
    subgraph Phone["Android App (Client)"]
        NLS["NotificationListenerService<br/>(DND-safe capture)"]
        CM["CallMonitor<br/>(Incoming, Missed & 3m Repeat Bypass)"]
        ACC["AccessibilityService + UsageStats<br/>(App Overlay & Reels/Shorts Guard)"]
    end

    subgraph PC["PC Desktop App (Local Server :8787)"]
        WSS["Local WebSocket Server + mDNS<br/>(_focusbridge._tcp)"]
        GUARD["Hosts File Blocker &<br/>Process Guard"]
        UI["Desktop Toast, Urgent Chimes &<br/>Remote Phone Controls"]
    end

    Phone <== "X25519 + HKDF-SHA256<br/>AES-256-GCM + Replay Guard" ==> PC
```

---

## Features

| Category | Android App | PC Desktop App |
|---|---|---|
| **Notification Bridge** | Captures notifications on DND; matches family contacts & WhatsApp groups; ignores WhatsApp background noise | Native OS toast alerts, local alert feed, distinct urgent Web Audio chime |
| **Calls & Emergencies** | Incoming & missed call alerts (`READ_PHONE_STATE` + `READ_CALL_LOG`); **VIP** flag; **2x in 3 min repeat-caller bypass** | High-priority urgent banner & sound for VIPs and repeat callers |
| **Short-Video Guard** | Blocks & exits **Instagram Reels**, **YouTube Shorts**, and **Snapchat Spotlight** (keeps DMs & regular videos) | Toggle Reels/Shorts/Spotlight & 24/7 mode remotely from PC |
| **Distraction Blocking** | Auto-DND (restores prior filter), auto-dismiss blocklisted alerts, full-screen focus overlay, Exam/Normal/Weekend profiles | Local `hosts` file website blocklist, distracting desktop app monitor/auto-close, recurring schedules |
| **Timed App Access** | Enforces temporary unlock timers and auto-locks immediately when time runs out | Grant X minutes of temporary access to any phone app (`Allow 10m` → auto-lock) |
| **Pairing & Reliability** | Offline CameraX + ZXing QR scanner, manual IP + 6-digit PIN, mDNS + exponential backoff, boot auto-start | One-time QR + 6-digit PIN (5-attempt limit), LAN adapter picker, system tray support |

---

## Privacy & Cryptography

| Layer | Implementation |
|---|---|
| **Key Exchange** | X25519 (raw 32-byte keys) + HKDF-SHA256 (`StudyBuddy-HKDF-Salt-v1`) |
| **Packet Encryption** | AES-256-GCM with unique 96-bit CSPRNG nonce and AAD (`v\|senderId\|sessionId\|counter\|ts`) |
| **Replay Protection** | Strictly monotonic per-session counter + ±120s timestamp window + challenge-response reconnect |
| **Key Storage** | Android Keystore (`AES/GCM/NoPadding`) on phone; Electron `safeStorage` (Windows DPAPI / macOS Keychain / Linux Secret Service) on PC |
| **Auth Policy** | Unpaired or unauthenticated WebSocket clients are rejected immediately (`4001`) |

Full wire specification: [`docs/PROTOCOL.md`](docs/PROTOCOL.md) • Shared public RFC 7748 test vectors: [`shared/protocol-vectors.json`](shared/protocol-vectors.json)

---

## Quick Start

### 1. Run the PC Desktop App (Windows / Linux / macOS)

```bash
cd pc
npm install
npm test
npm run build
npm start
```

> On Windows, you can also double-click [`pc/Launch-StudyBuddy.bat`](pc/Launch-StudyBuddy.bat) after building.

### 2. Build the Android App (Kotlin, minSdk 26)

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

<details>
<summary><strong>Signed Release APK Instructions (for local builds)</strong></summary>

1. Copy [`android/keystore.properties.example`](android/keystore.properties.example) to `android/keystore.properties` (never commit `keystore.properties` or `.jks` files).
2. Generate your local signing keystore:
   ```bash
   keytool -genkeypair -v -keystore android/app/my-release.jks -alias studybuddy -keyalg RSA -keysize 2048 -validity 10000
   ```
3. Fill in `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` in `android/keystore.properties`, then build:
   ```bash
   cd android
   ./gradlew assembleRelease
   ```
4. Install onto a USB-connected Android phone:
   ```bash
   adb install -r android/app/build/outputs/apk/release/app-release.apk
   ```

</details>

---

## How to Use

1. **Grant Android Permissions** *(Status tab)*:
   - Enable **Notification Access**, **Do Not Disturb Access**, **Usage Access**, **App Blocker Accessibility**, **Unrestricted Battery**, and **Contacts / Phone / Call Log**.
   - *Android 13+ tip*: If Notification Access or Accessibility says **"Restricted setting"**, open **Settings → Apps → StudyBuddy → ⋮ (top right) → Allow restricted settings**.
2. **Join the Same Local Network**:
   - Connect PC and phone to the same private Wi-Fi—or connect your PC to your phone's **Mobile Hotspot** (mobile data can stay OFF).
3. **Pair**:
   - On PC: **Pair Phone → Generate QR & 6-Digit Code**.
   - On Android: **Pair → Open Camera QR Scanner** (or enter PC IP + 6-digit PIN).
4. **Whitelist & Focus**:
   - Pick family contacts in **Filters → People** (tap ★ for VIP urgent alerts) and add WhatsApp group names.
   - Tap **Test Alert** on Android (or **Ping Phone** on PC) to confirm encrypted delivery.
   - Start Focus Mode from **Study** (Android) or **Focus & Alerts** (PC), and manage Reels/Shorts or timed app unlocks in **Phone Controls**.

---

## Troubleshooting

<details>
<summary><strong>Windows Firewall blocking connection on port 8787</strong></summary>

Set your Windows Wi-Fi profile to **Private**, or run in an **Administrator PowerShell**:
```powershell
New-NetFirewallRule -DisplayName "StudyBuddy WebSocket (TCP 8787)" -Direction Inbound -Protocol TCP -LocalPort 8787 -Action Allow -Profile Any
New-NetFirewallRule -DisplayName "StudyBuddy mDNS (UDP 5353)" -Direction Inbound -Protocol UDP -LocalPort 5353 -Action Allow -Profile Any
```

</details>

<details>
<summary><strong>Campus / Hotel / Guest Wi-Fi won't connect (Router Client Isolation)</strong></summary>

Many public and guest Wi-Fi networks enable AP/Client Isolation so devices cannot talk directly on the LAN. Switch to your private home Wi-Fi or turn on your Android **Mobile Hotspot** and connect your PC to it (select the hotspot IP in **Pair Phone**).

</details>

More details in [`docs/TROUBLESHOOTING.md`](docs/TROUBLESHOOTING.md).

---

## Project Structure

```text
StudyBuddy/
├── .github/workflows/ci.yml    # GitHub Actions CI for PC & Android
├── pc/                         # Electron + TypeScript + React desktop app
├── android/                    # Kotlin + Jetpack Compose Android app
├── shared/                     # Public RFC 7748 + AES-GCM cross-platform vectors
├── docs/
│   ├── PROTOCOL.md             # Wire protocol & crypto spec
│   ├── TROUBLESHOOTING.md      # Firewall, isolation & hotspot guide
│   └── screenshots/            # Real app screenshots
└── LICENSE                     # MIT
```

---

## Contributing & License

Contributions are welcome! Please keep everything **100% offline/P2P** (zero cloud, telemetry, or third-party APIs), never commit `.jks` / `keystore.properties` / `local.properties`, and verify `npm test` (PC) and `./gradlew testDebugUnitTest` (Android) pass before opening a PR.

Licensed under the [MIT License](LICENSE).
