"""Usage: python tests/android/run.py build/cache/source.tar emulator-5554 (or --compile-only).
The live exchange fixture replaces the disposable emulator's test clipboard.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time


def run(*cmd):
    return subprocess.run(cmd, check=True, stdout=subprocess.PIPE, text=True, timeout=60).stdout


def test(work):
    source = Path(sys.argv[1])
    serial = sys.argv[2]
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
    def upstream(name):
        if source.is_dir():
            return (source / name).read_bytes()
        with tarfile.open(source) as archive:
            return archive.extractfile(name).read()

    (work / "res/values/clipboard.xml").write_bytes(upstream("app/res/values/clipboard.xml"))
    jobs = upstream("app/src/dev/idroid/panel/InstallJobs.java").decode("utf8")
    (work / "InstallJobs.java").write_text(jobs.replace("package dev.idroid.panel;", "package dev.aios.mobile;"), encoding="utf8")
    (work / "res/values/fixture.xml").write_text('<resources><string name="share_install">Helper</string>'
        '<style name="Idroid.Dialog" parent="@android:style/Theme.Material.Dialog"/></resources>')
    manifest = work / "AndroidManifest.xml"
    manifest.write_text(f'<manifest package="{package}" xmlns:android="http://schemas.android.com/apk/res/android">'
        '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="33"/>'
        '<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>'
        '<application android:debuggable="true"><activity android:name="dev.aios.mobile.MainActivity" '
        'android:exported="true"/></application></manifest>')
    apk = work / "test.apk"
    run(bt / ("aapt2" + ext), "compile", "--dir", work / "res", "-o", work / "res.zip")
    run(bt / ("aapt2" + ext), "link", "-o", apk, "-I", jar, "--manifest", manifest,
        "--java", work, "--custom-package", "dev.aios.mobile", work / "res.zip")
    names = ["SmartActions", "GuestRequests", "GuestMailbox", "GuestClipboard", "BridgeAccess", "Connections"]
    classes = work / "classes"
    classes.mkdir()
    run(jdk / ("javac" + ext), "--release", "8", "-encoding", "UTF-8", "-d", classes,
        "-cp", jar, *work.rglob("*.java"), Path(__file__).with_name("MainActivity.java"),
        *(root / "src" / (name + ".java") for name in names))
    run(jdk / ("jar" + ext), "cf", work / "code.jar", "-C", classes, ".")
    run(jdk / ("java" + ext), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--lib", jar,
        "--min-api", "26", "--output", work, work / "code.jar")
    run(jdk / ("jar" + ext), "uf", apk, "-C", work, "classes.dex")
    if compile_only:
        print("Android bridge fixture compilation PASS")
        return
    run(jdk / ("keytool" + ext), "-genkeypair", "-keystore", work / "fixture.ks", "-storepass", "android",
        "-keypass", "android", "-alias", "test", "-keyalg", "RSA", "-validity", "2", "-dname", "CN=Fixture")
    run(jdk / ("java" + ext), "-jar", bt / "lib/apksigner.jar", "sign", "--ks", work / "fixture.ks",
        "--ks-pass", "pass:android", apk)
    run(*adb, "install", apk)
    try:
        run(*adb, "shell", "am", "start", "-W", "-n", package + "/dev.aios.mobile.MainActivity")
        report = ""
        for step in range(22):
            time.sleep(1)
            report = run(*adb, "shell", "run-as", package, "cat", "files/report").strip()
            if report == "PASS":
                print("Android bridge fixture PASS")
                return
            if report.startswith("FAIL"):
                break
        raise AssertionError(report)
    finally:
        run(*adb, "uninstall", package)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="aios-bridge-") as temp:
        test(Path(temp))
