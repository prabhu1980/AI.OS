# Build and verification · 0.4.1-alpha

AIOS compiles the Android host, the ARM64 compatibility kernel and the iOS Link companion. The first full build needs GitHub access. Compilation and Android fixtures need no Apple firmware or separate iDroid installation.

## Requirements

The tested Windows x64 setup uses Git, Python 3.11, the Android Studio JDK, Android SDK platform 36, build-tools 36.0.0, NDK 28.2.13676358 and SDK CMake 3.22.1 with its bundled Ninja. Install these through Android Studio’s SDK Manager. The Android manifest targets API 33 with minimum API 26. Booting the guest needs a supported native ARM64 device.

From the project directory in PowerShell, adjust the SDK and JDK paths if necessary.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_NDK = "$env:ANDROID_HOME\ndk\28.2.13676358"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
python tools/build.py
python tools/verify.py build/AIOS-arm64.apk
python -B tools/check_profile.py build/AIOS-arm64.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs build/AIOS-arm64.apk
Get-FileHash -Algorithm SHA256 -LiteralPath build/AIOS-arm64.apk,build/AIOS-Link.ipa,build/radio-compile/libikernel.so
```

The full build runs the JVM tests, embeds Link 0.4 build 4 and signs `dev.aios.mobile` version code 5. To confirm the APK contains the exact kernel and IPA from this build, run the following check before rebuilding either file.

```powershell
@'
from pathlib import Path
from zipfile import ZipFile
with ZipFile("build/AIOS-arm64.apk") as apk:
    assert apk.read("lib/arm64-v8a/libikernel.so") == Path("build/radio-compile/libikernel.so").read_bytes()
    assert apk.read("assets/AIOS-Link.ipa") == Path("build/AIOS-Link.ipa").read_bytes()
print("Kernel and Link match the packaged bytes")
'@ | python -
```

Compare a downloaded APK’s SHA-256 with its release’s `SHA256SUMS.txt`. A fresh local build generates its own signing identity and APK digest. Keep `build/cache/development.keystore` private. Android updates require a matching signer. **Uninstalling erases guest data.**

## Source and binary provenance

1. The build fetches [iDroid commit 5513f0f](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d) and checks the Git object IDs for the app, kernel and CMake file. `tools/overlay.py` applies the Android changes before Java and display JNI compilation.
2. `tools/kernel.py` extracts the pinned source into a temporary directory. `tools/kernel_overlay.py` adds the QMUX dispatch in `bsd.cpp` using [aios_radio.h](kernel/aios_radio.h). CMake and Ninja build `ikernel` for `arm64-v8a` and Android API 33. See `build/radio-compile/build.log` for compiler output. The build checks the ARM64 executable and prints its SHA-256. Package verification checks both QMUX device paths.
3. Firmware preparation, graphics, camera, sound and guest daemons come from the [matching v0.8 APK](https://github.com/tiann/iDroid/releases/tag/v0.8), checked against SHA-256 `f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13`. The original compiled classes, identity, signature and `assets/share/` helper are excluded. The build retains upstream notices and adds [AIOS credits](CREDITS.md).
4. See the [pinned iDroid source archive](https://github.com/tiann/iDroid/archive/5513f0fb126205b2e983ee9810548dd8be78907d.zip), [upstream build instructions](https://github.com/tiann/iDroid/blob/v0.8/docs/building.md), [graphics source revisions](https://github.com/tiann/iDroid/blob/v0.8/gpu/sources.lock) and [patches](https://github.com/tiann/iDroid/tree/v0.8/gpu/patches). Rebuilding the upstream guest components from scratch has additional requirements including Xcode.
5. `tools/guest.py` uses NDK Clang and LLD, local ABI declarations and temporary framework stubs to build the ARM64 Link executable. The guest supplies the real frameworks. The package check rejects old assistant labels in compiled resources and code and verifies the guest name used in system paste dialogs. Link's ad hoc signature is for this runtime. `tools/verify.py` checks the APK archive, native ABI, JNI names, required assets, embedded IPA layout, app identity, URL scheme and executable page hashes.

## Checks without a device

`tools/check_profile.py` verifies the cached engine APK checksum and compares the packaged firmware preparation executable with the upstream binary. It then checks the pinned source for the setup completion flags, disabled account and telephony jobs and omitted modem. An unknown profile fails the check. This offline report describes the shipped configuration. It cannot establish the state of a live guest or verify Apple authentication.

For JVM tests alone run `python tools/build.py --test`. Tests cover QMUX client allocation, voice rejection and replay, SMS routing and encoding, text actions, invitations, previews, mailbox safety, file sync and performance policy. **Every invocation of `build.py`, including `--test`, replaces `build/compiled/`.** Run a full build before compiling fixtures that use generated runtime sources and the local IPA.

```powershell
python tests/android/run.py --compile-only
python tests/files/run.py --compile-only
python tests/network/run.py --compile-only
python tests/radio/run.py --compile-only
```

For an offline upgrade check run `python tests/check_update.py path/to/old.apk build/AIOS-arm64.apk`. It verifies signatures, compares app identities and versions, and checks added permissions. It cannot establish whether a populated guest survives an upgrade.

## Disposable Android emulator

Use an unlocked, English `AIOS_API36` x86-64 emulator with Android ARM translation, Chrome, Google Dialer, Google Messages and stock document pickers. Start with an unused profile and disable host clipboard sharing. Adjust the serial and run sequentially. The console test changes app preferences. Each fixture installs and removes a separate test package.

```powershell
$serial = "emulator-5582"
& "$env:ANDROID_HOME\platform-tools\adb.exe" -s $serial install -r build/AIOS-arm64.apk
python tests/console.py $serial
python tests/android/run.py $serial
python tests/files/run.py $serial --sync
python tests/files/run.py $serial --library
python tests/network/run.py $serial
python tests/radio/run.py $serial
```

| Test | Scope |
| --- | --- |
| Console | Saves screenshots in `build/screens/`. Exercises setup, storage checks, absence of browser account controls, invitation handling, Android controls, app pins and synthetic phone and SMS drafts. It stops before calling or sending. |
| Android | Packages the local Link IPA in a test APK. Checks the installer inbox, wake signal, deduplication, file modes and SHA-256 hashes. Simulates Link requests, call cancellation and replay, network status, clipboard exchange and the preview pipe without notification access or calling permission. |
| Files | Uses Android document pickers and temporary grants. Checks manual and automatic copies both ways, then read-only browsing, cancellation, approved copy and disconnection against synthetic guest storage. |
| Network | Switches Wi-Fi → cellular → Wi-Fi → offline → Wi-Fi and restores the initial toggles. Compares IPv4 records, DNS policy and Wi-Fi frames with Android state. Makes a public HTTPS GET to `example.com` on each online stage. Add `--require-https` to require HTTP 200 at all four stages. |
| Radio | Runs only on the x86-64 API 36 AVD named `AIOS_API36`. JNI compiles the production channel opener for x86-64 and connects both endpoints to the real Android `RadioLink`. A simulated guest sends QMI packets. Mock call review and SMS consent require no permissions. Checks caller restrictions, replay, guest call failure, SMS subscription, exact synthetic message bytes, pause, resume and disconnect. |

The radio fixture does not run the ARM64 kernel or Apple’s CommCenter. It cannot verify that Phone dials or Messages receives an SMS. Guest boot, Link installation, guest internet, carrier service and Bluetooth hardware require separate device checks. See [integration limits](INTEGRATION.md) and [test evidence](STATUS.md).
