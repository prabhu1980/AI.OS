"""Check the identities of two signed AIOS APKs without modifying an installation."""
import os
import io
import plistlib
from pathlib import Path
import re
import subprocess
import sys
import zipfile


def describe(apk):
    sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
    java = Path(os.environ["JAVA_HOME"]) / "bin/java"
    certs = subprocess.check_output([java, "-jar", sdk / "lib/apksigner.jar",
                                     "verify", "--print-certs", apk], text=True)
    signer = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", certs)
    if len(signer) != 1:
        raise ValueError("Expected a single verified signer")
    meta = subprocess.check_output([sdk / "aapt2", "dump", "badging", apk]).decode("utf8")
    package, version = re.search(r"package: name='([^']+)' versionCode='(\d+)'", meta).groups()
    permissions = set(re.findall(r"uses-permission: name='([^']+)'", meta))
    with zipfile.ZipFile(apk) as bundle:
        if 'assets/AIOS-Link.ipa' in bundle.namelist():
            with zipfile.ZipFile(io.BytesIO(bundle.read('assets/AIOS-Link.ipa'))) as ipa:
                info=plistlib.loads(ipa.read("Payload/AIOSLink.app/Info.plist"))
        else:
            info = plistlib.loads(bundle.read("assets/link/Payload/AIOSLink.app/Info.plist"))
        if package != "dev.aios.mobile" or info["CFBundleIdentifier"] != "dev.aios.link":
            raise ValueError("Android or iOS app identity changed")
        if "lib/arm64-v8a/libikernel.so" not in bundle.namelist():
            raise ValueError("Expected an ARM64 release build")
        return signer[0], int(version), int(info["CFBundleVersion"]), permissions


if __name__ == "__main__":
    old, new = map(describe, sys.argv[1:3])
    if old[0] != new[0] or new[1] <= old[1] or new[2] < old[2]:
        raise ValueError("Signature mismatch or incompatible update versions")
    added = new[3] - old[3]
    if added - {"android.permission.BLUETOOTH", "android.permission.BLUETOOTH_CONNECT",
                "android.permission.CALL_PHONE", "android.permission.RECEIVE_SMS",
                "android.permission.READ_BASIC_PHONE_STATE"}:
        raise ValueError("Review new Android permissions: " + str(sorted(added)))
    print(f"PASS Android {old[1]} -> {new[1]}, Link {old[2]} -> {new[2]}, added {sorted(added)}")
    print("Verified certificate SHA-256", new[0])
