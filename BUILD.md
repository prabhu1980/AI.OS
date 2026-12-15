# Build and verification

The build assembles a pinned Android source tree and an AIOS overlay. A separate iDroid installation is unnecessary. No firmware is needed to compile or test the Android interface.

## Requirements

The tested environment is Windows x64, Git, Python 3.11, the Android Studio JDK, SDK platform 36, build-tools 36.0.0 and NDK 28.2.13676358. The Android manifest targets API 33, with minimum API 26. This is a sideloaded experiment. NDK Clang and LLD also compile and link the new iOS ARM64 client against the small ABI declarations in `guest/Types.h`. Its system frameworks must be supplied by the running guest.

From the project directory in PowerShell, adjust the SDK and JDK paths if necessary.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
python tools/build.py
```

The output is `build/AIOS-arm64.apk`. Keep the locally generated `build/cache/development.keystore` private. It is a development key with a conventional test password. Each new checkout creates its own signing identity. A locally signed build cannot update an APK signed with a different key. Removing the app erases guest data.

## Source and binary provenance

1. The build fetches [iDroid commit 5513f0f](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d), checks its app tree and extracts the Android sources and kernel display protocol header. `tools/overlay.py` changes specific source hooks and fails if their expected form changes.
2. The Android Java code and display JNI library are rebuilt. Other engine objects are taken from the [matching v0.8 APK](https://github.com/tiann/iDroid/releases/tag/v0.8), checked against SHA-256 `f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13`. These include ikernel, firmware tools, graphics, camera, sound and the unmodified optional clipboard helper. Upstream Android classes, app identity, icon and signature are excluded. No firmware is fetched during the build.
3. For those engine components' source, see the unmodified iDroid archive provided alongside the APK, [upstream build instructions](https://github.com/tiann/iDroid/blob/v0.8/docs/building.md), [graphics source revisions](https://github.com/tiann/iDroid/blob/v0.8/gpu/sources.lock) and [patches](https://github.com/tiann/iDroid/tree/v0.8/gpu/patches). Building the upstream guest components from scratch has additional requirements including Xcode. The normal AIOS build reuses the pinned objects.
4. `tools/guest.py` builds AIOS Link. The Android SDK compiles, aligns and signs the APK. `tools/verify.py` checks the archive, native ABI, JNI names, required assets and SHA-256 code pages in Link. Generated files are under `build/`. A new build replaces `build/compiled/`.

## Checks

```powershell
python tools/build.py --test
python tools/verify.py build/AIOS-arm64.apk
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose build/AIOS-arm64.apk
```

Use the following only with a dedicated, unlocked English Android emulator named `AIOS_API36` and an unused test profile. Adjust the serial to your AVD. The UI test expects x86-64 with Android ARM translation support and stock system document pickers. It takes screenshots under `build/screens/` and checks the default Google dialer and Messages activities without placing calls or sending messages. Run the fixtures sequentially. The two fixtures install and remove their own test packages. Disable host clipboard sharing first. The clipboard fixture writes synthetic text and the file fixture grants temporary access to its own test folder.

```powershell
$serial = "emulator-5582"
& "$env:ANDROID_HOME\platform-tools\adb.exe" -s $serial install -r build/AIOS-arm64.apk
python tests/console.py $serial
python tests/android/run.py build/cache/source.tar $serial
python tests/files/run.py $serial --sync
```

The emulator can test Android behavior and simulated guest storage and pipes. It cannot verify native guest execution. See [the hardware checklist](STATUS.md) for the separate phone tests.


To check a release upgrade offline, run `python tests/check_update.py path/to/old.apk build/AIOS-arm64.apk` with both SDK and JDK environment variables set. It verifies the APK signatures and compares package identity, version codes, native companion version and requested Android permissions. An emulator install and a populated physical guest are separate tests.
