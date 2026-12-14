# AIOS study amendment • 0.1 scope

The second source review changes the build. The original plan remains in history. This amendment controls the implementation and the acceptance record controls any claims.

| Journey | Existing in pinned runtime | AIOS change in this build | Evidence required on hardware |
| --- | --- | --- | --- |
| Stay in iOS | ARM64 engine, guest app installer and floating navigation | Build a native AIOS Link guest app and a session-scoped host transport. Enable direct boot after setup and an in-session return to controls. | Launch Link from Home and return after Android actions without reboot. |
| Phone & messages | No guest cellular modem | Dial and SMS forms on both sides, phone contact picker, explicit validation and Android system confirmation. | Inspect correct number and body, cancel safely, complete a test call and SMS with consent. |
| Files & people | Installer accepts packages | Two-way Files folder, Android document picker, selected contact vCard, text inbox, guest-to-host requests and clipboard helper. | Transfer a photo, PDF, long UTF-8 note and contact. Compare bytes. Never touch unrelated data. |
| Apps & AI | iOS IPA handling | Android app launch and pinning, iOS app installation, local intent recommendations and message editing. | Open a pinned app from the session, check action destinations on both platforms. |
| Hardware | Camera2, torch, motion, battery, haptics, touch, display and GPU links | Permission-aware camera controls, live host sensor checks, accessible quick access and bounded render policy. | Confirm preview, front/back, capture, denied access, resume, rotations, sensor units, sound, vibration and thermal recovery. |
| Connectivity | Wi-Fi link, Android outbound networking, media playback | Review network and audio routes, change Wi-Fi and Bluetooth pairing/output using the Android controllers, return to session. | Change access points and audio route during playback. Bluetooth radio passthrough is a separate capability. |

Integration priorities are native iOS execution, consented exchange, low-friction return, and independent use with the bridge disabled. The host retains ownership of its modem, kernel, RAM and radio controllers. Do not equate a visible control with an operational driver. Show unavailable and unverified functions explicitly. No bulk private-data transfer, account impersonation, bypassing firmware terms, or fake hardware status. Test hardware on a separate authorized device as directed. The target is successful handoff in both directions, not a claim of universal device compatibility.
