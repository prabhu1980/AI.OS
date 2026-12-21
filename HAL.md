# AIOS hardware layer

Made by Purpledrops from heaven.

The hardware layer is a registry of subsystems. `HalRegistry` asks each module for one reading. `HalConfig` can turn a module off, and a disabled module does not look at the host. `AndroidHost` fills `HostFacts` from Android. The facts are coarse: no coordinates, radio names, subscriber identities, or biometric samples leave the sampler.

While AIOS Link is active, the registry writes `AIOS-hardware.txt` into the guest documents folder. That file is a status board. It is not a substitute for the iOS framework that owns the feature.

| Module | Kind when the host has the hardware | What iOS actually gets |
| --- | --- | --- |
| radio | host bars, airplane mode, packet-data flag, radio technology | Airplane mode and signal bars are applied to the QMI line. A second dial waits. There is still no carrier audio and no SIM identity. |
| sensors | host accelerometer, gyroscope, magnetometer, barometer, proximity, light, step counter | Accelerometer, gyroscope, magnetometer, device motion and orientation already arrive as iDroid sensor samples. Barometer, proximity, light and step counter stay presence flags. This kernel has no sample format for them. |
| location | host, if a location fix is under two minutes old | The fix is written beside the guest root with the boot time of that write. `net.aios.location` adds the time the file has waited, and drops it after two minutes or when Link is away. `/usr/libexec/idroid-location` asks Core Location to simulate it, and clears that simulation when the fix is gone. `locationd` may refuse the client. Coordinates are not in this file. |
| camera | host front and back feature flags | The iPhone registry lists the experimental camera nodes. Front and back frames use iDroid's camera capture when the camera switch is on and Android allows the camera. This file does not carry a frame. No photo is claimed. |
| audio | host microphone and speaker devices | Media playback already uses the packaged speaker device and can follow a Bluetooth output. The device is output only. There is no microphone capture and no call audio. |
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
| games | unavailable | `gamed` and `gamepolicyd` start on demand. Game Center sign-in is not performed. |
| cloud | unavailable | iCloud and CloudKit sync are not performed. |

A module that is switched off reports `unavailable disabled=1`.

The Hardware screen opens on the Lab page, with Sensors and Feed beside it, and can write `aios-lab.txt` beside the guest root. One-tap scenarios set several readings at once: Low Battery, Airplane, or Full 5G. **Real Phone** clears every lab override. Airplane mode, signal bars and radio technology then replace the host reading on the virtual line. Battery percent and charging state replace what iOS reads from the battery link; temperature and current stay the phone's. Those battery values are republished immediately. Lab GPS can sit on Null Island, Tokyo Station, San Francisco Ferry Building or Trafalgar Square. **Walk** steps that public fix every few seconds while the Hardware screen or AIOS Link is open, then stops cleanly. Changing the landmark while a walk is on retargets the origin at once. Returning to Hardware on the same activity restores the walk after pause. The raw registry stays collapsed until **Show raw registry**. The screen and the Live Lab Feed never show coordinates. Location delivery still waits until AIOS Link is open. Accelerometer, gyroscope and magnetometer samples are not replaced. Made by Purpledrops from heaven.
