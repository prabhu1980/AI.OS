# Build and verification · 0.5.0-alpha

AIOS compiles the Android host, ARM64 compatibility kernel, firmware preparation tool and iOS Link companion. The first full build needs GitHub and Go module downloads. Compilation and Android fixtures need no Apple firmware, credentials or separate iDroid installation.

## Requirements

The Windows x64 build uses Git, Python 3.11, Go 1.26 or later (tested with 1.26.1) and the Android Studio JDK. Install Android SDK platform 36, build-tools 36.0.0, NDK 28.2.13676358 and SDK CMake 3.22.1 with its bundled Ninja through SDK Manager. The Android manifest targets API 33 with minimum API 26. Booting the guest needs a supported native ARM64 device.

From the project directory in PowerShell, adjust the SDK and JDK paths if necessary.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_NDK = "$env:ANDROID_HOME\ndk\28.2.13676358"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
go version
python tools/build.py
python tools/verify.py build/AIOS-arm64.apk
python -B tools/check_profile.py build/AIOS-arm64.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs build/AIOS-arm64.apk
Get-FileHash -Algorithm SHA256 -LiteralPath build/AIOS-arm64.apk,build/AIOS-Link.ipa,build/radio-compile/libikernel.so,build/fw-study/libfwprep.so
```

The full build runs JVM and service migration tests, embeds Link 0.4 build 4 and signs `dev.aios.mobile` version code 10 (`0.9.0-alpha`). Version code 6 remains the published 0.5.0-alpha APK. Pass `--keystore path` or set `AIOS_KEYSTORE` to reuse a local signing key; otherwise the build uses `build/cache/development.keystore`. Keep that file private and out of git. Android updates require a matching signer. Before rebuilding any component, compare the three local outputs with the bytes inside the APK.

```powershell
@'
from pathlib import Path
from zipfile import ZipFile
with ZipFile("build/AIOS-arm64.apk") as apk:
    assert apk.read("lib/arm64-v8a/libikernel.so") == Path("build/radio-compile/libikernel.so").read_bytes()
    assert apk.read("lib/arm64-v8a/libfwprep.so") == Path("build/fw-study/libfwprep.so").read_bytes()
    assert apk.read("assets/AIOS-Link.ipa") == Path("build/AIOS-Link.ipa").read_bytes()
