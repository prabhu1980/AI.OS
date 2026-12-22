<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center"><b>Experimental:</b> an iOS environment that runs locally on ARM64 Android.<br>Made by Purpledrops from heaven</p>

> **⚠️ AIOS is experimental alpha software (v0.5.0-alpha).** Expect crashes, missing features and apps that don't run. It is not a daily-driver iPhone replacement. Use a spare device or backed-up data, and leave Apple Account fields blank. The last physical-phone test was on 0.4.0; the hardware-emulation work added to the source after 0.5.0 has not been booted on a physical phone.

## What it is

**AIOS runs iOS user space locally on an ARM64 Android phone.** It is a GPL-3.0-or-later fork of **[iDroid by tiann and contributors](https://github.com/tiann/iDroid)**. iDroid is not copied into this repository: the build fetches a pinned upstream commit and applies AIOS on top, so a later iDroid commit can be tried without replacing the fork. The pin, the update check, and the list of what AIOS adds are in [AIOS-vs-iDroid.md](AIOS-vs-iDroid.md). iDroid provides the compatibility kernel (ikernel), firmware preparation, GPU integration and installer. Graphics depend on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan). No second phone or remote streaming service is used.

AIOS adds its own setup and upgrade screens, a launcher, device controls, and **AIOS Link**, a native iOS app that connects the iOS guest to the Android host for files, clipboard, calls/texts handoff and network controls. On top of that it adds a **hardware-emulation layer** that passes real information from the Android phone into iOS where it honestly can, and says plainly where it can't.

**No Apple software is included.** AIOS ships no Apple firmware. During setup you download the iOS software from Apple yourself. Review [Apple's software licence agreements](https://www.apple.com/legal/sla/) and use only software you have permission to run; complying with Apple's licence is your responsibility. AIOS is independent of Apple, Google and the upstream projects.

<p align="center">
  <img src="docs/screens/setup.png" width="30%" alt="AIOS setup on the Android emulator">
  <img src="docs/screens/files.png" width="30%" alt="Folder permissions and file sharing on Android">
  <img src="docs/screens/apps.png" width="30%" alt="Android app pins and controls for installing iOS apps">
</p>
<p align="center"><sub>Android emulator screenshots of Setup, Files and Apps in 0.5.0. Phone screenshots of the iOS Home Screen are still to come.</sub></p>

## Requirements

- ARM64 Android phone with LSE atomics
- About **8 GB RAM** and **50 GB free storage**
- A development-signed APK (allow installing from this source)
- Guest profile: iPhone 14 (`iPhone14,7`)

## Install or update

1. Download the APK from the [v0.5.0-alpha release](https://github.com/prabhu1980/AI.OS/releases/tag/v0.5.0-alpha) and compare its SHA-256 with the checksum file on that page. Check the [compatibility list](COMPATIBILITY.md) first, and avoid running several copies of the engine.
2. Install the APK on the phone (allow installs from your browser or file manager when asked).
3. **Updating from 0.1 to 0.4.1:** back up important data, shut down the guest, install the new APK over the existing app and choose **Update**. Keep the existing app and storage. Stop if Android reports a signing conflict.
4. For a new installation, open **Start here**. AIOS contains no Apple software; it downloads the iOS firmware from Apple during setup (see above).
5. Once the iOS Home Screen is ready, AIOS installs **AIOS Link** automatically. If it is missing, use **Apps → Install or update AIOS Link**.

To build from source, see [BUILD.md](BUILD.md).

## Features

**iOS on the phone**
- iOS user space on a physical phone: on a Samsung SM-S948B (Android 17), an upgrade from 0.2 to 0.4.0 kept the existing guest, reached the iOS Home Screen and opened AIOS Link.

**AIOS Link**
- **Files:** browse an Android folder you choose from iOS Files and copy documents in, with an optional two-way sync folder. Tested with simulated guest storage; a full round trip on a physical phone is still unverified.
- **Clipboard:** share recent plain text between iOS and Android (two-way transfers passed in simulation).
- **Network:** Link shows Android's Wi-Fi status and received an HTTPS response from Apple inside iOS on the Samsung. Cellular handover is unverified.
- **Call & text handoff:** Link can hand a number to Android's dialer (you confirm the call on Android) and prepare SMS drafts in Android's messaging app. Incoming message previews are opt-in.

**Hardware-emulation layer (in source, merged after 0.5.0-alpha)**
- **Radio:** the phone's airplane mode, signal bars and call waiting are applied to a virtual line, so iOS can see a line state. There is still no carrier audio and no SIM identity.
- **Battery:** the Android battery level, charging state and low-power mode are read.
- **Display:** the Android brightness and Night Display state are read.
- **Location:** a fresh location fix from the Android phone is delivered for the guest location daemon and handed to Core Location; it expires after two minutes. `locationd` may refuse it. The Hardware screen can also run lab scenarios, charging and network overrides, public city GPS presets and a simulated walk. Those replace the phone's values on the pipes that already exist. A Live Lab Feed shows which bridges are ready and the latest lab actions. They are not a second simulated device.
- **Sensors and camera:** whether the phone has each sensor and camera is reported; accelerometer, gyroscope and magnetometer samples already arrive through iDroid, and front/back camera frames use iDroid's capture. A guest photo is unverified.
- Other subsystems (Wi-Fi, Bluetooth, NFC, haptics, audio) are reported honestly as present or unavailable. See [HAL.md](HAL.md) and [EMULATION.md](EMULATION.md).

**Other**
- Apple Account services are restored on demand when present in the firmware; sign-in, iCloud and App Store access remain unconfirmed.
- A **Hold side** button sends a side-button press to iOS for Siri (activation unverified).
- Android app pins, a floating session where supported, and published checksums, build instructions and status docs.

[Full compatibility table](COMPATIBILITY.md) · [Device and emulator results](STATUS.md) · [How the integration works](INTEGRATION.md)

## Limitations (honest)

- **Alpha and experimental.** Crashes, missing APIs and incompatible apps are expected. Performance varies by device.
- **What cannot be faked.** Some things depend on Apple hardware or Apple's servers and are reported as unavailable rather than simulated:
  - **Secure Enclave attestation**: there is no Secure Enclave, so the guest cannot create a key Apple will attest.
  - **Face ID / Touch ID**: a successful biometric match is never returned.
  - **Apple push (APNs)**, **App Store / StoreKit** purchases and downloads, **Game Center** sign-in, and **iCloud / CloudKit** sync.
  - **MMS, real SIM identity and call audio.** The virtual line is not a carrier line.
  - A **live cellular baseband**: there is no modem firmware or radio.
  - **Apple ID sign-in**: unconfirmed, and blocked on attestation. Leave Apple Account fields blank.
- **App Store apps don't run**, because they are encrypted (FairPlay).
- No real cellular calling or carrier SMS inside iOS, no Watch pairing (no Bluetooth controller in the guest), and no Apple Intelligence (the emulated iPhone 14 profile isn't supported).
- The virtual line and hardware layer added after 0.5.0-alpha are in the source and are not part of the published 0.5.0 APK.
- Heavy requirements, and the APK is development-signed.
- No Apple software is included; see the licence note above.

## Credits and licence

- **[iDroid](https://github.com/tiann/iDroid) by tiann and contributors**: the base this project is built on. Full credit to the iDroid project.
- Account service changes build on [raccoonclub's upstream work](https://github.com/tiann/iDroid/pull/1627).
- Graphics: [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).
- More credits and component notices: [CREDITS.md](CREDITS.md).

AIOS is licensed under **GPL-3.0-or-later**, like its upstream, subject to individual component notices. See [LICENSE](LICENSE).

---

<p align="center"><sub><b>Made by Purpledrops from heaven</b></sub></p>
