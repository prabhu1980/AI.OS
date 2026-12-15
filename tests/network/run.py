"""Run after generating build/compiled/app. Use --compile-only or emulator-5582.

Only on a disposable AIOS_API36 AVD. Cycles its Wi-Fi and cellular data toggles,
then restores them. The isolated test app makes a public HTTPS GET to example.com
on each online network. No SSIDs, routes or DNS addresses leave the test app.
"""
import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile
import time


PACKAGE = "dev.aios.netfixture"
ROOT = Path(__file__).resolve().parents[2]
SDK = Path(os.environ["ANDROID_HOME"])
JDK = Path(os.environ["JAVA_HOME"]) / "bin"
EXT = ".exe" if os.name == "nt" else ""


def run(*args):
    return subprocess.run(args, check=True, timeout=90, stdout=subprocess.PIPE,
                          encoding="utf-8", errors="replace").stdout.strip()


def build(work, sign):
    src = ROOT / "build/compiled/app/src/dev/aios/mobile"
    bt = SDK / "build-tools/36.0.0"
    android = SDK / "platforms/android-36/android.jar"
    manifest = work / "AndroidManifest.xml"
    manifest.write_text(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PACKAGE}">
        <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="36"/>
        <uses-permission android:name="android.permission.INTERNET"/>
        <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
        <uses-permission android:name="android.permission.ACCESS_WIFI_STATE"/>
        <application android:debuggable="true" android:allowBackup="false"
            android:theme="@android:style/Theme.Material.NoActionBar">
          <activity android:name="dev.aios.mobile.NetworkActivity" android:exported="true"/>
        </application></manifest>""", encoding="utf-8")
    apk = work / "network.apk"
    run(bt / ("aapt2" + EXT), "link", "-I", android, "--manifest", manifest, "-o", apk)
    classes = work / "classes"
    classes.mkdir()
    run(JDK / ("javac" + EXT), "--release", "8", "-encoding", "UTF-8", "-d", classes,
        "-cp", android, src / "NetworkLink.java", src / "WifiLink.java",
        Path(__file__).with_name("NetworkActivity.java"))
    run(JDK / ("jar" + EXT), "cf", work / "fixture.jar", "-C", classes, ".")
    run(JDK / ("java" + EXT), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8",
        "--lib", android, "--min-api", "28", "--output", work, work / "fixture.jar")
    run(JDK / ("jar" + EXT), "uf", apk, "-C", work, "classes.dex")
    if sign:
        password = secrets.token_hex(16)
        run(JDK / ("keytool" + EXT), "-genkeypair", "-keystore", work / "test.ks",
            "-alias", "test", "-keyalg", "RSA", "-validity", "2", "-dname", "CN=Fixture",
            "-storepass", password, "-keypass", password)
        run(JDK / ("java" + EXT), "-jar", bt / "lib/apksigner.jar", "sign",
            "--ks", work / "test.ks", "--ks-pass", "pass:" + password, apk)
    return apk


def exercise(apk, serial, require_https):
    if not re.fullmatch(r"emulator-\d+", serial):
        raise ValueError("This test requires a disposable emulator")
    adb = [SDK / ("platform-tools/adb" + EXT), "-s", serial]
    if run(*adb, "emu", "avd", "name").splitlines()[0].strip() != "AIOS_API36":
        raise ValueError("Only the disposable AIOS_API36 emulator may be used")
    if PACKAGE in run(*adb, "shell", "pm", "list", "packages", PACKAGE):
        raise ValueError("A test package is already installed. Use a clean test AVD.")

    def wait(prefix):
        deadline = time.monotonic() + 65
        while time.monotonic() < deadline:
            lines = run(*adb, "exec-out", "run-as", PACKAGE, "cat", "files/report").splitlines()
            for line in lines:
                if line.startswith("FAIL "):
                    raise AssertionError(line)
                if line.startswith(prefix):
                    if prefix != "READY ":
                        print(line, flush=True)
                    return line
            time.sleep(1)
        raise TimeoutError("No report for " + prefix)

    def toggle(radio, enabled):
        run(*adb, "shell", "svc", radio, "enable" if enabled else "disable")

    original = None
    checks = []
    run(*adb, "install", "--no-incremental", apk)
    try:
        run(*adb, "shell", "am", "start", "-W", "-n", PACKAGE + "/dev.aios.mobile.NetworkActivity")
        ready = wait("READY ")
        if not re.fullmatch(r"READY (true|false) (true|false)", ready):
            raise AssertionError("Missing original radio state")
        original = [flag == "true" for flag in ready.split()[1:]]
        toggle("data", True)
        toggle("wifi", True)
        checks.append(wait("PASS wifi "))
        toggle("wifi", False)
        checks.append(wait("PASS cell "))
        toggle("wifi", True)
        checks.append(wait("PASS wifi-return "))
        toggle("data", False)
        toggle("wifi", False)
        wait("PASS offline ")
        toggle("wifi", True)
        checks.append(wait("PASS recovered "))
        passed = sum(line.endswith("HTTPS=200") for line in checks)
        print("Android route, DNS policy and Wi-Fi frame comparisons PASS")
        print(f"External HTTPS GET succeeded on {passed}/4 online stages")
        if require_https and passed != 4:
            raise AssertionError("External HTTPS unavailable on one or more networks")
    finally:
        try:
            if original is not None:
                try:
                    toggle("data", original[1])
                finally:
                    toggle("wifi", original[0])
        finally:
            run(*adb, "uninstall", PACKAGE)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", nargs="?")
    parser.add_argument("--compile-only", action="store_true")
    parser.add_argument("--require-https", action="store_true")
    args = parser.parse_args()
    if not args.compile_only and not args.serial:
        parser.error("Specify AIOS_API36's emulator serial or --compile-only")
    with tempfile.TemporaryDirectory(prefix="aios-network-") as tmp:
        fixture = build(Path(tmp), not args.compile_only)
        if args.compile_only:
            print("Network fixture compilation PASS")
        else:
            exercise(fixture, args.serial, args.require_https)
