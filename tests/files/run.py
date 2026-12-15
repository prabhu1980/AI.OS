"""Run from the repository root with python tests/files/run.py emulator-5582 [--sync].

Requires ANDROID_HOME (SDK 36, build-tools 36.0.0), JAVA_HOME (17+) and an
unlocked, disposable English emulator with the stock Android document picker.
The synthetic guest storage contains no Apple software or personal data.
"""
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET


def run(*cmd):
    return subprocess.run(cmd, check=True, stdout=subprocess.PIPE, timeout=60).stdout


def build(work, sdk, exe, package):
    root = Path(__file__).resolve().parents[2]
    jdk = Path(os.environ["JAVA_HOME"]) / "bin"
    bt = sdk / "build-tools/36.0.0"
    jar = sdk / "platforms/android-36/android.jar"
    manifest = work / "AndroidManifest.xml"
    manifest.write_text(f'<manifest package="{package}" xmlns:android="http://schemas.android.com/apk/res/android">'
                        '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36"/>'
                        '<application android:theme="@android:style/Theme.Material.NoActionBar" android:debuggable="true">'
                        '<activity android:name="dev.aios.mobile.FilesActivity" android:exported="true"/>'
                        '</application></manifest>')
    apk = work / "fixture.apk"
    classes = work / "classes"
    classes.mkdir()
    run(bt / ("aapt2" + exe), "link", "-o", apk, "-I", jar, "--manifest", manifest)
    run(jdk / ("javac" + exe), "--release", "8", "-encoding", "UTF-8", "-d", classes,
        "-cp", jar, Path(__file__).with_name("FilesActivity.java"), root / "src/GuestFolder.java",
        root / "src/FilePanel.java", root / "src/Glyph.java",
        root / "src/FolderSyncPlan.java", root / "src/FolderSync.java")
    run(jdk / ("jar" + exe), "cf", work / "code.jar", "-C", classes, ".")
    run(jdk / ("java" + exe), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--lib", jar,
        "--min-api", "26", "--output", work, work / "code.jar")
    run(jdk / ("jar" + exe), "uf", apk, "-C", work, "classes.dex")
    password = secrets.token_hex(12)
    run(jdk / ("keytool" + exe), "-genkeypair", "-keystore", work / "fixture.ks", "-storepass", password,
        "-keypass", password, "-alias", "test", "-keyalg", "RSA", "-validity", "2", "-dname", "CN=Fixture")
    run(jdk / ("java" + exe), "-jar", bt / "lib/apksigner.jar", "sign", "--ks", work / "fixture.ks",
        "--ks-pass", "pass:" + password, apk)
    return apk


def test(work, serial, sync=False):
    if not re.fullmatch(r"emulator-\d+", serial):
        raise ValueError("Only use a disposable emulator")
    sdk = Path(os.environ["ANDROID_HOME"])
    ext = ".exe" if os.name == "nt" else ""
    adb = [sdk / ("platform-tools/adb" + ext), "-s", serial]
    package = "dev.aios.filesfixture"
    filename = "aios-" + secrets.token_hex(4) + ".txt"
    download = "/sdcard/Download/" + filename
    guest = ("files/root/private/var/mobile/Containers/Shared/AppGroup/"
             "11111111-2222-3333-4444-555555555555/File Provider Storage/AIOS/" + filename)
    fixture = work / filename
    payload = ("Android ⇄ iOS · Files • こんにちは\n" * 2048).encode()
    fixture.write_bytes(payload)
    tree = "aios-" + secrets.token_hex(6)
    folder = "/sdcard/Documents/" + tree
    made = False

    def verify_copy(expected, *command):
        # Cover a normal 20 s foreground pass, settling time and emulator delays.
        for _ in range(40):
            if run(*adb, "exec-out", *command) == expected:
                return
            time.sleep(1)
        raise AssertionError("No matching automatically copied file")

    def find(label, tap=True):
        for attempt in range(5):
            time.sleep(0.8)
            xml = run(*adb, "exec-out", "uiautomator", "dump", "/dev/tty")
            if b"</hierarchy>" not in xml:
                continue
            view = ET.fromstring(xml[:xml.index(b"</hierarchy>") + len(b"</hierarchy>")])
            if attempt == 0:
                print("Waiting for", label, {e.get("package") for e in view.iter("node")}, flush=True)
            for node in view.iter("node"):
                if node.get("text", "").casefold() != label.casefold():
                    continue
                owner = node.get("package", "")
                if owner not in {package, "com.android.documentsui", "com.google.android.documentsui"}:
                    continue
                if tap:
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                    run(*adb, "shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                print("PASS", label, flush=True)
                return
            if label == filename and attempt == 1:
                # Android's Recents view can omit a new document until indexed.
                for node in view.iter("node"):
                    if node.get("content-desc") == "Show roots" and node.get("package", "").endswith(".documentsui"):
                        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                        run(*adb, "shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                        find("Downloads")
                        break
        raise AssertionError("Missing Android control or status: " + label)

    if package.encode() in run(*adb, "shell", "pm", "list", "packages", package):
        raise ValueError("The test app is already installed. Use a clean emulator.")
    apk = build(work, sdk, ext, package)
    run(*adb, "install", "--no-incremental", apk)
    try:
        if sync:
            run(*adb, "shell", "mkdir", folder)
            made = True
        run(*adb, "push", fixture, download)
        run(*adb, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d", "file://" + download)
        run(*adb, "shell", "am", "start", "-W", "-n", package + "/dev.aios.mobile.FilesActivity",
            "--es", "testFolder", tree)
        find("Choose Android files")
        find(filename)
        find("Copy 1 file to iOS")
        find("1 of 1 copied to AIOS.", tap=False)
        if run(*adb, "exec-out", "run-as", package, "cat", guest) != payload:
            raise AssertionError("Import bytes differ")
        run(*adb, "shell", "rm", "-f", download)
        find(filename)
        find("Save")
        find("Saved on Android.", tap=False)
        if run(*adb, "exec-out", "cat", download) != payload:
            raise AssertionError("Export bytes differ")
        print("PASS Android document picker round trip", len(payload), "bytes")
        if sync:
            find("Set up folder sync")
            find(tree, tap=False)
            find("Use this folder")
            find("Allow")
            find("Enable sync")
            find("Disconnect folder", tap=False)
            verify_copy(payload, "cat", folder + "/" + filename)
            print("PASS automatic copy to Android")
            other = b"second Android file\n" * 4096
            fixture.write_bytes(other)
            run(*adb, "push", fixture, folder + "/second.txt")
            verify_copy(other, "run-as", package, "cat", guest.rsplit("/", 1)[0] + "/second.txt")
            print("PASS automatic copy to synthetic iOS folder")
            find("Disconnect folder")
            find("Set up folder sync", tap=False)
    finally:
        run(*adb, "shell", "rm", "-f", download)
        run(*adb, "uninstall", package)
        if made:
            run(*adb, "shell", "rm", "-f", folder + "/" + filename, folder + "/second.txt")
            run(*adb, "shell", "rmdir", folder)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="aios-docs-") as sandbox:
        test(Path(sandbox), sys.argv[1], "--sync" in sys.argv[2:])
