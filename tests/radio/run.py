"""Build a permission-free x86-64 radio and dock fixture. Never install on a physical device.

python tests/radio/run.py --compile-only
python tests/radio/run.py emulator-5582
"""
import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile


PACKAGE = "dev.aios.radiofixture"
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SDK = Path(os.environ["ANDROID_HOME"])
JDK = Path(os.environ["JAVA_HOME"]) / "bin"
EXT = ".exe" if os.name == "nt" else ""


def run(*args):
    return subprocess.run(args, check=True, timeout=90, stdout=subprocess.PIPE,
                          encoding="utf-8", errors="replace").stdout.strip()


def build(work):
    bt = SDK / "build-tools/36.0.0"
    jar = SDK / "platforms/android-36/android.jar"
    ndk = Path(os.environ.get("ANDROID_NDK", SDK / "ndk/28.2.13676358"))
    compiler, = (ndk / "toolchains/llvm/prebuilt").glob("*/bin/clang++" + EXT)
    library = work / "libradiotest.so"
    run(compiler, "--target=x86_64-linux-android29", "-std=c++17", "-shared", "-fPIC", "-O2",
        "-static-libstdc++", "-Wl,--no-undefined", "-Wl,-z,max-page-size=16384",
        "-I", ROOT / "kernel", HERE / "fixture.cpp", "-o", library)

    manifest = work / "AndroidManifest.xml"
    manifest.write_text(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
      <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36"/>
      <application android:debuggable="true" android:allowBackup="false" android:extractNativeLibs="true"
          android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name="dev.aios.mobile.MainActivity" android:exported="true"/>
      </application>
    </manifest>""", encoding="utf-8")
    raw = work / "raw.apk"
    run(bt / ("aapt2" + EXT), "link", "-I", jar, "--manifest", manifest, "-o", raw)
    classes = work / "classes"
    classes.mkdir()
    sources = ("SmartActions", "QmiVoice", "QmiSms", "QmiNas", "QmiDms", "QmiUim", "QmiSession", "RadioLink",
               "AndroidRadio", "SessionDock", "SideButton", "SideButtonState",
               "hal/HalModule", "hal/HalReport", "hal/HalConfig", "hal/HostFacts", "hal/HalModules",
               "hal/HalRegistry", "hal/LabOverride", "hal/AndroidHost")
    run(JDK / ("javac" + EXT), "--release", "8", "-Xlint:-options", "-encoding", "UTF-8",
        "-cp", jar, "-d", classes, HERE / "MainActivity.java", HERE / "AndroidRadioTest.java",
        *(ROOT / "src" / (name + ".java") for name in sources))
    run(JDK / ("jar" + EXT), "cf", work / "fixture.jar", "-C", classes, ".")
    run(JDK / ("java" + EXT), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8",
        "--lib", jar, "--min-api", "29", "--output", work, work / "fixture.jar")
    with zipfile.ZipFile(raw, "a", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.write(work / "classes.dex", "classes.dex")
        archive.write(library, "lib/x86_64/" + library.name)
    apk = work / "fixture.apk"
    run(bt / ("zipalign" + EXT), "-f", "4", raw, apk)
    password = secrets.token_hex(16)
    run(JDK / ("keytool" + EXT), "-genkeypair", "-keystore", work / "test.ks",
        "-alias", "test", "-keyalg", "RSA", "-validity", "2", "-dname", "CN=AIOS Radio Fixture",
        "-storepass", password, "-keypass", password)
    signer = [JDK / ("java" + EXT), "-jar", bt / "lib/apksigner.jar"]
    run(*signer, "sign", "--ks", work / "test.ks", "--ks-pass", "pass:" + password, apk)
    run(*signer, "verify", apk)
    if "uses-permission" in run(bt / ("aapt2" + EXT), "dump", "permissions", apk):
        raise AssertionError("The radio fixture must not request any permissions")
    print("PASS compiled and verified x86_64 radio fixture without permissions", flush=True)
    return apk


def tap_side_button(adb):
    # Observe the actual dialog and inject a touchscreen tap, without requesting accessibility access.
    dump = run(*adb, "exec-out", "uiautomator", "dump", "/dev/tty")
    tree = ET.fromstring(dump[dump.index("<hierarchy"):dump.index("</hierarchy>") + len("</hierarchy>")])
    button, = [node for node in tree.iter("node") if node.get("package") == PACKAGE
               and node.get("text") == "Hold side" and node.get("clickable") == "true"
               and node.get("content-desc") == "Press and hold the iOS side button"]
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", button.attrib["bounds"]))
    if x2 <= x1 or y2 <= y1:
        raise AssertionError("Dock action has no visible area")
    image = ROOT / "build/screens/dock-test.png"
    image.parent.mkdir(parents=True, exist_ok=True)
    image.write_bytes(subprocess.check_output([*adb, "exec-out", "screencap", "-p"], timeout=10))
    run(*adb, "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def exercise(apk, serial):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("Use a disposable AIOS_API36 emulator")
    adb = [SDK / ("platform-tools/adb" + EXT), "-s", serial]
    if (run(*adb, "emu", "avd", "name").splitlines()[:1] != ["AIOS_API36"]
            or run(*adb, "shell", "getprop", "ro.build.version.sdk") != "36"
            or run(*adb, "shell", "getprop", "ro.product.cpu.abi") != "x86_64"):
        raise ValueError("Only the x86_64 AIOS_API36 test AVD is supported")
    if PACKAGE in run(*adb, "shell", "pm", "list", "packages", PACKAGE):
        raise ValueError("Fixture package already installed. Use a clean test AVD.")
    run(*adb, "install", "--no-incremental", apk)
    try:
        run(*adb, "shell", "am", "start", "-W", "-n", PACKAGE + "/dev.aios.mobile.MainActivity")
        deadline = time.monotonic() + 45
        previous = ""
        while time.monotonic() < deadline:
            report = run(*adb, "exec-out", "run-as", PACKAGE, "cat", "files/report")
            if report.startswith("FAIL"):
                raise AssertionError(report)
            if report != previous and report.startswith("PASS"):
                print(report, flush=True)
                if report.endswith("awaiting dock tap"):
                    tap_side_button(adb)
            if report.startswith("PASS isolated dock tap"):
                return
            previous = report
            time.sleep(0.5)
        raise TimeoutError("Radio fixture stalled at " + previous)
    finally:
        run(*adb, "uninstall", PACKAGE)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", nargs="?")
    parser.add_argument("--compile-only", action="store_true")
    args = parser.parse_args()
    if not args.compile_only and not args.serial:
        parser.error("Specify AIOS_API36's emulator serial or --compile-only")
    with tempfile.TemporaryDirectory(prefix="aios-radio-") as tmp:
        fixture = build(Path(tmp))
        if not args.compile_only:
            exercise(fixture, args.serial)
