# AIOS • product and engineering plan, 14 December 2026

## Local services • 16 December 2026

Restore Game Center on demand and list the experimental camera nodes. Do not mint an APNs token, a StoreKit receipt, an iMessage registration, an iCloud account, or a Face ID match. Those still require Apple's servers or the Secure Enclave. A fresh Android location fix is already published for the guest location daemon. See [EMULATION.md](EMULATION.md).

## Virtual line • 16 December 2026

The non-cellular CommCenter job was why the guest never opened QMUX. Keep a baseband marker, answer DMS, UIM, NAS and Voice locally, and let one simulated call change state. Do not open the Android dialer from that dial, and do not describe the conversation state as audio or as a carrier call. Apple Account jobs already start on demand. Do not invent ADI provisioning or a Secure Enclave attestation. The limits are listed in [EMULATION.md](EMULATION.md).

## 0.5 amendment • 15 December 2026

Use one iPhone 14 guest. Test a cold boot with a disposable data volume before upgrading a populated device. Retain native Apple UI, foreground-only sharing and the existing user’s opt-in choices.

| Area | Implemented in 0.5 | What proves it works |
| --- | --- | --- |
| Account | Restore 14 account jobs and imagent on demand when present in the original cache. Report service counts after cold boot. | Verify that native Settings advances and Apple accepts a system account on supported hardware. A responsive form alone is insufficient. Apple device identity remains unresolved. |
| Siri | Restore four speech jobs and send one bounded side-button hold through the iOS input channel. | Verify that iOS shows Siri, receives microphone audio and returns a spoken answer. Check volume, focus and disconnect cancellation. |
| Cellular | Two CommCenter PCI interfaces, QMI service discovery and a read-only Android packet-data query. | Observe a real guest opening both channels, requesting service and reporting the right state during a network handover. The 0.4 call and SMS criteria below still apply. |
| Apple Intelligence and Watch | Keep unsupported features accurately identified in Compatibility. | A supported platform must load Apple’s models. The guest needs a real Bluetooth controller and companion services to pair a watch. |

## 0.4.1 amendment • 15 December 2026

Only Apple's own Setup Assistant and an authenticated system account meet the sign-in requirement. Opening a form or a website does not demonstrate activation. Preserve existing guest data. The 0.4.1 runtime marks setup complete and omits the account services. Until those dependencies are available, host setup covers connectivity, storage, firmware and launch. Do not collect credentials, substitute a web account flow or reset the guest to retry.

## 0.4 amendment • 15 December 2026

**Priority one is a call originating in Apple Phone and new opt-in carrier SMS arriving in Apple Messages.** The transport must work with the Link window closed. A keypad overlay, reading a screen, switching dialers and writing directly into a conversation database do not meet this requirement.

| Test | Evidence from 0.4 | What counts as success |
| --- | --- | --- |
| Start the existing iOS environment after an Android update | Booted from the 0.2 installation on a physical ARM64 phone and opened Phone and Link. | Keep this working across updates without a guest reset. |
| Discover a cellular device | The kernel exposes QMUX channels. The guest did not connect. Its current configuration omits the baseband and telephony services. | Apple’s cellular service starts, finds the controller, opens a channel and completes SIM and network registration. Exercise this on an isolated guest before changing a populated one. |
| Dial from Apple Phone | Synthetic VOICE requests reach the review handler. The real Call button produced no connection. | Observe a guest request, a single authorized Android call and matching ringing, connected, cancelled and ended states, including audio. |
| Receive SMS in Apple Messages | The packet tests passed. No guest subscription or real delivery. | With consent, verify a new carrier SMS appears once in the right conversation, including multipart text. Verify no forwarding while locked, backgrounded or opted out. |
| Use the same files and connections | Link read Android Wi-Fi status on the phone and its own HTTPS check passed. Android fixture checks cover simulated guest storage and route changes. | Confirm the same round trip from the physical guest, including a route change, revocation and offline recovery. |

[Device results](STATUS.md) · [Implementation and limits](INTEGRATION.md)

## 0.3 amendment • 15 December 2026

The first customer test is a round trip. Save a file on Android, edit a copy in an iOS app and recover the result on Android without email, a cloud account or a second device. A second test starts with a phone number already inside iOS. Complete a call or prepare a text through the Android SIM without typing the number again.

| Priority | What a tester should be able to do | Evidence needed |
| --- | --- | --- |
| 1 | Update one app and open AIOS Link in the existing iOS environment. | Keep Android and guest files, submit one guest package after Home, open the native app and receive a fresh reply. Repeat after a slow boot and guest reset. |
| 2 | Open a single approved folder in Link, browse subfolders, copy a file and work offline. Use a separate sync folder to return edits. | Compare bytes after opening and editing in a real iOS app. Revoke access and verify that no more files cross. |
| 3 | Select an iOS contact, review the exact number, place a SIM call or create an SMS draft. Receive an optional preview in Link. | Check denial, cancellation, lock and app switching. Verify a live call and message with consenting participants on a test SIM. |
| 4 | Switch from Wi-Fi to mobile data while in iOS, test internet from Link and use an Android headset. | Verify a guest HTTPS request on each route, no stale route offline and audio playback on a physical accessory. |
| 5 | Keep setup short and performance predictable. | Measure time to Home, input delay, dropped frames, memory pressure and heat on the selected ARM64 profile. |

The [support matrix](COMPATIBILITY.md) records technical gaps. Only put controls in Link that initiate a real operation. Do not imitate Apple sign-in, cellular service or successful radio pairing. Keep the Android setup and permissions separate from daily guest tasks.

## 0.2 amendment • 15 December 2026

