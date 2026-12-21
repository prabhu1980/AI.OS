"""After building AIOS, run python tests/android/run.py emulator-5554 (or --compile-only).
The live exchange fixture replaces the disposable emulator's test clipboard.
"""
import hashlib
import os
from pathlib import Path
import plistlib
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile


def run(*cmd):
    return subprocess.run(cmd, check=True, stdout=subprocess.PIPE, text=True, timeout=60).stdout


def link_fixture(root, work):
    """Validate the built asset independently and pin each member for the on-device check."""
    assets = work / "assets"
    assets.mkdir()
    ipa = assets / "AIOS-Link.ipa"
    shutil.copyfile(root / "build/AIOS-Link.ipa", ipa)
    expected = ["Payload/AIOSLink.app/" + name for name in ("AIOSLink", "Icon.png", "Info.plist")]
    with zipfile.ZipFile(ipa) as archive:
        if sorted(archive.namelist()) != sorted(expected):
            raise AssertionError("Unexpected Link package layout")
        binary, icon, plist = [archive.read(name) for name in expected]
    if binary[:8] != bytes.fromhex("cffaedfe0c000001") or icon[:8] != b"\x89PNG\r\n\x1a\n":
        raise AssertionError("Link must contain an ARM64 Mach-O executable and a PNG icon")
    info = plistlib.loads(plist)
    fields = {"CFBundleIdentifier": "dev.aios.link", "CFBundleExecutable": "AIOSLink",
              "CFBundlePackageType": "APPL", "CFBundleDisplayName": "AIOS Link",
              "CFBundleVersion": "4", "CFBundleShortVersionString": "0.4",
              "CFBundleIconFiles": ["Icon.png"], "CFBundleSupportedPlatforms": ["iPhoneOS"]}
    if not all(info.get(key) == value for key, value in fields.items()):
        raise AssertionError("Link bundle identity or app metadata mismatch")
    if not any("aioslink" in group.get("CFBundleURLSchemes", []) for group in info.get("CFBundleURLTypes", [])):
        raise AssertionError("Link URL scheme unavailable")
    hashes = [hashlib.sha256(member).hexdigest() for member in (binary, icon, plist)]
    (work / "LinkFingerprint.java").write_text(
        'package dev.aios.mobile;\nfinal class LinkFingerprint {\n'
        '  static final String[] NAMES = {"' + '","'.join(expected) + '"};\n'
        '  static final String[] HASHES = {"' + '","'.join(hashes) + '"};\n}\n', encoding="utf-8")
    return ipa


