# DoomScroll — Google Play Store Release Guide & Play Console Q&A

This guide walks you through signing, building via GitHub Actions (`.aab` bundle only), and completing **every Google Play Console declaration and questionnaire** specifically for **DoomScroll (`com.evertrail.doomscroll`)**.

---

## 1. One-Time Signing Keystore & GitHub Secrets Setup

Google Play uses **Play App Signing**: you sign uploads with your **Upload Key** (`.jks`), and Google re-signs installs with the Play App Signing Key.

### Step 1.1: Generate Your Upload Keystore (run locally once)

```bash
keytool -genkeypair -v \
  -keystore doomscroll-upload.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias doomscroll-upload
```

> **CRITICAL:** Back up `doomscroll-upload.jks` and its passwords in a password manager (e.g., 1Password / Bitwarden). **Never commit `.jks` or `.keystore` files to Git** (they are already in `.gitignore`).

### Step 1.2: Base64-Encode the Keystore for GitHub Actions

On macOS:
```bash
base64 -i doomscroll-upload.jks | pbcopy
```
On Linux:
```bash
base64 -w 0 doomscroll-upload.jks
```

### Step 1.3: Add GitHub Repository Secrets

Go to **GitHub Repo → Settings → Secrets and variables → Actions → New repository secret** and add these 4 secrets:

| Secret Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 string of `doomscroll-upload.jks` (single line, no spaces) |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password you entered in `keytool` |
| `ANDROID_KEY_ALIAS` | `doomscroll-upload` (or the alias you chose) |
| `ANDROID_KEY_PASSWORD` | Key password (usually same as keystore password) |

---

## 2. How to Trigger a Signed Release Build (`.aab` Only)

1. Open **GitHub → Actions → Android Release Bundle (AAB)**.
2. Click **Run workflow**.
3. Fill in:
   - **`version_name`**: Semantic version shown to users (e.g. `1.0.0`, `1.0.1`, `1.1.0`).
   - **`version_code`**: Strictly increasing positive integer required by Play Store (e.g. `1`, `2`, `3`...). You can never reuse or decrease a `version_code` once uploaded to any Play Console track.
   - **`create_github_release`**: Leave checked (`true`) to create a tagged GitHub Release (`v<version_name>+<version_code>`) containing **only the signed `.aab`**.
   - **`release_notes`**: Optional changelog text.
4. Once green, download `doomscroll-v<version_name>-<version_code>-release.aab` from the **GitHub Release** or **Workflow Artifacts**. (No APK is built or uploaded.)

---

## 3. Pre-Submission Checklist (Before Uploading to Play Console)

- [ ] **Privacy Policy URL live (HTTPS)** — Required by Play Console, especially because the app declares `AccessibilityService`, `PACKAGE_USAGE_STATS`, and `INTERNET`.
  - Must explicitly state: *"DoomScroll processes Accessibility events strictly on-device in real time to detect and block short-form video feeds (Reels/Shorts/TikTok/Spotlight). Screen text, browsing history, and app activity are NEVER logged externally, uploaded, sold, or shared with third parties."*
  - Must also disclose that `INTERNET` is used only to download public roast GIF/WebP media assets and optional user-configured rule updates.
- [ ] **In-App Prominent Disclosure for Accessibility** — Google Play **strictly requires** a clear disclosure screen shown **before** sending the user to Android's Accessibility Settings, explaining *what* data is accessed (current foreground app and short-form video UI state), *why* (to count reels and enforce user-configured limits/blocks), and that *no data leaves the device*.
- [ ] **Unlisted YouTube Demo Video (30–60s)** — Required for the Accessibility API & Special-Use Foreground Service declarations. Record your phone screen showing:
  1. Opening DoomScroll and seeing the prominent disclosure explaining Accessibility use.
  2. Tapping Enable → turning on DoomScroll in Android Accessibility Settings.
  3. Opening Instagram Reels or YouTube Shorts → floating counter increments live.
  4. Reaching the limit (or tapping Hard Lock) → DoomScroll blocking overlay stops the feed and returns the user safely.
