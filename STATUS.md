# AIOS status

## Source after the virtual line · 16 December 2026

`gamed` and `gamepolicyd` are restored on demand, and the iPhone registry includes the upstream experimental camera nodes. JVM job-report parsing accepts the new counter. No phone has booted this tree. Game Center still cannot sign in. A guest photo is unverified. A fresh Android location fix is published for the guest location daemon, and `locationd` may refuse it. Push, StoreKit purchases, iMessage registration, iCloud sync and Face ID remain outside what this phone can attest. Made by Purpledrops from heaven.

## Source after 0.5.0-alpha · 16 December 2026

The virtual line in this tree is covered by the JVM suites: discovery now lists DMS and UIM, a dial returns a call id and three call-state indications, and a replay does not open Android. No physical phone has booted this tree. The 0.5.0-alpha results below still describe the last published APK. Simulated voice registration is not a carrier result. Apple Account sign-in is still blocked on attestation, as [EMULATION.md](EMULATION.md) records.

## 0.5.0-alpha · 15 December 2026

**Android and isolated protocol tests passed. No physical phone has run this build.** Use a spare device and test data. Native Apple Account verification, Siri, calls from Apple Phone and SMS in Apple Messages have no successful on-device result. The iPhone 14 profile lacks Apple Intelligence support and a guest Bluetooth controller for Apple Watch.

| Check | Result |
| --- | --- |
| Update | All five earlier APKs matched the signer and package. The development build updated 0.4.1 on Android 16. The final signed build installed over that build and its installed SHA-256 matched the release APK. Link remains 0.4 build 4. The only new permission since 0.4.1 is `READ_BASIC_PHONE_STATE`. |
| Android interface | Reviewed setup, Compatibility and About. Android tests sampled emulated motion sensors, switched the performance profile and pinned and unpinned an app. Setup showed free space and no account entry or web login. Tapping **Hold side** in an isolated production menu restored focus and delivered one down and up pair 1,212 ms apart to a test receiver. No iOS device or speech engine took part. |
| Startup policy | Host fixtures migrated fresh and previously pruned caches, preserved on-demand Mach services, removed eager triggers, checked repeated boots, recovered damaged caches and kept watch exclusions. The new counters reported both complete and partial synthetic caches correctly. The actual jobs depend on the installed firmware and its saved original cache. |
| Native radio | The x86-64 JNI test used the interface code on both channels with an Android responder. It covered caller restrictions, discovery, short reads, unavailable data service, synthetic VOICE failure and SMS packets, replay, pause and disconnect. No SIM call, live message or real CommCenter ran. |
| Other checks | Fourteen JVM suites passed, including subscription changes during a network query and cancellation of held input. The Android exchange fixture passed with simulated iOS files and clipboard. The APK contained the exact local kernel, preparation tool, Link and credits. The offline profile check rejected a modified kernel. |

