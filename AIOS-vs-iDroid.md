# AIOS compared with iDroid

Made by Purpledrops from heaven.

AIOS is a GPL-3.0-or-later fork of [iDroid](https://github.com/tiann/iDroid) by tiann and the iDroid contributors. The licence in this repository is the same licence. iDroid is not vendored here. A build fetches the pinned upstream commit, checks it, and applies the AIOS patches in a private build directory. The upstream checkout is never committed and is never edited in place.

Corresponding source for an AIOS build is this repository plus that public upstream commit. The published engine objects inside an APK come from the matching iDroid release and stay byte-checked.

## The pins

| Piece | Commit | What it is |
| --- | --- | --- |
| Runtime, kernel, firmware preparation | [`5513f0fb`](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d) | iDroid v0.8 |
| Launchd job policy | [`03b47fa9`](https://github.com/tiann/iDroid/tree/03b47fa93074ccf5f3d329d1106899e22150f652) | `launchd.go` and `launchd_test.go` from the account-services merge |

`tools/build.py`, `tools/firmware.py` and `tools/kernel.py` refuse a tree whose Git id does not match those pins.

## Taking a newer iDroid commit

1. `python tools/upstream.py --against <commit>` fetches that commit and applies every AIOS overlay in a temporary directory: the app overlay (including the side button), the kernel overlay, and the firmware overlay. It does not move the pin.
2. The firmware overlay's launchd files come from that commit when it contains them, and otherwise stay on the jobs pin below. A `ValueError` names the hook the commit no longer matches. The overlay has to be rewritten before the pin can move.
3. `python tools/upstream.py --check` does the same for the two pins this tree already builds. It fetches either pin the cache does not have. `python tools/build.py --prepare` alone does not fetch the jobs pin; `--check` does.
4. Only then change the pin constants in `tools/build.py`, `tools/firmware.py` and `tools/kernel.py`, and review the result.

`python tools/upstream.py --self-test` checks that an empty tree is rejected, without a network and without the cache.

## What stock iDroid v0.8 already does

These are upstream. AIOS does not claim them as its own work.

- ikernel runs the iOS user space on Android and replaces Apple's XNU kernel. There is no hypervisor and no debugger for Apple's kernel.
- Display, touch, the guest installer, firmware preparation, and the Android panel.
- Accelerometer, gyroscope, magnetometer, device-motion and orientation samples.
- Front and back camera capture through the camera2 bridge, when the camera provider is installed.
- Speaker playback of guest PCM, and a battery report from Android's fuel gauge.
- Wi-Fi status inside the guest, clipboard transport, and the GPU stack.

## What AIOS adds

| Addition | What it changes for a person | What it does not do |
| --- | --- | --- |
| AIOS Link and the Android console | Files, clipboard, call and message handoff, and device controls under the AIOS name | It is not a second iOS distribution |
| Virtual baseband | Cellular CommCenter can open QMUX. Airplane mode, signal bars and one waiting call are applied. A dial returns a call id | No carrier, no SIM identity, no call audio, no live baseband |
| Hardware status file | While Link is open, the guest gets a short reading of what Android hardware is present | The file is not the framework that owns the feature |
| Location delivery | A fresh Android fix is written for `/usr/libexec/idroid-location`, which asks Core Location to simulate it | `locationd` may refuse the ad-hoc client. Apple's location servers are not contacted |
| Lab panel | One-tap scenarios, charging and network overrides, public city GPS, a simulated walk, and a live feed of pipe health and lab actions | Lab values stay on the existing pipes. They do not create a second device, a real SIM, or Apple services |
| Game Center jobs | `gamed` and `gamepolicyd` start on demand | No sign-in, score or profile download |
| Camera registry | The iPhone device tree lists iDroid's experimental camera nodes | A captured photo is not verified |
| Service stamp `aios-iphone-17-2` | Cold boot can print `AIOS jobs account=14/14 phone=4/4 speech=4/4 games=2/2` | The counter is not proof that a daemon finished its own startup |

## What neither tree emulates

No hypervisor-level isolation. No debugging of Apple's XNU kernel, because ikernel replaces it. No App Store or FairPlay-encrypted app execution. No Secure Enclave attestation. No Face ID or Touch ID match. No APNs token, StoreKit receipt, iCloud sync, or Game Center sign-in. No live baseband and no real SIM identity. `fairplayd` stays disabled because a wait on it blocks `locationd`.

Made by Purpledrops from heaven.
