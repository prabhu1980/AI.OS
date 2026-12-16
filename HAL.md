# AIOS hardware layer

Made by Purpledrops from heaven.

The hardware layer is a registry of subsystems. `HalRegistry` asks each module for one reading. `HalConfig` can turn a module off, and a disabled module does not look at the host. `AndroidHost` fills `HostFacts` from Android. The facts are coarse: no coordinates, radio names, subscriber identities, or biometric samples leave the sampler.

While AIOS Link is active, the registry writes `AIOS-hardware.txt` into the guest documents folder. That file is a status board. It is not a substitute for the iOS framework that owns the feature.

| Module | Kind when the host has the hardware | What iOS actually gets |
| --- | --- | --- |
| radio | host bars, airplane mode, packet-data flag, radio technology | Airplane mode and signal bars are applied to the QMI line. A second dial waits. There is still no carrier audio and no SIM identity. |
| sensors | host accelerometer, gyroscope, magnetometer, barometer, proximity, light, step counter | Core Motion samples still come from iDroid's sensor driver, not from this file. |
| location | host, if a location fix is under two minutes old | Core Location is not given the fix. This kernel has no location sysctl. |
| camera | host front and back feature flags | Capture still depends on iDroid's camera driver. No photo is claimed. |
| audio | host microphone and speaker devices | Media can use the packaged driver. A phone call has no audio path. |
| wifi | host radio on or off | Scan results are not copied. Stock iOS switches do not control the radio. |
| bluetooth | host adapter on or off | The guest has no Bluetooth controller. `bluetoothd` stays idle. |
| nfc | host adapter present, or unavailable | Core NFC is not given a tag session. |
| haptics | host vibrator, or unavailable | Taptic waveforms are not reproduced. iDroid's haptics driver is separate. |
| biometrics | host fingerprint or face hardware, or unavailable | LocalAuthentication is not told the match succeeded. There is no Secure Enclave. |
| enclave | unavailable | No hardware-backed attestation and no claim that a key was created in one. |
| power | host battery percent, charging, low-power mode | The reading is the Android battery. It is not a guest fuel gauge by itself. |
| display | host brightness and Night Display | True Tone is unavailable. Orientation still follows iDroid's motion path. |
| push | unavailable | `apsd` may start. Apple does not issue a device token here. |
| store | unavailable | Store daemons may start. There is no receipt and no download. |
| games | unavailable | Game Center sign-in is not performed. |
| cloud | unavailable | iCloud and CloudKit sync are not performed. |

A module that is switched off reports `unavailable disabled=1`.
