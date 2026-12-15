# AIOS status

## 0.1.0-alpha · 15 December 2026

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

### Next acceptance test

Use a spare supported ARM64 phone and firmware authorized for this use. Keep a record of the phone model, Android build, kernel, RAM, available storage, GPU and driver. Avoid publishing identifiers, logs or account details.

1. Confirm the setup guide detects the device correctly. Test interrupted setup and recovery before measuring the first and subsequent boots to an interactive Home Screen.
2. Open AIOS Link in iOS. Verify both directions with a Unicode note, then reject a paste, try a long draft and check that stale requests are ignored. Confirm that returning from Android does not restart the session.
3. Verify the number and message body in the system handlers. Confirm cancellation first. Use a consenting test recipient for any live carrier test.
4. Compare checksums after a file round trip. Test duplicate names, interrupted copies, contact import, and a permitted IPA. Never assume a queued install succeeded.
5. Check camera permission recovery, preview, capture, orientation, haptics, headset output, Wi-Fi changes, lock, background and return. Test the accessibility shortcut and TalkBack on the target phone.
6. Compare adaptive, responsive and manual modes under the same workload. Record boot times, frame pacing, RAM, heat and battery over repeated 30-minute runs before drawing speed or stability conclusions.

Physical-device testing, TalkBack, VoiceOver, live guest calls and messages, Apple services and sustained performance remain unverified. See [BUILD.md](BUILD.md) for reproducible Android tests.
