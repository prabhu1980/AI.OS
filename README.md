<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android.<br>Made in India 🇮🇳 with ❤️ by Purpledrops</p>

**Version 0.2.0-alpha targets one configuration, iOS 27.2.1 on the iPhone 14 profile.** The Android application and the native ARM64 guest client build successfully. Android interactions and simulated guest exchanges have passed tests. **A real iOS boot and end-to-end guest operation have not yet been verified for this fork.**

[Experimental release](https://github.com/prabhu1980/AIOS/releases/tag/v0.2.0-alpha) · [Watch the launcher animation](https://github.com/prabhu1980/AIOS/releases/download/v0.2.0-alpha/AIOS-animation.mp4) · [Test evidence](STATUS.md) · [Build instructions](BUILD.md) · [Developer credits](CREDITS.md)

<p align="center">
  <img src="docs/screens/home.png" width="30%" alt="AIOS launcher on an Android emulator">
  <img src="docs/screens/phone.png" width="30%" alt="Review the phone number and message">
  <img src="docs/screens/sync.png" width="30%" alt="Automatic sharing options">
</p>

These are captures of the Android interface on an Android 16 emulator using an example number and simulated storage. No iOS boot is pictured.

## How it works

AIOS is an independent modification of [iDroid v0.8 by tiann and contributors](https://github.com/tiann/iDroid/tree/v0.8). Their **ikernel** implements the kernel interfaces expected by iOS user-space programs. Those ARM64 programs run in Android-hosted processes. Android retains its kernel, process management, cellular service and radio controllers. The APK includes the compatibility engine and guest tools. It does not include Apple firmware, emulate an Apple CPU or require a paired iPhone.

On a configured phone the launcher opens the existing iOS session directly. The small session menu opens Android Phone, Messages, Apps, Files, Sync or Device. Return from the Android app to continue in the guest. A fresh or unsupported device shows the setup screen. Tap the logo to replay its animation. Android’s reduced-motion setting suppresses the animation.

## What AIOS adds

| Task | How it works |
| --- | --- |
| Calls and messages | AIOS Link opens the Android dialer or SMS composer with the validated number and draft. Android handles the final call or send. The launcher also opens Phone and Messages directly. No guest cellular modem, iMessage, outgoing SMS permission or inbox import. |
| Clipboard | Enable Live Clipboard once on each side. Recent plain text syncs automatically while the iOS Link app is active and AIOS has focus. Return to Link within 60 seconds after copying. Up to 4,087 UTF-8 bytes. The separate inbox accepts one 16 KiB draft and replaces the previous one. |
| Files | Give AIOS one local Android folder and it copies new files both ways while the app is in use. Subsequent edits get versioned copies. No automatic deletion. Manual file and vCard transfers are available in Files. |
| Apps and text | Search Android launcher apps, pin up to eight, install permitted unencrypted IPA or TIPA packages and share selected text to AIOS. A small offline Naive Bayes classifier suggests an action. Try “Text +12025550142 Running late”. |
| Network, sound and appearance | The runtime follows Android networking, media routing and volume. Language, region, clock format, appearance and accessibility preferences are reconciled at boot. The panel follows phone brightness by default. Wi-Fi, Bluetooth and audio actions go to Android controls. Bluetooth pairing stays with Android. |
| Hardware | Camera permission and lens checks, motion readings with a startup fallback for rotation, haptic test, battery and session diagnostics. |
| Performance | Adaptive considers RAM, heat and Battery Saver. Responsive prefers 2× rendering and requests low-latency display and touch handling on compatible devices. Changing 3× to 2× reduces the pixel count by 56% at equal logical width. Actual speed depends on hardware. Developer options diagnostics are read-only. The optional accessibility button opens Sync. |

### Comparison and attribution

[iDroid](https://github.com/tiann/iDroid/releases/tag/v0.8) supplies the native compatibility kernel, firmware preparation, GPU integration, guest panel, device links, installer and original clipboard transport. AIOS builds on that work with the workflows above. The graphics integration depends on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).

[Alper Samur's ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) is an independent reference with multiple guest versions and optional rooted operation. AIOS focuses on one non-root phone profile and direct handoffs to Android. No ASoftware code is included. There is no comparative speed or compatibility benchmark yet.

## Updating from 0.1.0-alpha

[Download the 0.2.0-alpha ARM64 APK](https://github.com/prabhu1980/AIOS/releases/download/v0.2.0-alpha/AIOS-v0.2.0-alpha-arm64.apk) from the official release. Back up important data, shut down iOS and install over the existing AIOS app. **Choose Update. Do not uninstall or clear storage.** If Android reports a signature conflict, stop and check the package and signer against [STATUS.md](STATUS.md). Locally signed forks may use a different certificate.

The update keeps the Android package and guest storage path. The Android installation and saved preferences survived the emulator upgrade. A populated iOS installation has not been tested on a physical phone. AIOS Link 0.2 is queued once after the guest reports Home ready. This step updates the companion, not the installed iOS version. If it is missing, use **Apps → Install or update AIOS Link**.

## Try the alpha

1. Use a spare ARM64 Android phone with LSE atomics, preferably 8 GB RAM or more and 50 GB free for setup. The engine checks kernel features and GPU support. See [upstream compatibility notes](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md). Do not run two copies of the engine at once.
2. Obtain the APK from the release and verify its SHA-256 against the release checksums. This is a development-signed test build. Open AIOS and check the requirements. The console and Android-side features can be tested independently.
3. **Check your rights before using firmware.** Apple's [software licence agreements](https://www.apple.com/legal/sla/) govern Apple software and may restrict use to Apple-branded hardware. AIOS grants no permission to run it. Only proceed with material you are authorized to use. No firmware is supplied with this project.
4. For an authorized configuration, follow the device-specific setup guide. It checks memory, storage, background processes and graphics. Use the appropriate local IPSW or the guide's separate download. Review any system-wide changes before accepting them.
5. In the session menu open **Sync → Live Clipboard**. Open **AIOS Link** in the guest, enable Live Clipboard once and accept any iOS paste prompts. For manual clipboard tools only, the original iDroid Assistant is available under Apps.
6. In iOS Files, initialize **On My iPhone** if needed. Under **Files → Set up folder sync**, grant access to a dedicated empty local folder or one named AIOS. Everything eligible in this folder can reach the guest. **Disconnect folder** stops sync. See [integration details](INTEGRATION.md) for size and conflict limits.
7. An iOS Shortcut can use the Open URLs action to prepare a call with `aioslink://call?number=%2B12025550178` or an SMS with `aioslink://sms?number=%2B12025550178&body=Hello`. Android opens the corresponding system app. Verify the recipient before confirming.

## Privacy and limits

The guest and the Android host process share the AIOS app sandbox. **Use trusted packages and test data.** Keep passwords, financial apps, private account credentials and confidential material out of this experimental environment. Android SMS, call logs and contacts are not bulk imported. The accessibility service is optional. Automatic clipboard exchange stops when the session loses focus. It skips Android-marked sensitive clips, likely passwords and verification codes, stale events and simultaneous edits. Filtering is best effort. iOS does not label every sensitive item. Disable Live Clipboard before handling secrets. Automatic clipboard payloads travel through local pipes.

The Link request file can retain the latest draft or target until another request replaces it. The Android side remembers up to 256 request identifiers to reject repeats. File copies remain until you remove them. Review logs before sharing them. App installation does not unlock encrypted App Store software, Apple services or hardware entitlements.

GPL-3.0-or-later, subject to individual component notices. See [LICENSE](LICENSE) and [CREDITS.md](CREDITS.md). This project has no affiliation with Apple, Google or the upstream developers.
