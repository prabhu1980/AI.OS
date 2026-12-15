<p align="center"><img src="res/drawable-nodpi/aios.png" width="112" alt="AIOS ribbon mark"></p>
<h1 align="center">AIOS</h1>
<p align="center">An experimental iOS environment for ARM64 Android with a two-way bridge.</p>

**Version 0.1.0-alpha targets one configuration, iOS 27.2.1 on the iPhone 14 profile.** The Android application and the native ARM64 guest client build successfully. Android interactions and simulated guest exchanges have passed tests. **A real iOS boot and end-to-end guest operation have not yet been verified for this fork.**

[Experimental release](https://github.com/prabhu1980/AIOS/releases/tag/v0.1.0-alpha) · [Test evidence](STATUS.md) · [Build instructions](BUILD.md) · [Developer credits](CREDITS.md)

<p align="center">
  <img src="docs/screens/bridge.png" width="30%" alt="A local suggestion to make a message draft">
  <img src="docs/screens/phone.png" width="30%" alt="Review the phone number and message">
  <img src="docs/screens/motion.png" width="30%" alt="Camera streams and motion sensor checks">
</p>

These are captures of the Android interface on an Android 16 emulator using an example number and virtual sensors. No iOS boot is pictured.

## How it works

AIOS is an independent modification of [iDroid v0.8 by tiann and contributors](https://github.com/tiann/iDroid/tree/v0.8). Their **ikernel** implements the kernel interfaces expected by iOS user-space programs. Those ARM64 programs run in Android-hosted processes. Android retains its kernel, process management, cellular service and radio controllers. The APK includes the compatibility engine and guest tools. It does not include Apple firmware, emulate an Apple CPU or require a paired iPhone.

The design keeps Android available while iOS is running. Open **AIOS Link** inside iOS to prepare a phone call, SMS or note, request an Android app, or switch to device controls. The foreground bridge validates a short-lived request and opens a review screen. Your Android apps handle calls, messages and sharing.

## What AIOS adds

| Task | AIOS implementation |
| --- | --- |
| Start in one system and finish in the other | Native UIKit Link app, foreground request handling, duplicate rejection, Android share and text-selection targets, and a return path from the in-session menu. |
| Review a call or message | Editable number and body, contact picker, recipient preview, then Android's dialer or Messages. No direct calls, automatic SMS, inbox reading, iMessage integration or guest SIM. |
| Move text | User-triggered clipboard transfers via the original iDroid Assistant, with a 4,087 UTF-8 byte limit. The independent Link inbox carries one draft of up to 16 KiB. A new draft replaces an unread one. |
| Move files | Android's document picker and an AIOS folder under On My iPhone. Import up to 32 items, 512 MiB each, or export one at a time. Export a selected contact as a name-and-number vCard. |
| Act on text locally | A small multinomial Naive Bayes classifier trained on bundled English commands suggests actions. Strict parsing checks destinations. Try “Text +12025550142 Running late”. Ambiguous input falls back to sharing. No cloud model or subscription. |
| Reach apps and controls | Search Android launcher apps, pin up to eight, and install permitted, unencrypted IPA or TIPA packages in iOS. The optional Android accessibility button opens the bridge without screen reading or gesture injection. |
| Tune rendering | Adaptive mode considers available RAM, heat and Battery Saver at boot. Responsive requests 2× scaling, which draws 56% fewer pixels than 3× at equal logical width. Manual respects the engine settings. This is a pixel-count calculation, not a measured speedup. |
| Use the phone's hardware | Camera permission and lens checks, real motion readings with a startup fallback for rotation, haptic test, battery and session diagnostics. Android manages Wi-Fi, Bluetooth pairing and media output. Direct guest Bluetooth radio access is not implemented. |

### Comparison and attribution

[iDroid](https://github.com/tiann/iDroid/releases/tag/v0.8) supplies the native compatibility kernel, firmware preparation, GPU integration, guest panel, device links, installer and original clipboard transport. AIOS builds on that work with the workflows above. The graphics integration depends on [reims-vgpu](https://github.com/steelbrain/reims-vgpu) and [metal2vulkan](https://github.com/steelbrain/metal2vulkan).

[Alper Samur's ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) is an independent reference with multiple guest versions and optional rooted operation. AIOS focuses on one non-root phone profile and reviewed handoffs to the existing Android system. No ASoftware code is included. There is no comparative speed or compatibility benchmark yet.

## Try the alpha

1. Use a spare ARM64 Android phone with LSE atomics, preferably 8 GB RAM or more and 50 GB free for setup. The engine checks kernel features and GPU support. See [upstream compatibility notes](https://github.com/tiann/iDroid/blob/v0.8/KNOWN-ISSUES.md). Do not run two copies of the engine at once.
2. Obtain the APK from the release and verify its SHA-256 against the release checksums. This is a development-signed test build. Open AIOS and check the requirements. The console and Android-side features can be tested independently.
3. **Check your rights before using firmware.** Apple's [software licence agreements](https://www.apple.com/legal/sla/) govern Apple software and may restrict use to Apple-branded hardware. AIOS grants no permission to run it. Only proceed with material you are authorized to use. No firmware is supplied with this project.
4. For an authorized configuration, follow the device-specific setup guide. It checks memory, storage, background processes and graphics. Use the appropriate local IPSW or the guide's separate download. Review any system-wide changes before accepting them.
5. After iOS reaches Home, open the floating quick menu, then **AIOS Bridge → Set up sharing**. Install **AIOS Link** for requests and the text inbox, and **iDroid Assistant** for the clipboard. Open both in iOS. The guest can run without these optional helpers.
6. For files, open **Files → On My iPhone**, create a folder to initialize local storage if needed, then refresh **Shared files** in Android. Keep transfers in the foreground and check that a copy finished before opening it.

## Privacy and limits

The guest and the Android host process share the AIOS app sandbox. **Use trusted packages and test data.** Keep passwords, financial apps, private account credentials and confidential material out of this experimental environment. Android SMS, call logs and contacts are not bulk imported. The accessibility service is optional. The clipboard is never polled in the background.

The Link request file can retain the latest draft or target until another request replaces it. The Android side remembers up to 256 request identifiers to reject repeats. File copies remain until you remove them. Review logs before sharing them. App installation does not unlock encrypted App Store software, Apple services or hardware entitlements.

GPL-3.0-or-later, subject to individual component notices. See [LICENSE](LICENSE) and [CREDITS.md](CREDITS.md). This project has no affiliation with Apple, Google or the upstream developers.