- [ ] **Verify `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` & Third-Party Package Queries**:
  - `AndroidManifest.xml` declares `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. Play reviewers occasionally ask why it's needed — justify it as keeping scheduled locks and real-time foreground blocking alive on aggressive OEMs (Xiaomi/Samsung/OnePlus). If rejected on this permission, you can remove the manifest permission and guide users manually to App Info → Battery.
  - Note: DoomScroll uses a targeted `<queries>` block (NOT `QUERY_ALL_PACKAGES`), which avoids the strict Broad Package Visibility review.
- [ ] **Optional R8 / Shrinking**: Currently `isMinifyEnabled = false` in `app/build.gradle.kts` for safe first-release reflection behavior. If you later enable `isMinifyEnabled = true`, also upload `app/build/outputs/mapping/release/mapping.txt` to Play Console for readable crash stack traces.

---

## 4. Play Console Questionnaires — Exact Questions & Answers

Below are the exact declarations you will encounter under **Policy and programs → App content** and during **Release creation**.

---

### A. Accessibility API Declaration (MOST IMPORTANT)

Play Console detects `BIND_ACCESSIBILITY_SERVICE` in the `.aab` and opens the **Accessibility API declaration** form.

**Q1: Does your app use the AccessibilityService API?**
> **Answer:** Yes.

**Q2: Is your app an accessibility tool (specifically designed to support users with disabilities)?**
> **Answer:** **No** (unless you specifically position it for cognitive/attention-disability assistance — Google scrutinizes "Yes" heavily and rejects productivity/blocker apps that falsely claim `isAccessibilityTool="true"`).
>
> *Note:* In Play Console, select **"No, my app is not an accessibility tool, but it uses the AccessibilityService API for core app functionality"** (Digital Wellbeing / Focus / Screen-Time Enforcement).

**Q3: Explain the core functionality that requires the AccessibilityService API and why no alternative Android API works.**
> **Suggested Answer (copy & customize):**
> *"DoomScroll is a digital wellbeing and focus app whose core purpose is to help users track and limit short-form video consumption (Instagram Reels, YouTube Shorts, TikTok, Facebook Reels, Snapchat Spotlight, and mobile browser short-form video pages). Standard Android APIs such as UsageStatsManager only report which app is open at a coarse app level—they cannot distinguish between messaging a friend on Instagram or watching a long educational video on YouTube versus endlessly scrolling Reels/Shorts, nor can they detect when the user enters a short-form video tab or perform a back/home exit action when the user's self-imposed limit is reached. The AccessibilityService API is used strictly on-device in real time to: (1) detect when the user enters and swipes through a short-form video feed inside supported apps or browser URLs, (2) pause media and display the user's configured blocking overlay or scheduled lock when their limit is reached, and (3) navigate away from the blocked feed when the user taps 'Leave'. No screen content, keystrokes, personal messages, or browsing data are stored externally or transmitted off the device."*

**Q4: How do you inform users and obtain consent before requesting Accessibility permission?**
> **Suggested Answer:**
> *"During onboarding and before launching Android's Accessibility Settings, DoomScroll displays an explicit prominent disclosure explaining that Accessibility access is used solely on-device to detect short-form video feeds and enforce the user's own reel limits and lock schedules, with no account or cloud data collection. The service remains inactive until the user explicitly enables it in system settings."*

**Q5: Link to video demonstrating prominent disclosure and core Accessibility functionality.**
> **Answer:** Paste your **unlisted YouTube URL** (see Pre-Submission Checklist above).

---

### B. Foreground Service Permissions (`FOREGROUND_SERVICE_SPECIAL_USE`)

Play Console inspects `<service android:foregroundServiceType="specialUse">` in your manifest.

**Q1: Which foreground service types does your app use?**
> **Answer:** `specialUse` (declared for `ReelsCounterFloatingService` and `FallbackReelsCounterService`).

**Q2: Describe the exact use case for `specialUse` and why none of the standard FGS types apply.**
> **Suggested Answer:**
> *"DoomScroll runs two user-visible foreground services with persistent notifications: (1) `ReelsCounterFloatingService` displays a live on-screen floating reel counter pill and milestone reminder overlay strictly while the user is actively scrolling short-form video feeds, stopping automatically when they leave; (2) `FallbackReelsCounterService` provides an optional user-enabled backup reel counter using UsageStats when Accessibility is turned off. None of the standard Android 14+ foreground service categories (mediaPlayback, location, health, dataSync, etc.) apply to an interactive digital-wellbeing overlay and real-time app-usage monitor, so `specialUse` is required."*

**Q3: Video demonstration link.**
> **Answer:** You can reuse the same unlisted YouTube video showing the live floating mascot pill and persistent notification while scrolling Reels/Shorts.

---

### C. Data Safety Form

DoomScroll has **no login, no user accounts, no analytics SDK, no ad SDK, and no backend user-data upload**.

| Play Console Question | Answer | Notes |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | All reel counts, schedules, settings, and language votes are stored locally in on-device Room DB & SharedPreferences only. *(Note: Fetching static public roast WebP images over HTTPS does not constitute collecting user personal data unless you log/link IP addresses to user identities.)* |
| Is all of the user data collected by your app encrypted in transit? | **N/A** (if "No" above) / **Yes** (`usesCleartextTraffic="false"`, HTTPS only) | — |
| Do you provide a way for users to request that their data is deleted? | **N/A** (no server-side user data / no accounts) | Users can clear all local data anytime via Android App Info → Clear Storage or uninstalling. |

> **Tip:** If you ever add Firebase Analytics, Crashlytics, or Sentry in a future version, you **must** update Data Safety to **Yes** and declare Crash Logs / Diagnostics / App Interactions.

---

### D. App Access

**Q: Are all or some parts of your app restricted (login, paywall, region, membership)?**
> **Answer:** **All functionality in my app is available without any access restrictions.**
> *(DoomScroll is 100% login-free and paywall-free — no test credentials needed!)*

---

### E. Ads & Advertising ID (`AD_ID`)

- **Does your app contain ads?** → **No.**
- **Does your app use Advertising ID (`com.google.android.gms.permission.AD_ID`)?** → **No.**

---

### F. Target Audience & Content

- **Target age group:** Select **13–15, 16–17, and 18 and over** (or **18 and over**).
  - **Do NOT select under 13** unless you specifically want to comply with Google's strict Families Policy.
- **Could your store listing unintentionally appeal to children?** → **No.** (Our Obsidian Brain-Ghost mascot is an edgy, dark-mode productivity visual aimed at teens/adults, not a children's cartoon.)

---

### G. Content Rating (IARC Questionnaire)

- **Category:** **Utility, Productivity, Communication, or Other**.
- **Violence / Sexual Content / Controlled Substances / Gambling:** **No** to all.
- **Crude Humor / Mild Profanity:** Select **Yes (Mild)** if your roast meme pack contains mild teasing/sarcastic internet memes, or **No** if all captions are clean/PG. *(Selecting mild humor typically grants **Teen / PEGI 12 / Everyone 10+**, preventing surprise rejections from reviewers seeing sarcastic meme roasts.)*
- **User Interaction / Shares Info / Shares Location / Digital Purchases:** **No** to all.

---

### H. Other Policy Declarations

| Section | Answer |
|---|---|
| **News Apps** | No |
| **COVID-19 Contact Tracing / Status** | No |
| **Government Apps** | No |
| **Financial Features** | My app doesn't provide any financial features |
| **Health Apps** | My app does not have any health features *(Important: market DoomScroll as **Productivity / Digital Wellbeing / Focus**, NOT as a clinical ADHD or addiction medical treatment!)* |
| **App Category** | **Productivity** (or **Tools**) |

---

### I. Other Manifest Permissions — Quick Reviewer Reference

If Play review asks about any remaining permission in `AndroidManifest.xml`:

| Permission | Justification |
|---|---|
| `SYSTEM_ALERT_WINDOW` | Renders the live on-screen floating reel counter pill and blocking overlay when limits are exceeded. |
| `PACKAGE_USAGE_STATS` | Optional on-device fallback counter when Accessibility Service is disabled. |
| `POST_NOTIFICATIONS` | Persistent notification for active shield/counter and binge/lock alerts (Android 13+). |
| `NFC` | Optional physical NFC tag tap-to-unlock gate (opt-in only; `required="false"`). |
| `RECEIVE_BOOT_COMPLETED` | Re-arms user-configured scheduled locks (e.g., Sleep Lock) after device reboot. |

*(Note: `ACTIVITY_RECOGNITION` has been removed so DoomScroll does **not** trigger Google Play's Health Apps policy. Select **"My app does not have any health features"** in Play Console.)*

> Ready-to-host Privacy Policy template: see `docs/PRIVACY_POLICY.md`.

---

## 5. Play Store Release Tracks & 14-Day Closed Testing Rule

1. **Internal Testing (Immediate — no Google review wait):**
   - Upload your first signed `.aab` from GitHub Actions here first.
   - Install on your own Android device via the Play Store Internal Testing link to verify Play App Signing + production install behavior.
2. **Closed Testing (Required for Personal Developer Accounts created after Nov 2023):**
   - You must have **at least 12 opted-in testers** continuously opted in for **14 days** before "Apply for Production" unlocks.
   - Collect feedback and push at least 1 update (incrementing `version_code`) during the 14-day window to strengthen your production approval answers.
3. **Production Rollout:**
   - Start with a **Staged Rollout (10% → 25% → 50% → 100%)** and monitor **Android Vitals** (crash rate & ANR rate) for 48 hours before expanding to 100%.

---

## 6. Store Listing Copy Starter (Ready to Paste)

- **App Name (max 30 chars):** `DoomScroll — Stop Reels`
- **Short Description (max 80 chars):** `Track & block Instagram Reels, YouTube Shorts & TikTok. 100% private, on-device.`
- **Required Graphics:**
  - App Icon: `512 × 512 px` PNG (32-bit, no transparency outside adaptive mask)
  - Feature Graphic: `1024 × 500 px` PNG/JPEG
  - Phone Screenshots: Minimum 2 (recommended 4–6) in `9:16` portrait (`1080 × 1920 px` or higher)

---

## 7. Common Rejection Pitfalls & Quick Fixes

1. **"Prominent Disclosure missing or unclear for AccessibilityService"**
   - *Fix:* Ensure the onboarding Accessibility screen clearly states **"DoomScroll uses the AccessibilityService API to detect short-form video feeds and block them when your limit is reached. All processing stays 100% on your device."** with explicit **Accept / Decline** buttons before opening Android Settings, and show that exact screen at the start of your YouTube review video.
2. **"Version code already used"**
   - *Fix:* Re-run the GitHub Release workflow with a strictly higher `version_code` (e.g., `2` instead of `1`).
3. **"`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` not permitted"**
   - *Fix:* If Play Console flags this permission, remove `<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />` from `AndroidManifest.xml` and direct users to Settings → Apps → DoomScroll → Battery instead.
4. **"YouTube review video unreachable"**
   - *Fix:* Set YouTube visibility to **Unlisted** (NOT Private — Google reviewers cannot sign in to view Private videos).
