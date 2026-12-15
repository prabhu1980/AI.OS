<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android.<br>Made in India 🇮🇳 with ❤️ by Purpledrops</p>

**The goal is to use an iOS app on the Android phone that already holds your files, phone number and internet connection.** Save a document on Android, work on it in an iOS app, then pick up the result on Android without emailing it to yourself.

**0.3.0-alpha is for testing.** The APK includes a native ARM64 iOS app called **AIOS Link**. The Android side and simulated guest transfers passed tests. We have **not verified an iOS boot on a physical ARM64 phone**. Apple’s Phone, Messages, iCloud sign-in and App Store do not work in this environment.

[Download ARM64 APK](https://github.com/prabhu1980/AIOS/releases/download/v0.3.0-alpha/AIOS-v0.3.0-alpha-arm64.apk) · [Release and checksums](https://github.com/prabhu1980/AIOS/releases/tag/v0.3.0-alpha) · [What works and what’s missing](COMPATIBILITY.md) · [Test evidence](STATUS.md) · [Build](BUILD.md) · [Credits](CREDITS.md)

<p align="center">
  <img src="docs/screens/home.png" width="30%" alt="AIOS home and device requirements">
  <img src="docs/screens/files.png" width="30%" alt="Folder permissions and file sharing on Android">
  <img src="docs/screens/sync.png" width="30%" alt="Clipboard and message preview settings">
</p>

The screenshots and [launcher animation](https://github.com/prabhu1980/AIOS/releases/download/v0.3.0-alpha/AIOS-animation.mp4) show the Android host on a test emulator. Its CPU fails the guest boot check by design.

## What to try in AIOS Link

**Files** — On Android open **AIOS → Files → Choose a folder to browse in iOS**. Grant read access to a folder containing test files. In the guest, initialize **On My iPhone** in Files, then open **AIOS Link → Files → Browse Android files**. Pick a document and approve its copy. Look for it in **Files → On My iPhone → AIOS**. For automatic transfers in both directions, set up a separate sync folder. The Android originals in your read-only folder stay unchanged.

**Call & text** — Select a contact inside Link or enter a number. Tap **Call with SIM**, review the number on Android and confirm. Alternatively open the dialer. **Messages** prepares a draft in the Android messaging app. For incoming previews, opt in under **AIOS → AIOS Link → Message previews** and grant notification access. Previews expire after 30 seconds. There is no SMS history import.

**Devices** — Link can request Android Wi-Fi, mobile data, Bluetooth pairing and audio controls. A separate **Test iOS internet** action checks HTTPS from the guest. The Android connection indicator alone cannot confirm guest connectivity. Enable Live Clipboard here and on Android to sync recent plain text when you return to Link.

An iOS Shortcut can use `aioslink://call?number=%2B12025550178` or `aioslink://sms?number=%2B12025550178&body=Hello`. Shortcuts open Android’s dialer or composer. They cannot place a direct call or send a message.

## Install or update

1. Use a spare high-end ARM64 Android phone with LSE atomics. Aim for at least 8 GB RAM and 50 GB free for setup. Check [upstream requirements](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md). Avoid running multiple copies of the engine.
2. Check the APK digest against the release checksums. This is a development-signed build. **Updating from 0.1 or 0.2?** Back up important data, shut down the guest, install the new APK over the existing app and choose **Update**. Keep the existing app and storage. Stop if Android reports a signing conflict. A populated guest upgrade is unverified.
3. For a new installation, open **Start here**. The target is the runtime’s iPhone 14 profile (`iPhone14,7`, iOS 27.2.1, build `24B156`). No Apple software is included. Review [Apple’s software licence agreements](https://www.apple.com/legal/sla/) and use only software you have permission to run. AIOS grants no additional rights.
4. A configured installation can resume directly. After the guest reports Home ready, AIOS queues Link automatically. This updates the companion and leaves the iOS version alone. If Link is missing, use **Apps → Install or update AIOS Link**. There is no separate Android assistant to download. Other installed apps are left in place.

## How it works

AIOS is an independent modification of [iDroid v0.8 by tiann and contributors](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). Their **ikernel** implements the kernel interfaces expected by ARM64 iOS user-space programs. Android owns the kernel, permissions, SIM and radios. AIOS adds its own UIKit client, a local exchange with Android, device controls and a launcher. No second phone or remote streaming service is used.

AIOS also offers Android app pins, a floating session where supported, and a small offline classifier that suggests actions for text you select or share. Try “Text +12025550142 Running late”. The Adaptive profile adjusts for memory and heat. No measured speed advantage is claimed. See [the feature plan](PLAN.md) and [integration details](INTEGRATION.md).

## How AIOS differs

[iDroid](https://github.com/tiann/iDroid/releases/tag/v0.8) supplies the native compatibility kernel, firmware preparation, GPU integration, guest panel, device links, installer and original clipboard transport. AIOS builds on that work with the workflows above. The graphics integration depends on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).

[Alper Samur's ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) is an independent reference with multiple guest versions and optional rooted operation. AIOS focuses on one non-root phone profile and direct handoffs to Android. No ASoftware code is included. There is no comparative speed or compatibility benchmark yet.

## Privacy

The guest shares the Android app sandbox. Install trusted software and use test data. Avoid credentials and confidential material. Android notification access is broad. AIOS filters for new eligible previews from the default messaging app while Link is active and the phone is focused and unlocked. Revoke the permission in Android Settings when finished. Clipboard and preview filters can miss secrets. File copies remain when you disconnect a folder. A request interrupted before processing may leave its last contents on disk.

Apple account creation, web iCloud and joining a FaceTime invitation use a separate Android browser. Those browser sessions cannot enable native Apple services. See the [compatibility list](COMPATIBILITY.md) before installing.

GPL-3.0-or-later, subject to individual component notices. See [LICENSE](LICENSE) and [CREDITS.md](CREDITS.md). AIOS is independent of Apple, Google and the upstream projects.
