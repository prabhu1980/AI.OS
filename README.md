<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android.<br>Made in India <img src="docs/india.png" width="24" height="16" alt="Indian flag"> with ❤️ by Purpledrops</p>

**AIOS runs iOS user space locally on an ARM64 Android phone.** The APK includes AIOS Link, a native iOS app for working with Android files, sharing text and checking connectivity from inside iOS. The runtime builds on [iDroid by tiann and contributors](CREDITS.md).

[Download 0.4.1-alpha for ARM64](https://github.com/prabhu1980/AIOS/releases/download/v0.4.1-alpha/AIOS-v0.4.1-alpha-arm64.apk) · [SHA-256 checksums](https://github.com/prabhu1980/AIOS/releases/download/v0.4.1-alpha/SHA256SUMS.txt) · [Release notes](https://github.com/prabhu1980/AIOS/releases/tag/v0.4.1-alpha) · [Build](BUILD.md)

Use a spare ARM64 phone with LSE atomics. Aim for 8 GB of RAM and 50 GB of free storage. The development-signed APK contains no Apple firmware. [Installation and update instructions](#install-or-update)

## What works today

| Feature | Latest result |
| --- | --- |
| Setup and upgrades | 0.4.1 checks storage and removes browser account setup. The update passed on an Android 16 emulator. |
| iOS on a physical phone | On a Samsung SM-S948B running Android 17, the 0.2 → 0.4.0 update preserved the existing guest. It reached the Home Screen and opened AIOS Link. |
| Internet inside iOS | Link displayed Android’s Wi-Fi status and received an HTTPS response from Apple on the Samsung. Cellular handover remains unverified. |
| Files and clipboard | Two-way transfers passed with simulated guest storage and clipboard pipes. A full round trip on a physical phone remains unverified. |
| Apple Account | Settings opens the form, but Continue stalls. Required services are disabled. **Leave account fields blank.** Native iCloud sign-in and App Store downloads are unavailable. |
| Apple Phone and Messages | The stock Phone app could not place a call. Messages cannot receive Android SMS. The guest never connected to the experimental modem transport. |

[Full compatibility table](COMPATIBILITY.md) · [Device and emulator results](STATUS.md) · [How the integration works](INTEGRATION.md)

<p align="center">
  <img src="docs/screens/setup.png" width="30%" alt="AIOS setup with network settings and a free storage check">
  <img src="docs/screens/files.png" width="30%" alt="Folder permissions and file sharing on Android">
  <img src="docs/screens/sync.png" width="30%" alt="Clipboard and message preview settings">
</p>

These Android emulator screenshots show setup in 0.4.1 and the Files and Sync screens in 0.3. [Watch the 0.3 launcher animation](https://github.com/prabhu1980/AIOS/releases/download/v0.3.0-alpha/AIOS-animation.mp4).

## What to try in AIOS Link

Open AIOS Link from the iOS Home Screen. Android handles the final call confirmation, message composer and radio controls.

**Files** — On Android open **AIOS → Files → Choose a folder to browse in iOS**. Grant read access to a folder containing test files. In the guest, initialize **On My iPhone** in Files, then open **AIOS Link → Files → Browse Android files**. Pick a document and approve its copy. Look for it in **Files → On My iPhone → AIOS**. For automatic transfers in both directions, set up a separate sync folder. The Android originals in your read-only folder stay unchanged.

**Call & text** — Select a contact inside Link or enter a number. Tap **Call with SIM**, review the number on Android and confirm. Alternatively open the dialer. **Messages** prepares a draft in the Android messaging app. For incoming previews, opt in under **AIOS → AIOS Link → Message previews** and grant notification access. Previews expire after 30 seconds. There is no SMS history import.

**Devices** — Link can request Android Wi-Fi, mobile data, Bluetooth pairing and audio controls. A separate **Test iOS internet** action checks HTTPS from the guest. The Android connection indicator alone cannot confirm guest connectivity. Enable Live Clipboard here and on Android to sync recent plain text when you return to Link.

An iOS Shortcut can use `aioslink://call?number=%2B12025550178` or `aioslink://sms?number=%2B12025550178&body=Hello`. Shortcuts open Android’s dialer or composer. They cannot place a direct call or send a message.

## Install or update

1. Check the [upstream requirements](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md) and [known limitations](COMPATIBILITY.md). Avoid running multiple copies of the engine.
2. Check the APK digest against the release checksums. This is a development-signed build. **Updating from 0.1 through 0.4.0?** Back up important data, shut down the guest, install the new APK over the existing app and choose **Update**. Keep the existing app and storage. Stop if Android reports a signing conflict. We tested the 0.2 to 0.4.0 upgrade on a populated phone. The 0.4.1 Android update was tested on an emulator.
3. For a new installation, open **Start here**. The target is the runtime’s iPhone 14 profile (`iPhone14,7`, iOS 27.2.1, build `24B156`). No Apple software is included. Review [Apple’s software licence agreements](https://www.apple.com/legal/sla/) and use only software you have permission to run. AIOS grants no additional rights.
4. A configured installation can resume directly. Once the iOS Home Screen is ready, AIOS queues Link automatically for each new companion build. Version 0.4.1 keeps the same Link build as 0.4.0. If Link is missing, use **Apps → Install or update AIOS Link**. No separate Android assistant is required.

### Verify the download

Compare the APK’s SHA-256 digest with the [published checksum file](https://github.com/prabhu1980/AIOS/releases/download/v0.4.1-alpha/SHA256SUMS.txt). In PowerShell, run this command in the download folder.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\AIOS-v0.4.1-alpha-arm64.apk
```

### If a clipboard prompt mentions iDroid Assistant

AIOS 0.2 included the older assistant. The 0.4 releases bundle only AIOS Link. Check the version in **Device → About AIOS** and reopen Link in iOS. An operating system paste permission prompt can still appear. If the old name persists, [report the screen and app version](https://github.com/prabhu1980/AIOS/issues) using sample text. Keep account details, phone numbers and clipboard contents private.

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
