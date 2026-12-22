# What AIOS emulates

Made by Purpledrops from heaven. This note is the boundary between a simulated answer and a real service. A passing response here means an iOS client can keep going. It does not mean a carrier, Apple, or a piece of silicon accepted anything.

The published [0.5.0-alpha APK](https://github.com/prabhu1980/AI.OS/releases/tag/v0.5.0-alpha) does not contain these changes. They are in this source tree. No physical phone has booted them.

## Telephony

iDroid's firmware preparation removes the device-tree `baseband` node. Launchd then starts CommCenter's non-cellular job, which never opens a modem. That is why 0.4 logged a listening QMUX socket and still saw no guest connection. The virtual modem also answered every dial with failure, and it never offered the device-management or SIM services CommCenter asks for while it decides the modem is online.

This tree changes three layers:

| Layer | What it does | What it does not do |
| --- | --- | --- |
| Device tree | Replaces Apple's baseband node with a marker named `baseband`, compatible `AIOS,virtual-baseband`, boot stage 3. Cellular CommCenter is allowed to load. | No baseband firmware, no eUICC, no carrier personality. BBUpdater has nothing to personalize. |
| Kernel | Registers `AppleBasebandPCIControl`, two QMUX interfaces and `AppleIPAppender` for CommCenter only. The control node reports boot stage 3. The appender can be opened. Its offload selectors stay unsupported. | No RF, no Apple modem firmware, no packet accelerator. Asynchronous IOKit and out-of-line buffers are still unsupported. |
| QMI host | Answers control, DMS, NAS, WMS, Voice and UIM on the existing app-private sockets. | Does not talk to Android's radio HAL and does not place a call. |

The simulated line reports:

- Operating mode online, and a UIM that has finished initialization.
- IMEI `000000000000000`, the null identity from 3GPP TS 23.003. It is not a handset and not the Android device.
- One present card, PIN disabled, a USIM application with the published 3GPP AID and no secrets.
- Voice registered on ITU test network MCC 001, MNC 01, name `AIOS`. The signal value is a fixed −75 dBm. It is not a measurement.
- Packet attachment only when Android actually has connected cellular data. Otherwise packet service stays detached.
- One mobile-originated call. Dial returns a call id. Indications then say originating, alerting and conversation. End call finishes it. A second call fails while the first is up.

**There is no audio path and no PSTN leg.** The simulated conversation state means the state machine advanced. It does not mean anyone can hear you. Dialing from Apple Phone does not open the Android dialer. A real call is still the separate AIOS Link action, which asks you to confirm the number on Android.

Incoming carrier SMS is unchanged: it still needs an explicit opt-in, a subscribed WMS client, and a focused unlocked session. The virtual line does not create a message history.

## Apple Account

On a device running the upstream account-service restore, `akd`, `appleaccountd`, `apsd`, `cloudd` and the other restored jobs do start. Settings gets past a silent Continue button. Sign-in then stops inside `akd` for reasons that are not missing launchd labels:

- `ADIGetIDMSRouting` fails (`-45059`). There is no ADI provisioning Apple's identity servers will accept.
- `SecKeyCreateRandomKey` fails (`-26276`). The guest has no Secure Enclave, so it cannot mint a key Apple will attest.
- Local authentication context cannot be externalized. There is no SEP-backed biometric or passcode domain.
- `fairplayd` stays disabled on purpose. A client that waits on `com.apple.fairplayd.versioned` blocks `locationd`, and with it Settings and Shortcuts. A software FairPlay service that answers the wrong selectors makes `fairplayd` exit and respawn. Neither is an account.

AIOS 0.5 already restores the 14 account jobs and `imagent` (the process that publishes `com.apple.hsa-authentication-server`) on demand. This tree does not add a fake Apple ID session, a fake ADI cache, or a fake device attestation. Those would let an app believe it was signed in when Apple had rejected the device.

Leave Apple Account fields blank. iCloud, App Store downloads, iMessage and Find My stay unavailable for the same reason.

## Other services that already exist, and the ones that still cannot

| Area | State in this tree |
| --- | --- |
| Motion and orientation | iDroid already publishes accelerometer, gyro, compass, device-motion and orientation services, filled from the phone's sensors. |
| Camera | The iPhone registry now includes iDroid's experimental camera and preview-scaler nodes. `FirmwareLoaded` means the shim is listed. It does not mean a photo was captured. Capture still uses the packaged driver and Android's camera permission, and no guest photo has been verified. |
| Audio | The upstream audio driver is packaged. Routing a simulated voice call into it is not implemented. Media playback is a separate path. |
| Bluetooth | `bluetoothd` is kept idle because the guest has no controller. Turning that check off without a controller makes the daemon spin. Link can still open Android pairing, pick a media output and read one LE battery value. |
| Location | A fresh Android fix, or a lab fix from the Hardware screen, is published for `/usr/libexec/idroid-location`. That daemon asks Core Location to simulate it. `locationd` may reject the ad-hoc client, and Apple's location servers are not contacted. |
| Push | `apsd` may start on demand. Apple will not issue a device token without the attestation above, so app push does not arrive. |
| Game Center | `gamed` and `gamepolicyd` are restored on demand, so a game's XPC lookup can start them. They cannot sign in, submit a score, or download a Game Center profile from Apple. |
| App Store and StoreKit | `appstored`, `amsaccountsd` and `itunesstored` are already restored on demand. A receipt, a download, and FairPlay still stop on the account limits above. `fairplayd` stays disabled. |
| iMessage and FaceTime | `imagent` and `identityservicesd` are already restored on demand. Registration with Apple's identity servers is not simulated. A FaceTime invitation can still be opened in the Android browser. |
| iCloud and CloudKit | `cloudd` is already restored on demand. Sync, backup, and a CloudKit account do not exist without an accepted Apple ID. |
| Face ID and Touch ID | `biometrickitd` is not in the disabled list, so it is not stripped. There is no Pearl sensor and no Secure Enclave. A successful biometric match is not returned. |
| Wi-Fi | The guest reports the current connection. Stock Settings switches do not control Android radios. |
| Apple Watch | Companion jobs stay disabled. There is no guest Bluetooth controller to pair one. |
| Apple Intelligence | The iPhone 14 profile is outside Apple's supported devices. A different label does not add the hardware. |

## Hardware abstraction layer

[HAL.md](HAL.md) is the registry. Each subsystem samples coarse Android facts, or reports that it cannot. The guest receives `AIOS-hardware.txt` while AIOS Link is active. That file does not replace Core Motion or LocalAuthentication. A fresh host location fix is delivered separately, through `net.aios.location`. `gamed` and `gamepolicyd` start on demand, and the iPhone registry lists the experimental camera nodes. Game Center still cannot sign in, and a captured photo is not verified.

## Hard limits

These stay out of reach on an Android phone running this guest:

- A live cellular modem session, including real registration, VoLTE, emergency calling and eSIM profile installation.
- Call audio between the iOS voice path and Android.
- An Apple ID, iMessage identity, App Store receipt, or FairPlay key that Apple's servers will accept.
- A Secure Enclave attestation, or any claim that a key was created inside one.
