# AIOS credits and provenance

**Made by Purpledrops from heaven**

**The native runtime is the work of [tiann and the iDroid contributors](https://github.com/tiann/iDroid/graphs/contributors).** AIOS is an independent modified build based on [iDroid v0.8](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). The original team built ikernel, the iOS compatibility work, firmware preparation, installation, Android panel, display, input, sensors, camera, audio, networking, clipboard transport and many other components. They did not develop or endorse AIOS.

The graphics stack incorporates work from [steelbrain and reims-vgpu contributors](https://github.com/steelbrain/reims-vgpu), [metal2vulkan](https://github.com/steelbrain/metal2vulkan), [Mesa](https://www.mesa3d.org/) and their upstream dependencies. Thanks also to the developers of [go-apfs](https://github.com/blacktop/go-apfs), [lzfse-cgo](https://github.com/blacktop/lzfse-cgo), [go-plist](https://github.com/blacktop/go-plist), Go and the other projects credited by the runtime. The build retains the upstream APK's LICENSE and NOTICES.txt assets. See [the upstream build guide](https://github.com/tiann/iDroid/blob/v0.8/docs/building.md) and [graphics source and patches](https://github.com/tiann/iDroid/tree/v0.8/gpu).

[Alper Samur and the ASoftware contributors](https://github.com/alpersamur3/asoft-ios-android) provided a valuable independent reference for the comparison. No ASoftware code or assets are included.

Copyright © 2026 the iDroid authors. Their [commit history](https://github.com/tiann/iDroid/commits/v0.8/) records individual authorship. The [pinned graphics sources](https://github.com/tiann/iDroid/blob/v0.8/gpu/sources.lock) also include [bylaws and libadrenotools contributors](https://github.com/bylaws/libadrenotools). The AEA component from [blacktop](https://github.com/tiann/iDroid/tree/v0.8/tools/fwprep/aea) retains its MIT licence.

## Changes by the AIOS project, 14–16 December 2026

The virtual line keeps a baseband marker so cellular CommCenter can load, adds `AppleIPAppender` beside the QMUX interfaces, and answers DMS, UIM, NAS and Voice with a simulated call. The null IMEI, the test network and the call state are labeled as simulated. No ADI provisioning or Secure Enclave attestation is invented. Apple Account sign-in still stops on those missing proofs.

The hardware layer reads coarse Android facts for radio, sensors, location presence, camera, audio devices, Wi-Fi, Bluetooth, NFC, vibration, biometrics, battery, and display. It does not invent an APNs token, a StoreKit receipt, Game Center sign-in, iCloud sync, or a Secure Enclave match. Made by Purpledrops from heaven.

A fresh Android location fix is written beside the guest root for `/usr/libexec/idroid-location`. The daemon is adapted from iDroid's location client and asks Core Location to simulate the fix. The ad-hoc signature does not include `com.apple.locationd.simulation`, so `locationd` may refuse it. No coordinates are logged.

Game Center's `gamed` and `gamepolicyd` are restored on demand, and the iPhone registry includes the upstream experimental camera nodes. Neither signs in to Apple nor claims a verified photo.

## Changes by the AIOS project, 14–15 December 2026

Version 0.5 builds the firmware preparation tool from iDroid v0.8 with the two launchd files from [raccoonclub’s Apple Account contribution, merged by tiann](https://github.com/tiann/iDroid/pull/1627). AIOS adds its own on-demand speech and telephony profile, side-button input through iDroid’s HID channel, Android cellular data checks and synchronous QMUX interfaces. Thanks to [the OneiOS team](https://github.com/akshaynexus/OneiOS/blob/5af86cb168bba558d92092a32f4f5e7e459336e1/runtime/ikernel/src/baseband.rs) for the public IOKit interface descriptions and [libqmi contributors](https://github.com/linux-mobile-broadband/libqmi/tree/1.36.0/data) for the control and network service formats. These changes cannot establish Apple device identity or guarantee sign-in.

Version 0.4 rebuilds tiann and contributors’ iDroid kernel with an AIOS QMUX character-device transport. Thanks to [akshaynexus and the OneiOS contributors](https://github.com/akshaynexus/OneiOS/blob/5af86cb168bba558d92092a32f4f5e7e459336e1/runtime/ikernel/src/baseband.rs) for documenting the guest interface, [ASoftware](https://github.com/alpersamur3/asoft-hosted) for its cellular work, and the [libqmi authors](https://github.com/linux-mobile-broadband/libqmi/tree/1.36.0/data) for the CTL, VOICE and WMS wire descriptions. The AIOS adapter uses its own implementation and iDroid’s existing local socket pattern. It has no direct access to a physical baseband. It does not include the other projects’ cellular drivers.

The build uses a verified source revision and corresponding release components. It replaces the Android identity, launcher art, boot presentation, first entry point and update destination. It adds an ARM64 iOS Link app, reviewed guest requests, two-way file and draft exchange, an optional accessibility shortcut, phone and message composition, local intent classification, device controls and an adaptive display policy. GuestClipboard.java is adapted directly from the upstream Android implementation. The AIOS hybrid mark was created for Purpledrops with OpenAI image generation. The animated lighting and tricolour signature are native Android artwork. The [Indian flag](https://static2.india.gov.in/npiprod/uploads/Jhanda_H_10102016_8cbedb2796.pdf) has a 3:2 ratio and 24-spoke Ashoka Chakra.

The flag in AIOS Link and this documentation uses the [Flag of India artwork on Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Flag_of_India.svg), rendered at 330 × 220 pixels. AIOS Link embeds it locally for offline use.

Android is a trademark of Google LLC. The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/). See [Android brand guidance](https://developer.android.com/distribute/marketing-tools/brand-guidelines).

Version 0.2 adds automatic foreground clipboard exchange with AIOS Link, paired folder sync, direct system app handoffs, a redesigned launcher and live display adjustments. The Android update retains the package identity and existing guest location.

Version 0.3 bundles only the AIOS Link guest client. It adds the native contact picker, reviewed Android SIM calling, optional live previews, read-only folder browsing, connection status and diagnostics, Bluetooth audio selection and accessory battery checks. Changes to the original network links refresh route and DNS state on handoff. Existing third-party apps are left in place. AIOS does not claim authorship of the upstream installation, clipboard or network machinery.

The motion driver changes add a startup fallback to the Android fused rotation vector. The install flow now asks for confirmation, and the device check rejects x86 translation. The build scripts, guest code, user interface, automated checks and documentation were developed for prabhu1980 with OpenAI Codex.

AIOS changes are licensed under GPL-3.0-or-later. See [LICENSE](LICENSE), the individual upstream notices and [trademark terms](https://github.com/tiann/iDroid/blob/v0.8/TRADEMARKS.md). Apple, iOS and iPhone belong to Apple Inc. Android belongs to Google LLC. No Apple firmware is distributed, and neither Apple nor Google endorses this project. AIOS grants no rights to run Apple software.
