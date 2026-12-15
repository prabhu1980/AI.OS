# Build and verification · 0.3.0-alpha

AIOS builds from a pinned Android source tree and the local overlay. The first full build needs GitHub access. Compilation and the Android tests need no Apple firmware or separate iDroid installation.

## Requirements

The Windows x64 setup uses Git, Python 3.11, the Android Studio JDK, SDK platform 36, build-tools 36.0.0 and NDK 28.2.13676358. The Android manifest targets API 33 with minimum API 26. Guest operation needs a supported native ARM64 device.

From the project directory in PowerShell, adjust the SDK and JDK paths if necessary.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
python tools/build.py
python tools/verify.py build/AIOS-arm64.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose build/AIOS-arm64.apk
```

The full build runs the JVM tests, assembles `build/AIOS-Link.ipa` (0.3, build 3) and embeds it unchanged in `build/AIOS-arm64.apk` (`dev.aios.mobile`, version code 3). It signs and verifies the APK and prints its SHA-256. The last two commands repeat the package and signature checks independently.

Keep `build/cache/development.keystore` private. This local development key has a conventional test password. A fresh checkout generates a new signing identity. Android updates require a matching signer. **Uninstalling erases guest data.**

## Source and binary provenance

1. The build fetches [iDroid commit 5513f0f](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d), checks its app tree and extracts the Android sources and kernel display protocol header. `tools/overlay.py` changes specific source hooks and fails if their expected form changes.
2. AIOS rebuilds the Android Java code and display JNI library. It reuses ikernel, firmware tools, graphics, camera, sound and guest daemons from the [matching v0.8 APK](https://github.com/tiann/iDroid/releases/tag/v0.8), checked against SHA-256 `f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13`. The original APK's compiled classes, identity, signature and `assets/share/` helper are excluded. The build retains upstream notices and adds [AIOS credits](CREDITS.md).
3. See the [pinned iDroid source archive](https://github.com/tiann/iDroid/archive/5513f0fb126205b2e983ee9810548dd8be78907d.zip), [upstream build instructions](https://github.com/tiann/iDroid/blob/v0.8/docs/building.md), [graphics source revisions](https://github.com/tiann/iDroid/blob/v0.8/gpu/sources.lock) and [patches](https://github.com/tiann/iDroid/tree/v0.8/gpu/patches). Rebuilding the upstream guest components from scratch has additional requirements including Xcode.
4. `tools/guest.py` uses NDK Clang and LLD, local ABI declarations and temporary framework stubs to build the ARM64 Link executable. The guest supplies the real frameworks. Link's ad hoc signature is for this runtime. `tools/verify.py` checks the APK archive, native ABI, JNI names, required assets, embedded IPA layout, app identity, URL scheme and executable page hashes.

## Checks without a device

For JVM tests alone run `python tools/build.py --test`. These cover text actions, invitation parsing, preview filtering, mailbox validation, file handling, sync decisions and performance policy. **Every invocation of `build.py`, including `--test`, replaces `build/compiled/`.** Run a full build before the fixtures below. They use generated runtime sources and the local IPA.

```powershell
python tests/android/run.py --compile-only
python tests/files/run.py --compile-only
python tests/network/run.py --compile-only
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
```

| Test | Scope |
| --- | --- |
| Console | Saves screenshots in `build/screens/`. Exercises setup, the Apple Account browser route, invitation handling, Android controls, app pins and synthetic phone and SMS drafts. It stops before calling or sending. |
| Android | Packages the local Link IPA in a test APK. Checks the installer inbox, wake signal, deduplication, file modes and SHA-256 hashes. Simulates Link requests, call cancellation and replay, network status, clipboard exchange and the preview pipe without notification access or calling permission. |
| Files | Uses Android document pickers and temporary grants. Checks manual and automatic copies both ways, then read-only browsing, cancellation, approved copy and disconnection against synthetic guest storage. |
| Network | Switches Wi-Fi → cellular → Wi-Fi → offline → Wi-Fi and restores the initial toggles. Compares IPv4 records, DNS policy and Wi-Fi frames with Android state. Makes a public HTTPS GET to `example.com` on each online stage. Add `--require-https` to require HTTP 200 at all four stages. |

The emulator cannot verify an iOS boot, Link installation, guest internet, live SIM calls, real message previews or Bluetooth hardware. See [integration limits](INTEGRATION.md) and [physical-device checks](STATUS.md).
