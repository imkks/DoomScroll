# Privacy Policy for DoomScroll

**Effective Date:** December 6, 2026  
**Last Updated:** December 6, 2026  
**Application Name:** DoomScroll  
**Package Name:** `com.evertrail.doomscroll`  
**Developer:** Evertrail *(replace with your legal name or organization name)*  
**Contact Email:** support@evertrail.app *(replace with your Play Console developer support email)*

---

## 1. Overview & Core Privacy Commitment

DoomScroll is a **100% on-device digital wellbeing and productivity app** designed to help you count, limit, and block short-form video feeds (such as Instagram Reels, YouTube Shorts, TikTok, Facebook Reels, Snapchat Spotlight, and mobile browser short-form video pages).

Our core privacy principles:
- **No user accounts or login required.**
- **No personal data collection, tracking, or profiling.**
- **No third-party analytics, crash-reporting trackers, or advertising SDKs.**
- **No selling, renting, or sharing of your data with third parties.**
- **All reel counting, detection, blocking, schedules, and preferences stay strictly on your device.**

---

## 2. Information We Do NOT Collect

DoomScroll does **not** collect, transmit, or store on any external server:
- Your name, email address, phone number, or account credentials.
- Device identifiers or Advertising IDs (`AD_ID`).
- Precise or approximate geographic location.
- Your contacts, photos, files, messages, call logs, or keystrokes.
- Your browsing history, watched video titles, social media profiles, or screen recordings.
- Health, fitness, or biometric data.

---

## 3. AccessibilityService API Disclosure (Important)

DoomScroll uses the Android **AccessibilityService API** (`BIND_ACCESSIBILITY_SERVICE`) strictly to provide its core user-requested functionality.

### Why DoomScroll uses the AccessibilityService API
Standard Android APIs cannot tell whether you are messaging a friend on Instagram or watching a long educational video on YouTube versus endlessly scrolling Reels or Shorts. DoomScroll uses the AccessibilityService API **solely and in real time on your device** to:
1. **Detect short-form video feeds**: Identify when you enter and scroll through short-form video surfaces inside supported social media apps and mobile web browsers (e.g., `/reels/`, `/shorts/` URLs).
2. **Count reels & detect caption language locally**: Increment your local on-device reel counter and optionally match on-screen caption scripts/keywords in memory to pick humor/roast memes in your preferred language.
3. **Enforce your self-imposed limits & scheduled locks**: Pause short-form media playback, display your chosen cooldown or scheduled lock overlay, and navigate back/home out of the blocked feed when you tap **"Leave"**.

### What DoomScroll NEVER does with Accessibility data
- Screen text, UI hierarchy trees, URLs, and app-switch events are processed **ephemerally in device memory (RAM) only** and discarded immediately.
- DoomScroll **never** logs, records, screenshots, uploads, shares, or sells Accessibility data to any server or third party.
- DoomScroll **never** modifies system settings without your permission, prevents uninstallation, bypasses Android privacy controls, or acts on your behalf outside enforcing the limits you configure.
- You can revoke Accessibility permission at any time in **Android Settings → Accessibility → DoomScroll**, which immediately stops all Accessibility monitoring.

---

## 4. Data Stored Locally on Your Device

To provide counters, streaks, schedules, and limits, DoomScroll stores the following non-personal app state **exclusively inside your device's private Android app storage** (Room SQLite database and SharedPreferences, with Android cloud backup disabled via `android:allowBackup="false"`):

- **Daily & hourly reel counts** and approximate watch duration per supported app (used to render your Today stats, 7-day charts, Brain Rot Score, and home-screen widget).
- **Your blocking settings & schedules** (e.g., daily reel goal, session auto-limit, cooldown duration, hard-lock timers, and custom sleep/focus lock windows).
- **Your UI preferences** (floating mascot counter toggle, preferred roast language, NFC unlock preference, and locally cached roast GIF/WebP media files for offline playback).
- **Optional self-challenge entries** (e.g., your local "Sealed Guess" daily prediction).

None of this locally stored data ever leaves your phone.

### How to Delete Your Data
Because all data is stored locally on your device, you have complete control and can delete 100% of it instantly at any time by:
- Opening **Android Settings → Apps → DoomScroll → Storage & cache → Clear storage**, or
- **Uninstalling** DoomScroll from your device.

---

## 5. Android Permissions Explained

DoomScroll requests only the permissions required for its features. Optional permissions are never forced:

