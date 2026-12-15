# SPDX-License-Identifier: GPL-3.0-or-later
"""Offline check of the packaged iPhone firmware preparation policy."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / "build/cache"
REV = "5513f0fb126205b2e983ee9810548dd8be78907d"
ENGINE = "f4846666616cb02c66ad9726ec48fa128c6869a0c5bf2a6d42f516f5e121ad13"
MEMBER = "lib/arm64-v8a/libfwprep.so"


def source(name):
    return subprocess.check_output(
        ["git", "--no-replace-objects", "-C", CACHE / "upstream", "show", f"{REV}:tools/fwprep/{name}.go"],
        env=dict(os.environ, GIT_NO_LAZY_FETCH="1", GIT_ALLOW_PROTOCOL=""),
        encoding="utf-8", stderr=subprocess.DEVNULL).splitlines()


def fwprep(file, expected_size=None):
    with ZipFile(file) as archive:
        if archive.namelist().count(MEMBER) != 1:
            raise ValueError("Expected one ARM64 libfwprep.so")
        if expected_size is not None and archive.getinfo(MEMBER).file_size != expected_size:
            raise ValueError("Different firmware tool size")
        return archive.read(MEMBER)


def check(apk):
    # Do not import the build script. Importing it can create directories.
    build = (ROOT / "tools/build.py").read_text(encoding="utf-8")
    for key, pin in (("REV", REV), ("RELEASE", ENGINE)):
        if re.findall(rf"""^{key}\s*=\s*['"]([0-9a-f]+)['"]$""", build, re.M) != [pin]:
            raise ValueError("Unreviewed build pin " + key)
    with (CACHE / "engine.apk").open("rb") as engine:
        if hashlib.sha256(engine.read()).hexdigest() != ENGINE:
            raise ValueError("Engine APK checksum mismatch")
        reference = fwprep(engine)
    if fwprep(apk, len(reference)) != reference:
        raise ValueError("Different firmware tool bytes")

    # Line ranges apply only to the reviewed revision above.
    data, jobs, registry = map(source, ("data", "launchd", "registry"))
    account = ("cloudd", "apsd", "appleaccountd", "appleidsetupd", "akd", "cdpd")
    phone = ("CommCenter", "telephonyutilities.callservicesd", "identityservicesd", "imagent")
    evidence = (
        (data[70:73], ("com.apple.purplebuddy.plist", '"SetupDone": true', '"SetupFinishedAllSteps": true')),
        (registry[513:514], ('drop(tree, "baseband")',)),
        (data[485:487], ("disabledLabels(watch)", "disabled[label] = true")),
        (jobs[29:30], ("var launchdDisabledLabels =",)),
        (jobs[147:172], tuple(f'"com.apple.{name}",' for name in account + phone)),
        (jobs[534:554], ("disabledLabels(watch)", "if disabled[label]", "delete(lds, key)")),
    )
    for lines, markers in evidence:
        if not all(marker in "\n".join(lines) for marker in markers):
            raise ValueError("Source evidence differs from the reviewed profile")

    print(f"{apk.name} contains a byte-for-byte match of the verified engine's libfwprep.so")
    print("libfwprep.so SHA-256", hashlib.sha256(reference).hexdigest())
    print("Pinned iDroid tools/fwprep at", REV)
    print("data.go 71-73    The purplebuddy preferences mark Setup Assistant complete.")
    print("registry.go 514  The guest device tree omits the baseband.")
    print("data.go 486-487 writes disabled overrides. launchd.go 535-554 removes those jobs.")
    print("launchd.go 161-172 disables Apple Account and iCloud services including", ", ".join(account))
    print("launchd.go 148-155 disables call and messaging services including", ", ".join(phone))
    print("Opening Settings does not demonstrate sign-in, calls or SMS.")
    print("Static profile only. No live guest, account or device state checked.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, nargs="?", default=ROOT / "build/AIOS-arm64.apk")
    try:
        check(parser.parse_args().apk)
    except (OSError, ValueError, RuntimeError, BadZipFile, subprocess.CalledProcessError) as exc:
        parser.exit(1, f"Profile unknown. {exc}\n")