print("Kernel, firmware preparation tool and Link match the packaged bytes")
'@ | python -
```

Compare a downloaded APK’s SHA-256 with its release’s `SHA256SUMS.txt`. A fresh local build generates its own signing identity and APK digest unless `AIOS_KEYSTORE` or `--keystore` points at an existing key. **Uninstalling erases guest data.**

## Source and binary provenance

1. The build fetches [iDroid commit 5513f0f](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d) and checks the Git object IDs for the app, kernel and CMake file. `tools/overlay.py` applies the Android changes before Java and display JNI compilation.
2. `tools/kernel.py` extracts the pinned source into a temporary directory. `tools/kernel_overlay.py` adds [QMUX device dispatch](kernel/aios_radio.h) and [virtual PCI interfaces](kernel/aios_pci.h). CMake and Ninja build `ikernel` for `arm64-v8a` and Android API 33. See `build/radio-compile/build.log` for compiler output. The build checks the ARM64 executable and prints its SHA-256.
3. Graphics, camera, sound and guest daemons come from the [matching v0.8 APK](https://github.com/tiann/iDroid/releases/tag/v0.8), checked against SHA-256 `f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13`. AIOS replaces the kernel and firmware preparation executable. The original compiled classes, identity, signature and `assets/share/` helper are excluded. The build retains upstream notices and adds [AIOS credits](CREDITS.md).
4. See the [pinned iDroid source archive](https://github.com/tiann/iDroid/archive/5513f0fb126205b2e983ee9810548dd8be78907d.zip), [upstream build instructions](https://github.com/tiann/iDroid/blob/v0.8/docs/building.md), [graphics source revisions](https://github.com/tiann/iDroid/blob/v0.8/gpu/sources.lock) and [patches](https://github.com/tiann/iDroid/tree/v0.8/gpu/patches). Rebuilding the upstream guest components from scratch has additional requirements including Xcode.
5. `tools/guest.py` uses NDK Clang and LLD, local ABI declarations and temporary framework stubs to build the ARM64 Link executable. The guest supplies the real frameworks. The package check rejects old assistant labels in compiled resources and code and verifies the guest name used in system paste dialogs. Link's ad hoc signature is for this runtime. `tools/verify.py` checks the APK archive, native ABI, JNI names, required assets, embedded IPA layout, app identity, URL scheme and executable page hashes.

## Service policy and verification

[firmware.py](tools/firmware.py) verifies the v0.8 `tools/fwprep` tree and takes only `launchd.go` and `launchd_test.go` from [iDroid commit 03b47fa](https://github.com/tiann/iDroid/tree/03b47fa93074ccf5f3d329d1106899e22150f652/tools/fwprep) ([upstream change](https://github.com/tiann/iDroid/pull/1627)). It checks the two Git blob IDs and Go module checksums, patches a private copy of go-apfs and uses NDK Clang with cgo for Android ARM64 API 29. The full build passes [services.apply](tools/services.py) to `build_firmware`. Running `firmware.py` alone builds the upstream v17 policy without AIOS changes.

1. **Host tests.** Synthetic plists exercise a fresh installation, prior cache versions, repeated startup, cache recovery and watch exclusions. The tests check that 14 upstream account jobs and ten AIOS phone, speech and Game Center jobs retain their Mach services without eager starts. Only launchd migration code runs in the isolated host harness.
2. **Package checks.** `tools/verify.py` checks both QMUX paths, PCI identifiers and the `aios-iphone-17-2` policy stamp inside the packaged ARM64 executables. The offline profile report recognizes the exact reviewed release binaries. A different toolchain can produce an unknown profile. Use the byte comparison above to verify your own package.
3. **Cold boot on a test phone.** A running session skips migration. After a full guest shutdown, boot the guest again and inspect only the relevant counter with `adb logcat -d -s AIOSJobs:I`. On a complete cache the expected line is `AIOS jobs account=14/14 phone=4/4 speech=4/4 games=2/2`. The helper counts distinct jobs with a Mach service and no eager startup triggers. Missing entries can indicate a different firmware or an incomplete original cache. This check cannot show whether a daemon starts successfully. Keep general boot logs private.

Local tests cannot verify native sign-in, a carrier call, Messages delivery or speech recognition. Each needs a separate test inside a running guest on supported hardware.

## Checks without a device

For JVM tests alone run `python tools/build.py --test`. Tests cover QMUX negotiation, network service state, voice rejection and replay, SMS routing and encoding, text actions, invitations, previews, mailbox safety, file sync and performance policy. **Every invocation of `build.py`, including `--test`, replaces `build/compiled/`.** Run a full build before compiling fixtures that use generated runtime sources and the local IPA.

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
| Radio | Runs only on the x86-64 API 36 AVD named `AIOS_API36`. JNI compiles the production channel opener for x86-64 and connects both endpoints to the real Android `RadioLink`. A simulated guest sends QMI packets. Mock call review and SMS consent require no permissions. Checks caller restrictions, replay, guest call failure, SMS subscription, exact synthetic message bytes, pause, resume and disconnect. A separate dialog tap checks the production side-button control against a mock panel receiver. The test saves a screenshot to `build/screens/dock-test.png`. |

The radio fixture does not run the ARM64 kernel or Apple’s CommCenter. It cannot verify that Phone dials or Messages receives an SMS. Guest boot, Link installation, guest internet, carrier service and Bluetooth hardware require separate device checks. See [integration limits](INTEGRATION.md) and [test evidence](STATUS.md).