| Permission | Purpose | Leaves Device? |
|---|---|---|
| **Accessibility Service** (`BIND_ACCESSIBILITY_SERVICE`) | Core real-time detection and blocking of short-form video feeds (Reels/Shorts/TikTok/Spotlight/browser shorts). | **No** |
| **Display Over Other Apps** (`SYSTEM_ALERT_WINDOW`) | Displays the live floating mascot reel counter pill, milestone roast pop-ups, and blocking overlay screens. | **No** |
| **Usage Access** (`PACKAGE_USAGE_STATS`) | Optional on-device backup counter if Accessibility Service is disabled. | **No** |
| **Foreground Service (`specialUse`)** (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`) | Keeps the user-visible floating reel counter active strictly while scrolling supported feeds (with a persistent notification). | **No** |
| **Notifications** (`POST_NOTIFICATIONS`) | Shows the persistent active-shield notification and optional binge/lock reminders. | **No** |
| **Battery Unrestricted (User App Info)** | Optional system setting (opened via Android App Info, with no special background-exemption manifest permission) to prevent aggressive OEM battery killers from terminating your active shield or scheduled locks. | **No** |
| **Run at Startup** (`RECEIVE_BOOT_COMPLETED`) | Automatically re-arms your configured scheduled locks (e.g., Sleep Lock) after a device reboot. | **No** |
| **NFC** (`NFC`) | Optional physical NFC tag tap-to-unlock gate (disabled by default; opt-in only). | **No** |
| **Vibration** (`VIBRATE`) | Subtle haptic feedback on interactive controls. | **No** |
| **Device Motion / Proximity Sensors** (Accelerometer, Proximity, Linear Acceleration — no runtime permission) | Used strictly in real time on-device for optional physical unlock-gate challenges (e.g., placing your phone face-down or covering the proximity sensor). Sensor readings are never stored or transmitted. | **No** |
| **Internet & Network State** (`INTERNET`, `ACCESS_NETWORK_STATE`) | Used exclusively over encrypted HTTPS (`usesCleartextTraffic="false"`) to download public roast GIF/WebP media assets and optional user-configured remote configuration files (see Section 6). | See Section 6 |
| **Targeted App Visibility** (`<queries>`) | Checks only a small explicit list of supported short-form video apps and mobile browsers so DoomScroll can label and protect them. DoomScroll does **not** use `QUERY_ALL_PACKAGES` and does not inventory your installed apps. | **No** |

---

## 6. Network Requests & Third-Party Content

DoomScroll does **not** run a backend user-tracking server. Network access (`INTERNET`, strictly HTTPS) is used only for:
1. **Downloading public roast meme images/animations (`.webp`/`.gif`)**: When a milestone roast or lock screen displays an animated meme, DoomScroll fetches the static media file over HTTPS from the configured media CDN (`pub-09ed44bec41e47b28b300bac00418c8c.r2.dev`) and caches it locally on your device. If you are offline, DoomScroll falls back seamlessly to bundled offline animations.
2. **Optional Remote Config / Catalog Sync**: Only if you manually enter a custom HTTPS URL in **Settings → Advanced Sync**, DoomScroll fetches that JSON file over HTTPS.

As with any standard HTTPS request on the internet, the content host/CDN receiving a static image request automatically sees your device's network IP address and standard HTTP headers (such as a generic User-Agent) in order to deliver the file. DoomScroll never attaches any user ID, device ID, reel count, app list, or personal data to these requests.

---

## 7. Sharing Reality Check Cards

If you explicitly tap **"Share Card"** on the Stats screen, DoomScroll generates a PNG summary image locally and passes it to the Android system share sheet (`FileProvider`) so **you** can choose whether and where to share it. DoomScroll never shares anything automatically.

---

## 8. Advertising & Third-Party SDKs

- DoomScroll contains **no advertisements**.
- DoomScroll does **not** integrate third-party analytics, attribution, or ad-network SDKs (such as Google AdMob, Meta SDK, AppsFlyer, or Mixpanel).

---

## 9. Children's Privacy

DoomScroll is intended for general audiences aged **13 and older** and is not directed at children under 13. Because DoomScroll collects no personal information from anyone, we do not knowingly collect personal information from children under 13 (or the applicable age of digital consent in your jurisdiction).

---

## 10. International Users & Privacy Rights (GDPR / CCPA / DPDP)

Under privacy regulations such as the EU/UK GDPR, California CCPA/CPRA, and India's Digital Personal Data Protection (DPDP) Act, you have the right to access, export, correct, or delete personal data held about you. Because DoomScroll processes and stores all app data **exclusively on your own device** and maintains **no server-side personal data**, you exercise full control directly on your device at any time (including full deletion via **Clear Storage** or **Uninstall**).

---

## 11. Security

- All local data is protected within Android's private application sandbox and excluded from automatic cloud backup (`android:allowBackup="false"`).
- Cleartext (unencrypted HTTP) network traffic is strictly disabled (`android:usesCleartextTraffic="false"`).

---

## 12. Changes to This Privacy Policy

We may update this Privacy Policy from time to time (for example, if we add new features or change permissions). Any updates will be posted at this URL with a revised **"Last Updated"** date. Continued use of the app after changes take effect constitutes acceptance of the updated policy.

---

## 13. Contact Us

If you have any questions, privacy inquiries, or feedback regarding DoomScroll, please contact us at:

- **Email:** support@evertrail.app *(replace with your real support email)*
- **Developer:** Evertrail *(replace with your Play Console developer name)*
