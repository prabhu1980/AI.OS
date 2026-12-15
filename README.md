<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android.<br>Made in India <img src="docs/india.png" width="24" height="16" alt="Indian flag"> with ❤️ by Purpledrops</p>

**AIOS runs ARM64 iOS user space locally on Android.** It includes AIOS Link, a native iOS companion for exchanging files and text with Android. The aim is to edit a document in an iOS app and bring it back to the same phone’s Android storage.

**0.4.1-alpha** removes the Android browser account steps and checks available space before setup. Apple’s sign-in form opens in iOS Settings, but the required services are disabled. **Leave the account fields blank.** This patch does not enable Apple Account sign-in.

**0.4.0-alpha was tested on a Samsung SM-S948B running Android 17.** The existing iOS installation reached its Home Screen after an in-place update from 0.2. Apple’s Phone app and AIOS Link both opened. Link read Android’s Wi-Fi status and reached Apple over HTTPS. **Apple Phone could not place a call. Apple Messages cannot receive Android SMS.** The new experimental modem transport waited for an iOS client that never connected. Native iCloud sign-in and the App Store are also unavailable.

[Download ARM64 APK](https://github.com/prabhu1980/AIOS/releases/download/v0.4.1-alpha/AIOS-v0.4.1-alpha-arm64.apk) · [Release and checksums](https://github.com/prabhu1980/AIOS/releases/tag/v0.4.1-alpha) · [What works and what’s missing](COMPATIBILITY.md) · [Test evidence](STATUS.md) · [Build](BUILD.md) · [Credits](CREDITS.md)

<p align="center">
  <img src="docs/screens/home.png" width="30%" alt="AIOS home and device requirements">
  <img src="docs/screens/files.png" width="30%" alt="Folder permissions and file sharing on Android">
  <img src="docs/screens/sync.png" width="30%" alt="Clipboard and message preview settings">
</p>

The screenshots and [launcher animation](https://github.com/prabhu1980/AIOS/releases/download/v0.3.0-alpha/AIOS-animation.mp4) show the 0.3 Android host on a test emulator. Its CPU fails the guest boot check by design.

## What to try in AIOS Link

These are companion workflows. Test results for each path are in the [compatibility table](COMPATIBILITY.md).

**Files** — On Android open **AIOS → Files → Choose a folder to browse in iOS**. Grant read access to a folder containing test files. In the guest, initialize **On My iPhone** in Files, then open **AIOS Link → Files → Browse Android files**. Pick a document and approve its copy. Look for it in **Files → On My iPhone → AIOS**. For automatic transfers in both directions, set up a separate sync folder. The Android originals in your read-only folder stay unchanged.

**Call & text** — Select a contact inside Link or enter a number. Tap **Call with SIM**, review the number on Android and confirm. Alternatively open the dialer. **Messages** prepares a draft in the Android messaging app. For incoming previews, opt in under **AIOS → AIOS Link → Message previews** and grant notification access. Previews expire after 30 seconds. There is no SMS history import.

**Devices** — Link can request Android Wi-Fi, mobile data, Bluetooth pairing and audio controls. A separate **Test iOS internet** action checks HTTPS from the guest. The Android connection indicator alone cannot confirm guest connectivity. Enable Live Clipboard here and on Android to sync recent plain text when you return to Link.

An iOS Shortcut can use `aioslink://call?number=%2B12025550178` or `aioslink://sms?number=%2B12025550178&body=Hello`. Shortcuts open Android’s dialer or composer. They cannot place a direct call or send a message.

## Install or update

1. Use a spare high-end ARM64 Android phone with LSE atomics. Aim for at least 8 GB RAM and 50 GB free for setup. Check [upstream requirements](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md). Avoid running multiple copies of the engine.
2. Check the APK digest against the release checksums. This is a development-signed build. **Updating from 0.1 through 0.4.0?** Back up important data, shut down the guest, install the new APK over the existing app and choose **Update**. Keep the existing app and storage. Stop if Android reports a signing conflict. We tested the 0.2 to 0.4.0 upgrade on a populated phone. The 0.4.1 Android update was tested on an emulator.
3. For a new installation, open **Start here**. The target is the runtime’s iPhone 14 profile (`iPhone14,7`, iOS 27.2.1, build `24B156`). No Apple software is included. Review [Apple’s software licence agreements](https://www.apple.com/legal/sla/) and use only software you have permission to run. AIOS grants no additional rights.
4. A configured installation can resume directly. After the guest reports Home ready, AIOS queues Link automatically. This updates the companion and leaves the iOS version alone. If Link is missing, use **Apps → Install or update AIOS Link**. There is no separate Android assistant to download. Other installed apps are left in place.

## How it works

AIOS is an independent modification of [iDroid v0.8 by tiann and contributors](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). Their **ikernel** implements the kernel interfaces expected by ARM64 iOS user-space programs. Android owns the kernel, permissions, SIM and radios. AIOS adds its own UIKit client, a local exchange with Android, device controls and a launcher. No second phone or remote streaming service is used.

The 0.4 kernel exposes two private QMUX device endpoints for an iOS telephony service. Android starts listening with the session, independently of the Link screen. Synthetic tests cover call requests and incoming SMS packets. This profile lacks a registered modem and the services Apple’s apps depend on. See [the device test](STATUS.md) and [the protocol implementation](INTEGRATION.md).

AIOS also offers Android app pins, a floating session where supported, and a small offline classifier that suggests actions for text you select or share. Try “Text +12025550142 Running late”. The Adaptive profile adjusts for memory and heat. No measured speed advantage is claimed. See [the feature plan](PLAN.md) and [integration details](INTEGRATION.md).

## How AIOS differs

[iDroid](https://github.com/tiann/iDroid/releases/tag/v0.8) supplies the native compatibility kernel, firmware preparation, GPU integration, guest panel, device links, installer and original clipboard transport. AIOS builds on that work with the workflows above. The graphics integration depends on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).

[Alper Samur's ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) is an independent reference with multiple guest versions and optional rooted operation. AIOS focuses on one non-root phone profile and direct handoffs to Android. No ASoftware code is included. There is no comparative speed or compatibility benchmark yet.

## Privacy

The guest shares the Android app sandbox. Install trusted software and use test data. Avoid credentials and confidential material. The SMS receiver is off by default. It needs a compatible guest subscription, specific consent and Android permission. The tested iOS guest made no subscription. AIOS does not read the SMS inbox or capture the Phone screen. Android notification access is broad. AIOS filters for new eligible previews from the default messaging app while Link is active and the phone is focused and unlocked. Revoke the permission in Android Settings when finished. Clipboard and preview filters can miss secrets. File copies remain when you disconnect a folder. A request interrupted before processing may leave its last contents on disk.

Joining a FaceTime invitation opens an Android browser. AIOS does not offer an account login in Android setup. See the [compatibility list](COMPATIBILITY.md) before installing.

GPL-3.0-or-later, subject to individual component notices. See [LICENSE](LICENSE) and [CREDITS.md](CREDITS.md). AIOS is independent of Apple, Google and the upstream projects.