Preserve AIOS 0.1 installs and open the existing guest. Replace manual transfers in the normal flow with consented foreground clipboard and folder sync. Send phone, SMS and device requests directly to Android’s corresponding controls. Include a common launcher and boot animation, an accessible Purpledrops credit and an automatic guest companion update. Use foreground rendering and thermal APIs for performance. Keep developer checks read-only and the accessibility shortcut optional. Verify the update, registration, live transfer, visual states and final public assets separately. See [integration details](INTEGRATION.md) and [test evidence](STATUS.md).

## Original request ledger and decisions

1. Study iDroid and ASoftware first. Build a public, open-source Android application with a real iOS runtime, original interface, AI and cross-system actions.
2. Native ARM64 execution inside one Android app is the product. No iPhone, secondary app, server, PC, root or remote display should be required in use. Android remains the host. The guest must continue to work when the optional bridge is off.
3. Make shared text and app actions easy to reach, including accessibility. “Memory” means prioritize working RAM and performance only. Do not copy the phone's private files or read other apps' screens.
4. Target flagship phones now. Defer real-device qualification. Publish the source publicly under prabhu1980/AIOS.

## Study and design choice

| Reference | Evidence and implications |
| --- | --- |
| [iDroid v0.8](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d) | Native ARM64 user space on a replacement kernel, Linux processes under Android, Metal to Vulkan or CPU, setup and IPA handling. Its helper has a confirmed clipboard transport with a 4,087-byte text limit. Reuse this GPL-3.0-or-later runtime in-process and preserve its notices. Replace Android identity, art and boot mark as required by [trademark terms](https://github.com/tiann/iDroid/blob/v0.8/TRADEMARKS.md). |
| [ASoftware iOS](https://github.com/alpersamur3/asoft-ios-android) and [changes](https://github.com/alpersamur3/asoft-ios-android/releases) | Guest versions and GPU support differ. Certain cellular features depend on rooted takeover. Keep Android and its phone stack available throughout. No claim of performance superiority without matched device trials. |
| [Android memory management](https://developer.android.com/topic/performance/memory-management) | Android reclaims processes under pressure. Never promise all physical RAM or preallocate it. Reduce render targets when constrained, respect battery saver and thermal limits. |
| [Accessibility button](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo) and [intents](https://developer.android.com/guide/components/intents-common) | Offer opt-in one-touch access without window content, gesture injection, key logging, automatic calls or SMS. Keep personal actions under user review. |

## Work sequence and acceptance

Outcome for 0.1 is an installable experimental build and reproducible source. Each row maps capability to component, work package, executable change and an observable check.

| ID | Capability / component | Work and observable check |
| --- | --- | --- |
| R1 | Native execution / runtime | Pin v0.8 source and release hashes. Compile the Android layer and renamed JNI display library, package matched arm64 engine, GPU, audio, camera and guest tools. Inspect ABI, signing and assets. No Apple firmware in source or APK. |
| R2 | Independent session / console | One launch or resume action, setup and compatibility checks, local IPSW or explicit firmware acquisition, recovery and runtime settings. Gate unsupported CPUs without a fake boot. Preserve upstream Home, app switching, sound, sensors and picture-in-picture. |
| B1 | Data / clipboard | Use the actual guest helper in both directions. Allow reviewed Android shares, selected text, paste and typed drafts. Respect byte limits, setup, focus, cancellation, timeout and guest permission. Never poll a background clipboard. |
| B2 | Communication / Android actions | Route selected numbers, links, email and editable SMS to system handlers, return via guest quick controls. Include Android sharing and user-selected unencrypted IPA/TIPA import. No reading private histories, direct SIM access, iMessage promises or automatic sends. |
| B3 | Accessible access / Android | Optional accessibility button to open the bridge without capturing content. Support normal launcher, selection and sharing paths with the service disabled. |
| I1 | AI / offline assistance | Provide real local classification of user-selected text to suggest useful actions. Show the recommendation before handoff. Evaluate on held-out examples, keep drafts local and retain manual controls. |
| P1 | Smoothness / resource policy | Read live available and total RAM, storage, battery saver and thermal state. Offer adaptive, responsive and manual choices with actual hooks into display configuration. Measure policy outcomes separately from speed on hardware. |
| U1 | Interface / journeys | Original AIOS launcher, coherent console, accessible text actions, live readiness, dark and light, large text, navigation and empty/error states. Test launch, share-to-draft and performance changes on an isolated emulator. |
| D1 | Delivery / reproducibility | Public source, GPL notices and build instructions, automated checks and status. Keep credentials, firmware, personal data, signing keys and generated binaries out of git. Verify remote commit and visibility. |

Assembly order is R1 → R2, B1 → B2 + I1, R2 → P1, then B3 + U1 integrate all three journeys → D1. The build must fail closed on upstream drift. Regenerate derived files on each build. Preferences must survive restart. Do not retry consequential actions.

## Qualification and next releases

1. Check deterministic policy, AI and input handling locally, compile Java/JNI, inspect the signed APK, and check for private files.
2. Exercise automated Android UI flows and denied/unsupported paths. Verify each exchange on the test phone, including Unicode, interruption, rejected paste, oversized text, clipboard round trips, calls, SMS and a user-owned test app. Android emulator results cannot validate an iOS boot.
3. Compare against the two references on identical hardware and software where possible. Record cold/warm boot to interactive Home, median and p95 frame times, dropped frames, guest memory and Android free memory, battery drain and thermal state over 30 minutes. Repeat each run at least three times before claiming a win.

## Scope amendment

See [the second study and amended requirements](INTEGRATION.md) for the additional implementation and device checks. Full modem access, App Store DRM and Apple account services are not claimed. See [Apple software agreements](https://www.apple.com/legal/sla/) before using any firmware. Use only materials you have permission to run.