def test(work):
    # Accept older invocations that supplied a source archive before the serial.
    serial = sys.argv[-1]
    compile_only = serial == "--compile-only"
    if not compile_only and not serial.startswith("emulator-"):
        raise ValueError("Only run this fixture on a disposable emulator")
    root = Path(__file__).resolve().parents[2]
    sdk = Path(os.environ["ANDROID_HOME"])
    jdk = Path(os.environ["JAVA_HOME"]) / "bin"
    ext = ".exe" if os.name == "nt" else ""
    bt = sdk / "build-tools/36.0.0"
    jar = sdk / "platforms/android-36/android.jar"
    adb = [sdk / ("platform-tools/adb" + ext), "-s", serial]
    package = "dev.aios.bridgefixture"
    if not compile_only and ("package:" + package) in run(*adb, "shell", "pm", "list", "packages", package).splitlines():
        raise ValueError("The fixture application is already installed")
    for sub in ["values", "xml"]:
        folder = work / "res" / sub
        folder.mkdir(parents=True)
        shutil.copy(root / "res" / sub / "bridge_access.xml", folder)

    ipa = link_fixture(root, work)
    manifest = work / "AndroidManifest.xml"
    manifest.write_text(f'<manifest package="{package}" xmlns:android="http://schemas.android.com/apk/res/android">'
        '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="33"/>'
        '<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>'
        '<application android:debuggable="true"><activity android:name="dev.aios.mobile.MainActivity" '
        'android:exported="true"/></application></manifest>')
    apk = work / "test.apk"
    run(bt / ("aapt2" + ext), "compile", "--dir", work / "res", "-o", work / "res.zip")
    run(bt / ("aapt2" + ext), "link", "-o", apk, "-I", jar, "--manifest", manifest,
        "--java", work, "--custom-package", "dev.aios.mobile", "-A", ipa.parent, work / "res.zip")
    names = ["SmartActions", "GuestRequests", "GuestMailbox", "GuestClipboard", "BridgeAccess", "Connections",
             "BluetoothAccessory", "GuestAudio", "LinkPackage", "SimCall", "MessagePreviews", "MessagePreviewText",
             "LocationFix", "LocationPublisher",
             "hal/HalModule", "hal/HalReport", "hal/HalConfig", "hal/HostFacts", "hal/HalModules",
             "hal/HalRegistry", "hal/LabOverride", "hal/AndroidHost"]
    panel = root / "build/compiled/app/src/dev/aios/mobile"
    # Exercise the pinned daemon signal writer without starting the simulator or importing Android's
    # package selection UI and full boot machinery into this fixture.
    installer = (panel / "Installer.java").read_text(encoding="utf-8")
    wake = installer.split("boolean awake = ", 1)[1].split(";", 1)[0]
    start = installer.index("    private static boolean signal(File fifo, byte command) {")
    end = installer.index("\n    }", start) + 6
    (work / "InstallerSignal.java").write_text(
        'package dev.aios.mobile;\nimport android.system.*;\nimport android.util.Log;\nimport java.io.*;\n'
        'final class InstallerSignal {\n    private static final String TAG = "AIOS fixture";\n'
        f'    static boolean notify(File entry) {{ return {wake}; }}\n'
        + installer[start:end] + '\n}\n', encoding="utf-8")
    classes = work / "classes"
    classes.mkdir()
    run(jdk / ("javac" + ext), "--release", "8", "-encoding", "UTF-8", "-d", classes,
        "-cp", jar, *work.rglob("*.java"), Path(__file__).with_name("MainActivity.java"),
        panel / "BundleAssets.java", panel / "InstallJobs.java",
        *(root / "src" / (name + ".java") for name in names))
    run(jdk / ("jar" + ext), "cf", work / "code.jar", "-C", classes, ".")
    run(jdk / ("java" + ext), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--lib", jar,
        "--min-api", "26", "--output", work, work / "code.jar")
    run(jdk / ("jar" + ext), "uf", apk, "-C", work, "classes.dex")
    with zipfile.ZipFile(apk) as fixture:
        if fixture.read("assets/AIOS-Link.ipa") != ipa.read_bytes():
            raise AssertionError("The fixture must use the exact built Link asset")
    print("Verified Link IPA layout, metadata and packaged asset", hashlib.sha256(ipa.read_bytes()).hexdigest())
    if compile_only:
        print("Android sync fixture compilation PASS")
        return
    run(jdk / ("keytool" + ext), "-genkeypair", "-keystore", work / "fixture.ks", "-storepass", "android",
        "-keypass", "android", "-alias", "test", "-keyalg", "RSA", "-validity", "2", "-dname", "CN=Fixture")
    run(jdk / ("java" + ext), "-jar", bt / "lib/apksigner.jar", "sign", "--ks", work / "fixture.ks",
        "--ks-pass", "pass:android", apk)
    run(*adb, "install", "--no-incremental", apk)
    try:
        run(*adb, "shell", "am", "start", "-W", "-n", package + "/dev.aios.mobile.MainActivity")
        report = ""
        for step in range(32):
            time.sleep(1)
            report = run(*adb, "shell", "run-as", package, "cat", "files/report").strip()
            if report == "PASS":
                print("Android sync fixture PASS")
                return
            if report.startswith("FAIL"):
                break
        raise AssertionError(report)
    finally:
        run(*adb, "uninstall", package)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="aios-bridge-") as temp:
        test(Path(temp))
