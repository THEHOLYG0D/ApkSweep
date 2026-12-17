<div align="center">
  <img src="docs/icon.jpg" alt="ApkSweep Icon" width="110" style="border-radius: 24px;" />
  <h1>ApkSweep</h1>
  <p><strong>Zero-background Android APK auto-deleter powered by LSPosed &amp; Root.</strong></p>
  <p>
    Automatically deletes installer <code>.apk</code> files from your Downloads and custom folders the moment an app finishes installing or updating — using <strong>0% background battery</strong>.
  </p>

  <p>
    <img src="https://img.shields.io/badge/Platform-Android%2010%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
    <img src="https://img.shields.io/badge/Framework-LSPosed%20%2F%20Xposed-blue?style=flat-square" alt="LSPosed" />
    <img src="https://img.shields.io/badge/UI-Material%203%20%2B%20Compose-7F52FF?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Package-com.cdik.apksweep-teal?style=flat-square" alt="Package" />
  </p>
</div>

---

## The Problem

Tired of manually deleting leftover `.apk` files after every app install or frequent update? **ApkSweep** solves that automatically.

If you sideload apps on Android—whether from GitHub, APKMirror, Telegram, or your browser—your `Download` folder quietly fills up with hundreds of megabytes of redundant installer files.

Existing cleanup tools either:
- Run a **persistent foreground service** with a permanent notification just to listen for `PACKAGE_ADDED`, or
- Blindly delete `.apk` files by name without verifying whether the file actually matches the installed app.

**ApkSweep solves both:** an ultra-lightweight LSPosed hook in `system_server` wakes the app **only** at the exact millisecond an install or update finishes, verifies the `.apk` against the installed `base.apk` using **SHA-256** (and `packageName` + `versionCode`), deletes it, and immediately exits.

---

## Features

- **Zero Background Resources:** No foreground service, no polling, no persistent notification. Wakes up only when Android's `PackageManager` finishes an install or update.
- **SHA-256 + Version Verification:** Never deletes the wrong file. Matches the exact SHA-256 hash of the installed `base.apk` (with a `packageName` + `versionCode` fallback).
- **2-Line Cleanup Toast:** Optional non-intrusive toast showing `<filename>.apk` and `Deleted from <folder>`.
- **Scan Watched Folders (Safe Checklist):** Manually scan your folders anytime—lists all matching APKs with selectable checkboxes before deleting anything.
- **Custom & Quick-Add Folders:** Watches `/storage/emulated/0/Download` by default, with a system folder picker, manual path entry, and one-tap chips for `Telegram`, `APKs`, and `WhatsApp Docs`.
- **Keep Newer APKs & Subfolder Scanning:** Skip APKs newer than the currently installed version, and optionally scan up to 2 levels deep.
- **Hide Launcher Icon:** Toggleable launcher icon visibility while keeping **ApkSweep** accessible from **LSPosed Manager**.
- **Material Design 3 (Light & Dark):** Dynamic Color (Material You) on Android 12+ with edge-to-edge layout and a top-right **Reset Stats** button.

---

## Screenshots

<div align="center">
  <table>
    <tr>
      <td align="center"><strong>Main Dashboard</strong></td>
      <td align="center"><strong>Scan Checklist</strong></td>
    </tr>
    <tr>
      <td><img src="docs/screenshots/main_screen.png" width="260" alt="Main Dashboard" /></td>
      <td><img src="docs/screenshots/scan_checklist.png" width="260" alt="Scan Checklist" /></td>
    </tr>
    <tr>
      <td align="center"><strong>LSPosed Scope</strong></td>
      <td align="center"><strong>Cleanup History</strong></td>
    </tr>
    <tr>
      <td><img src="docs/screenshots/lsposed_scope.png" width="260" alt="LSPosed Scope" /></td>
      <td><img src="docs/screenshots/cleanup_history.png" width="260" alt="Cleanup History" /></td>
    </tr>
  </table>
</div>

---

## How It Works

```
PackageManager (system_server)
   │  ACTION_PACKAGE_ADDED / ACTION_PACKAGE_REPLACED
   ▼
HookEntry.kt (LSPosed)
   │  Explicit broadcast -> com.cdik.apksweep
   ▼
InstallReceiver.kt ──► ApkCleaner.kt
   │  1. Hash installed base.apk (SHA-256)
   │  2. Scan watched folders for matching .apk
   │  3. Delete via Storage / Root (su -c rm -f)
   │  4. Show 2-line Toast & log to History
   ▼
Exits (0% background RAM/battery)
```

---

## Installation & Setup

1. **Install** the `ApkSweep` APK on your rooted Android device (Android 10+).
2. Open **LSPosed Manager** → **Modules** → enable **ApkSweep**.
3. Ensure **System Framework** (`android`) is checked in the module scope, then **reboot**.
4. Open **ApkSweep**, grant **All Files Access** (or Root), and add any extra folders you want watched.

---

## Q&A / FAQ

<details>
<summary><strong>Does ApkSweep run in the background?</strong></summary>
No. It has no background service or WorkManager jobs. It is only woken up for a few milliseconds by the LSPosed hook in <code>system_server</code> when an app install or update completes.
</details>

<details>
<summary><strong>How does it make sure it doesn't delete the wrong APK?</strong></summary>
It computes the SHA-256 hash of the newly installed app's <code>base.apk</code> and compares it against `.apk` files in your watched folders (with a `packageName` + `versionCode` check). With <strong>Keep Newer APKs</strong> enabled, it will also skip any APK that is newer than the installed version.
</details>

<details>
<summary><strong>What if I hide the launcher icon? How do I open ApkSweep?</strong></summary>
You can still open ApkSweep anytime from <strong>LSPosed Manager → Modules → ApkSweep → Settings / Open</strong>.
</details>

<details>
<summary><strong>Does it support Light and Dark mode?</strong></summary>
Yes. ApkSweep follows your system theme automatically and supports Material You Dynamic Color on Android 12+.
</details>

---

## Building from Source

```bash
git clone https://github.com/THEHOLYG0D/ApkSweep.git
cd ApkSweep
gradle assembleDebug
```

Built with Kotlin, Jetpack Compose, Material 3, and the Xposed API (`de.robv.android.xposed:api:82`).
