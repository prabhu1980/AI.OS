<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android.<br>Made by Purpledrops from heaven</p>

**AIOS runs iOS user space locally on an ARM64 Android phone.** The APK includes AIOS Link, a native iOS app for working with Android files, sharing text and checking connectivity from inside iOS. The runtime builds on [iDroid by tiann and contributors](CREDITS.md).

[Download 0.5.0-alpha for ARM64](https://github.com/prabhu1980/AIOS/releases/download/v0.5.0-alpha/AIOS-v0.5.0-alpha-arm64.apk) · [SHA-256 checksums](https://github.com/prabhu1980/AIOS/releases/download/v0.5.0-alpha/SHA256SUMS.txt) · [Release notes](https://github.com/prabhu1980/AIOS/releases/tag/v0.5.0-alpha) · [Build](BUILD.md)

**Experimental update for spare devices.** This build changes the iOS startup services on a cold boot. Use a disposable or backed-up guest and leave Apple Account fields blank. The last physical test was on 0.4.0. The [0.4.1 Android setup patch](https://github.com/prabhu1980/AIOS/releases/tag/v0.4.1-alpha) remains available.

Use an ARM64 phone with LSE atomics. Aim for 8 GB of RAM and 50 GB of free storage. The development-signed APK contains no Apple firmware. [Installation and update instructions](#install-or-update)

## What works today

| Feature | Latest result |
| --- | --- |
| Setup and upgrades | The signed Android 16 emulator update from 0.4.1 to 0.5 passed. The new service migration passed tests on synthetic iOS startup caches. |
| iOS on a physical phone | On a Samsung SM-S948B running Android 17, the 0.2 → 0.4.0 update preserved the existing guest. It reached the Home Screen and opened AIOS Link. |
| Internet inside iOS | Link displayed Android’s Wi-Fi status and received an HTTPS response from Apple on the Samsung. Cellular handover remains unverified. |
| Files and clipboard | Two-way transfers passed with simulated guest storage and clipboard pipes. A full round trip on a physical phone remains unverified. |
| Apple Account | Continue stalled on 0.4.0. The 0.5 startup policy restores 14 account-related services on demand when present in the firmware. Verification, iCloud and App Store access remain unconfirmed. |
| Siri | **Hold side** in the session menu sends a 1.2-second press to iOS. The profile permits four additional speech services. Siri activation and spoken replies are unverified. |
| Apple Intelligence and Watch | The iPhone 14 profile falls outside [Apple’s supported devices](https://support.apple.com/en-in/121115). The guest also lacks the Bluetooth controller for Watch pairing. |
| Apple Phone and Messages | This source adds a simulated line: CommCenter can be loaded, and a dial returns a call id with originating, alerting and conversation indications. There is no audio and the call does not use the SIM. The 0.5.0-alpha APK does not include it. Carrier SMS in Messages remains unavailable. |

[Full compatibility table](COMPATIBILITY.md) · [Device and emulator results](STATUS.md) · [How the integration works](INTEGRATION.md)

<p align="center">
  <img src="docs/screens/setup.png" width="30%" alt="AIOS setup with network settings and a free storage check">
  <img src="docs/screens/files.png" width="30%" alt="Folder permissions and file sharing on Android">
  <img src="docs/screens/apps.png" width="30%" alt="Android app pins and controls for installing iOS apps">
</p>

These Android emulator screenshots show Setup, Files and Apps in 0.5.0. [Watch the 0.3 launcher animation](https://github.com/prabhu1980/AIOS/releases/download/v0.3.0-alpha/AIOS-animation.mp4).

## What to try in AIOS Link

Open AIOS Link from the iOS Home Screen. Android handles the final call confirmation, message composer and radio controls.

**Files** — On Android open **AIOS → Files → Choose a folder to browse in iOS**. Grant read access to a folder containing test files. In the guest, initialize **On My iPhone** in Files, then open **AIOS Link → Files → Browse Android files**. Pick a document and approve its copy. Look for it in **Files → On My iPhone → AIOS**. For automatic transfers in both directions, set up a separate sync folder. The Android originals in your read-only folder stay unchanged.

**Call & text** — Select a contact inside Link or enter a number. Tap **Call with SIM**, review the number on Android and confirm. Alternatively open the dialer. **Messages** prepares a draft in the Android messaging app. For incoming previews, opt in under **AIOS → AIOS Link → Message previews** and grant notification access. Previews expire after 30 seconds. There is no SMS history import.

**Devices** — Link can request Android Wi-Fi, mobile data, Bluetooth pairing and audio controls. A separate **Test iOS internet** action checks HTTPS from the guest. The Android connection indicator alone cannot confirm guest connectivity. Enable Live Clipboard here and on Android to sync recent plain text when you return to Link.

An iOS Shortcut can use `aioslink://call?number=%2B12025550178` or `aioslink://sms?number=%2B12025550178&body=Hello`. Shortcuts open Android’s dialer or composer. They cannot place a direct call or send a message.

## Install or update

1. Check the [upstream requirements](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md) and [known limitations](COMPATIBILITY.md). Avoid running multiple copies of the engine.
2. Check the APK digest against the release checksums. This is a development-signed build. **Updating from 0.1 through 0.4.1?** Back up important data, shut down the guest, install the new APK over the existing app and choose **Update**. Keep the existing app and storage. Stop if Android reports a signing conflict. We tested the 0.2 to 0.4.0 upgrade on a populated phone. The 0.5 Android update was tested on an emulator. Guest migration needs a cold boot and the original iOS launch cache.
3. For a new installation, open **Start here**. The target is the runtime’s iPhone 14 profile (`iPhone14,7`, iOS 27.2.1, build `24B156`). No Apple software is included. Review [Apple’s software licence agreements](https://www.apple.com/legal/sla/) and use only software you have permission to run. AIOS grants no additional rights.
4. A configured installation can resume directly. Once the iOS Home Screen is ready, AIOS queues Link automatically for each new companion build. Version 0.5.0 keeps the same Link build as 0.4.0. If Link is missing, use **Apps → Install or update AIOS Link**. No separate Android assistant is required.

### Verify the download

Compare the APK’s SHA-256 digest with the [published checksum file](https://github.com/prabhu1980/AIOS/releases/download/v0.5.0-alpha/SHA256SUMS.txt). In PowerShell, run this command in the download folder.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\AIOS-v0.5.0-alpha-arm64.apk
```

### If a clipboard prompt mentions iDroid Assistant

AIOS 0.2 included the older assistant. The 0.4 and 0.5 releases bundle only AIOS Link. Check the version in **Device → About AIOS** and reopen Link in iOS. An operating system paste permission prompt can still appear. If the old name persists, [report the screen and app version](https://github.com/prabhu1980/AIOS/issues) using sample text. Keep account details, phone numbers and clipboard contents private.

## How it works

AIOS is an independent modification of [iDroid v0.8 by tiann and contributors](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). Their **ikernel** implements the kernel interfaces expected by ARM64 iOS user-space programs. Android owns the kernel, permissions, SIM and radios. AIOS adds its own UIKit client, a local exchange with Android, device controls and a launcher. No second phone or remote streaming service is used.

The kernel adds virtual PCI interfaces to the existing private QMUX transport, including a data-path service so cellular CommCenter can open a channel, and a baseband marker so launchd loads that job. Only the guest’s CommCenter process can open the channels. The host answers device, SIM, registration and one simulated call. It can also report connected cellular data. None of this is a carrier call, and there is no call audio. A separate [hardware layer](HAL.md) samples the Android devices that exist and writes a short status file for the guest. It does not invent push, store receipts, Game Center sign-in, iCloud sync, or a biometric match. Game Center's two services are allowed to start on demand, and the iPhone registry lists the experimental camera nodes. A fresh Android location fix is published for the guest location daemon. See [what is simulated](EMULATION.md), [the test results](STATUS.md) and [the protocol implementation](INTEGRATION.md).

The account service changes build on [raccoonclub’s upstream work](https://github.com/tiann/iDroid/pull/1627). AIOS also permits four phone and four speech services on demand. The guest still marks Apple’s Setup Assistant complete. The **Hold side** action uses the iOS hardware input path. It does not record speech or invoke an Android assistant.

AIOS also offers Android app pins, a floating session where supported, and a small offline classifier that suggests actions for text you select or share. Try “Text +12025550142 Running late”. The Adaptive profile adjusts for memory and heat. No measured speed advantage is claimed. See [the feature plan](PLAN.md) and [integration details](INTEGRATION.md).

## How AIOS differs

[iDroid](https://github.com/tiann/iDroid/releases/tag/v0.8) supplies the native compatibility kernel, firmware preparation, GPU integration, guest panel, device links, installer and original clipboard transport. AIOS builds on that work with the workflows above. The graphics integration depends on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).

[Alper Samur's ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) is an independent reference with multiple guest versions and optional rooted operation. AIOS focuses on one non-root phone profile and direct handoffs to Android. No ASoftware code is included. There is no comparative speed or compatibility benchmark yet.

## Privacy

The guest shares the Android app sandbox. Install trusted software and use test data. Avoid credentials and confidential material. On Android 13 and later, the basic phone state permission allows the radio bridge to check the active data connection. It sends no subscriber identifiers. The SMS receiver is off by default. It needs a compatible guest subscription, specific consent and Android permission. The tested iOS guest made no subscription. AIOS does not read the SMS inbox or capture the Phone screen. Android notification access is broad. AIOS filters for new eligible previews from the default messaging app while Link is active and the phone is focused and unlocked. Revoke the permission in Android Settings when finished. Clipboard and preview filters can miss secrets. File copies remain when you disconnect a folder. A request interrupted before processing may leave its last contents on disk.

Joining a FaceTime invitation opens an Android browser. AIOS does not offer an account login in Android setup. See the [compatibility list](COMPATIBILITY.md) before installing.

GPL-3.0-or-later, subject to individual component notices. See [LICENSE](LICENSE) and [CREDITS.md](CREDITS.md). AIOS is independent of Apple, Google and the upstream projects.