The [upstream device report](https://github.com/tiann/iDroid/pull/1627#issuecomment-7687895023) describes Apple verification failures even with account services and imagent available. Keep personal credentials out of this build. [Integration details](INTEGRATION.md) · [Limitations](COMPATIBILITY.md)

### Release identity

- Android `dev.aios.mobile` · version code 6 · APK SHA-256 `c858dccf7010845713a86728bde7c0a6fc2eaafbe4ba019f1e0d299c38ffa010`
- ARM64 kernel SHA-256 `a9dfaf6a8544c3d3ab63f43496363b241723795b914b9f89a1c191150f80b8a0`
- Firmware preparation tool SHA-256 `be6e35cc368201bc932fc22d4941f8608a99b7fb70255c0620dbc541da6dcdea`
- AIOS Link IPA SHA-256 `a9fdbe0e1c385100a403769e4fa6bf4b5f57d8c89205abc20c8887094e96d7d4`

## 0.4.1-alpha · 15 December 2026

**Android setup patch. Native Apple Account sign-in remains unavailable.** On the physical 0.4.0 guest, Settings displayed Apple’s own account panel and email field. A tester reported that Continue did not advance. No authentication was verified. The [firmware profile check](tools/check_profile.py) confirms that both APKs carry the same firmware preparation tool. Its pinned source marks Setup Assistant complete and removes the Apple Account, AuthKit and iCloud jobs.

The 0.4.1 host removes web account actions from the [setup screen](https://github.com/prabhu1980/AI.OS/blob/v0.4.1-alpha/docs/screens/setup.png) and checks storage for downloads and local IPSW installation. It uses the unchanged Link 0.4 build 4, kernel and firmware preparation binary. There is no new permission compared with 0.4.0.

- Android package `dev.aios.mobile` · version code 5 · APK SHA-256 `3f6b86391721e2c87623dba14a773f5dd269c5b2c5dad9ac90cf29217c3d29fa`
- The Android 16 test emulator accepted the update over 0.3. Its installed APK matched the release file. Setup, storage text and the unsupported-CPU path passed. The setup screen showed no browser sign-in controls or credential fields.
- All eleven JVM suites and signature comparisons against 0.1 through 0.4.0 passed. The real phone ran 0.4.0. The 0.4.1 patch has not been installed on that phone.

## 0.4.0-alpha · 15 December 2026

**The in-place upgrade and guest boot worked on one ARM64 phone. Stock calling failed. Stock SMS is unavailable.** These results cover an existing installation on a Samsung SM-S948B with Android 17. The selected runtime profile is iPhone14,7, iOS 27.2.1 (24B156). We did not test a fresh firmware installation.

| Check | Result |
| --- | --- |
| Update over 0.2 | Shut down iOS normally, checked that the guest processes exited, then installed the signed APK over the existing app. Android retained the application ID and first installation time. The installed APK matched the local SHA-256. No data clearing or firmware reinstall. |
| Launch | Observed the boot logo, interactive iOS Home Screen, Apple Phone keypad and AIOS Link. The signed APK matched the installed bytes on a second check. |
| Link 0.4 | The initial connection label was unavailable. On return, Link showed Android’s metered Wi-Fi route and speaker. The Devices screen rendered the Indian flag, heart and Purpledrops credit. The in-guest HTTPS test returned HTTP 200 from Apple on Wi-Fi. No cellular switch or accessory pairing tested. |
| Clipboard identity | The old 0.2 APK still contained the legacy clipboard prompt text and bundled a second assistant. The 0.4 release check rejects that text in Android resources, DEX and the guest executable, checks both guest display names and excludes the old installer payload. This does not verify every OS paste prompt or remove existing user apps. |
| Apple Phone | Entered a number on Apple's keypad and pressed Call once. No guest QMUX channel opened. Both Android SIMs remained idle. No call was placed from another dialer. |
| Apple Messages | No modem subscription. The receiver stayed off. No real SMS was sent or imported. No message history was accessed. |
| Permissions | Android call and incoming SMS permissions were ungranted during the test. The failure occurred before any Android call request. |
| Kernel and host | The rebuilt ARM64 kernel booted the existing guest. The host logged that QMUX was listening. The stock services never connected. |
| Protocol tests | In an isolated Android 16 x86-64 emulator, the JNI fixture exercised the native device adapter and Android radio host, including synthetic call and SMS packets, invalid clients, replay, pause and disconnect. This test has no Apple telephony process or carrier. |
| Other checks | Eleven Java test suites, the Android guest-storage fixture, package checks and comparison with the 0.1, 0.2 and 0.3 APKs passed. This is separate from testing upgrades on a populated phone. |

The About panel in this APK predates the hardware run. Its statement about physical verification is superseded by the results above. Previous sections below describe earlier versions only.

### Release identity

- Android package `dev.aios.mobile` · version code 4 · guest app `dev.aios.link` build 4
- APK SHA-256 `a533ecac7f7edfbd8eaa6dfdeebecf83779e34797a9407d1625d577bd556d360`
- Kernel SHA-256 `6ca213964d9a5e013ca1915c080cec703a99b4a6341789e4ab107288195b5010`
- Bundled Link IPA SHA-256 `a9fdbe0e1c385100a403769e4fa6bf4b5f57d8c89205abc20c8887094e96d7d4`
- Development signing certificate SHA-256 `fdbbce4ea739e933193d097f34e0ed80b712fda251a6ad63cf70d060dc571453`

See [compatibility](COMPATIBILITY.md), [integration](INTEGRATION.md) and [build and test instructions](BUILD.md).

## 0.3.0-alpha · 15 December 2026

**Tested on Android 16 in the isolated AIOS_API36 x86-64 emulator. No physical ARM64 guest boot.** No Apple firmware was supplied or downloaded. The emulator runs the host through Android translation and the guest CPU check correctly rejects it. Android fixtures use the same packaged Link payload and simulated guest storage. See the [compatibility list](COMPATIBILITY.md) and [test commands](BUILD.md).

| Area | What we verified |
| --- | --- |
| Install | Compared the 0.1 and 0.2 APKs with code 3. Android package, Link ID and signing certificate match. Android installed 0.3 in place over 0.2 and retained app ID and first-install time. The final installed APK hash matched the local file. No populated guest was present. |
| Guest package | Compiled ARM64 UIKit code, verified Mach-O signature page hashes, bundle identity, IPA layout, icon and URL scheme. The APK contains only AIOS Link as its companion. The fixture checked the real installer inbox, staged bytes, permissions, wake signal, duplicate protection, replacement after a guest reset and refusal of symlinked parents. No guest launched. |
| Calls and SMS | A synthetic guest request reached the Android SIM review dialog. The fixture checked the normalized number, cancelled, verified removal of the request and rejected a replay. The test app had no calling permission. Separately, a sample text command opened Google Dialer and Google Messages. No carrier action was taken. |
| Previews | Tested likely secret, control-character, numeric sender, timestamp and UTF-8 handling. Tested a synthetic packet, denied delivery, NUL reset, buffer clearing and refusal of regular files on the Android preview pipe. No real notifications were read. |
| Clipboard | Verified two-way plain text exchange through simulated guest pipes, marked sensitive clip rejection and disconnect. The iOS paste permission dialog is unverified. |
| Read-only files | Android DocumentsUI granted a local tree. Root and nested browsing, cancellation, approval, exact 92,160-byte copy and disconnection passed. |
| Folder sync | Manual 92,160-byte round trip passed. Automatic transfers of 92,160 and 81,920 bytes in opposite directions passed without tapping Refresh. The destination represents the guest’s file provider. iOS Files has not indexed a real copy in these tests. |
| Networking | Switched emulator Wi-Fi → cellular → Wi-Fi → offline → Wi-Fi. Checked IPv4, DNS and runtime Wi-Fi state at each step. Offline state cleared and Android HTTPS succeeded at all four online steps. The separate Link HTTPS check has not run inside iOS. |
| UI | Checked launcher, Apple Account handoff to Chrome, synthetic FaceTime invitation and clearing, app pins, Wi-Fi, mobile and Bluetooth controls, speaker routing dialog, motion sample and performance preferences. Reviewed light 1080 × 2400, dark 720 × 1720 at 130% font size, and recorded launcher motion. |
| Local text suggestions | The classifier selected the expected action on 15 of 15 held-out examples. These examples are a regression check. Everyday accuracy is unknown. |

[Setup](https://github.com/prabhu1980/AI.OS/blob/v0.3.0-alpha/docs/screens/setup.png) · [Device controls](docs/screens/device.png) · [Motion sample](docs/screens/motion.png) · [Draft using a fictional number](docs/screens/phone.png)

### Release identity

- Package `dev.aios.mobile` · version code 3 · development signature
- APK SHA-256 `37587b9247cb5fc5b5d5ac247590501cb58a2310c7d3385cdb5e7daf1c18e691`
- Signing certificate SHA-256 `fdbbce4ea739e933193d097f34e0ed80b712fda251a6ad63cf70d060dc571453`
- Bundled companion `dev.aios.link` · version 0.3 · build 3
- Embedded IPA SHA-256 `c1b9fc248588e1e4f1d8cbc243551095bca8c5fa8ec70f9d01c43c34687d3437`

## 0.2.0-alpha · 15 December 2026

**Android upgrade and simulated integration tests passed. Physical iOS operation is unverified.** The test environment was the isolated AIOS_API36 x86-64 Android 16 emulator. It can translate the Android package but AIOS rejects it for an iOS boot. No Apple firmware was supplied or downloaded.

| Area | Observed result |
| --- | --- |
| Update | Installed 0.2 over 0.1 without uninstalling. The Android app ID, first-install time and a preselected Responsive preference survived. Reinstalled the final 0.2 APK and matched its SHA-256 against the installed base.apk. No populated iOS filesystem was present. |
| UI | Checked light mode at 1080 × 2400, dark mode at 720 × 1720 with font scale 1.30, animation replay, reduced motion, the Indian flag and heart credit, app pins, sensor snapshots and developer diagnostics. Inspected the animation recording. |
| Phone | A synthetic text command reached Google Dialer and Google Messages through the Android actions. No call was placed and no SMS was sent. Native iOS Shortcut invocation needs an actual guest. |
| Clipboard | The Android fixture exchanged text both ways with synthetic guest pipes, skipped a marked private clip and exercised disconnect. Java tests covered filtering, freshness and duplicate events. The actual iOS paste prompt has not been exercised. |
| Files | A real Android DocumentsUI grant connected a dedicated test folder. The fixture verified 92,160 bytes to Android and 81,920 bytes back to synthetic iOS storage with no refresh action, then disconnected. A separate 92,160-byte manual round trip passed. |
| Rendering | Policy tests covered adaptive, responsive and manual preferences across display rates and thermal states. Hints are requests to Android. No sustained speed, frame rate or battery improvement is claimed. |
| Packaging | Compiled the Android UI, native ARM64 display code and ARM64 Link app. Verified the APK signature, ABI, Link page hashes, URL scheme and icon. The automatic Link installation path is compiled. Installation in a real guest remains unverified. |

### Release identity

- Package `dev.aios.mobile` · version code 2 · development signature
- APK SHA-256 `6296d3ece1961fad897a97735ad53f2d77d7e935c3eaf5eaac9745a662ce6c5c`
- Signing certificate SHA-256 `fdbbce4ea739e933193d097f34e0ed80b712fda251a6ad63cf70d060dc571453`
- Native companion `dev.aios.link` · version 0.2 · build 2

## Previous release · 0.1.0-alpha · 15 December 2026

**Android build and emulator checks passed. Native iOS operation is unverified.** The selected firmware profile is iPhone 14 (iPhone14,7), iOS 27.2.1 build 24B156. The pinned runtime is iDroid v0.8 at 5513f0fb126205b2e983ee9810548dd8be78907d. No Apple firmware was downloaded or included in these tests.

### Checks performed

| Area | Observed result |
| --- | --- |
| Android packaging | PASS on Windows x64, JDK 21, Python 3.11, SDK 36, NDK 28.2.13676358. Android v2 and v3 signature verification passed. Native ARM64 engine, GPU, firmware tools, helper assets and renamed display JNI symbols were present. |
| iOS Link | PASS for compilation, ARM64 Mach-O structure, iOS platform, bundle identifier and SHA-256 signature pages. Two isolated builds produced the same guest executable. Its ad hoc signature is for the guest runtime only. |
| Local logic | PASS for resource policy, transfer limits, folder restrictions, input validation and mailbox replay handling. The intent model passed 15 of 15 held-out synthetic English commands. This does not predict real-world accuracy. |
| User interface | PASS on a dedicated Android 16 x86-64 emulator. Tested the ARM64 requirement screen, share-to-draft flow, phone and text review, app pin and unpin, files screen and performance changes. Inspected light and dark layouts and exercised the message flow at 135% font scale. |
| Calls and SMS | Android displayed the dialer for a synthetic number and opened the Messages composition activity. No call was placed, SMS sent or carrier service tested. |
| Camera and motion | Android listed front and rear emulator streams. Denying the camera permission displayed a retry action. The accelerometer, gyroscope, magnetic field and rotation returned virtual readings. No camera image was captured. |
| Connectivity | Wi-Fi opened the Android internet panel. Bluetooth opened Connected devices. Audio opened the media output dialog. No pair, network change, stream or guest radio operation was tested. |
| Bridge fixture | PASS on Android with simulated guest metadata and named pipes. Tested both clipboard directions, Unicode inbox, late registration, text selection, invalid and duplicate requests, and suspension when the session lost focus. |
| File fixture | PASS through Android Open Document and Create Document. Both directions preserved a 92,160-byte test payload in a synthetic Files container. The real iOS provider has not been tested. |

The emulator's ARM translator initially met a loose ABI check. AIOS now checks for native ARM64 and rejects the translated environment. Android denied creating a hard link during the first file test. Exclusive file creation and cleanup corrected the error. A slow rotation source prompted faster startup sampling and a fallback to the fused rotation vector before the first event.

### Release identity

- Package `dev.aios.mobile` · version code 1 · development signature
- APK SHA-256 `086ee8f7f5a1fc1d8f66773c13ee6382b0e07e5cb2658cad112789f4b899f9e7`
- Signing certificate SHA-256 `fdbbce4ea739e933193d097f34e0ed80b712fda251a6ad63cf70d060dc571453`

## Physical ARM64 acceptance test

Use a spare supported ARM64 phone and firmware authorized for this use. Keep a record of the phone model, Android build, kernel, RAM, available storage, GPU and driver. Avoid publishing identifiers, logs or account details.

1. On a backed-up 0.1 or 0.2 installation, verify user data and guest settings survive an update. Check the existing guest launches without a firmware reinstall and the new Link build appears once. On a fresh device, confirm the setup guide detects the device correctly. Test interrupted setup and recovery before measuring the first and subsequent boots to an interactive Home Screen.
2. Open AIOS Link in iOS. Verify both directions with a Unicode note, then reject a paste, try a long draft and check that stale requests are ignored. Confirm that returning from Android does not restart the session.
3. Verify the number and message body in the system handlers. Confirm cancellation first. Use a consenting test recipient for any live carrier test. Verify opt-in message previews appear only in active Link, disappear on lock and stop after permission removal.
4. Compare checksums after a file round trip. Test duplicate names, interrupted copies, contact import, and a permitted IPA. Never assume a queued install succeeded.
5. Check camera permission recovery, preview, capture, orientation, haptics, headset playback, an LE battery reading, guest HTTPS on Wi-Fi and cellular, lock, background and return. Test the accessibility shortcut and TalkBack on the target phone.
6. Compare adaptive, responsive and manual modes under the same workload. Record boot times, frame pacing, RAM, heat and battery over repeated 30-minute runs before drawing speed or stability conclusions.

The 0.4 results above cover one in-place update and guest launch. TalkBack, VoiceOver, sustained performance and a full file round trip on physical hardware remain unverified. Stock calls and Messages delivery are unavailable. See [BUILD.md](BUILD.md) for reproducible Android tests.
