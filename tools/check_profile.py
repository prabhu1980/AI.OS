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
KERNEL = "lib/arm64-v8a/libikernel.so"
# Exact binary shared by the two tested 0.4 releases. Do not infer controller
# behavior for a different build just because it packages the same fwprep tool.
REVIEWED_KERNEL = "6ca213964d9a5e013ca1915c080cec703a99b4a6341789e4ab107288195b5010"
V5_KERNEL = "a9dfaf6a8544c3d3ab63f43496363b241723795b914b9f89a1c191150f80b8a0"
V5_PREP = "be6e35cc368201bc932fc22d4941f8608a99b7fb70255c0620dbc541da6dcdea"
JOBS = "03b47fa93074ccf5f3d329d1106899e22150f652"


def source(path):
    return subprocess.check_output(
        ["git", "--no-replace-objects", "-C", CACHE / "upstream", "show", f"{REV}:{path}"],
        env=dict(os.environ, GIT_NO_LAZY_FETCH="1", GIT_ALLOW_PROTOCOL=""),
        encoding="utf-8", stderr=subprocess.DEVNULL).splitlines()


def fwprep(file, expected_size=None):
    with ZipFile(file) as archive:
        if archive.namelist().count(MEMBER) != 1:
            raise ValueError("Expected one ARM64 libfwprep.so")
        if expected_size is not None and archive.getinfo(MEMBER).file_size != expected_size:
            raise ValueError("Different firmware tool size")
        return archive.read(MEMBER)


def kernel_digest(apk):
    with ZipFile(apk) as archive:
        if archive.namelist().count(KERNEL) != 1:
            raise ValueError("Expected one ARM64 compatibility kernel")
        sha = hashlib.sha256()
        with archive.open(KERNEL) as handle:
            for chunk in iter(lambda: handle.read(1024 * 1024), b""):
                sha.update(chunk)
        return sha.hexdigest()


def check_v5(name, tool, kernel):
    if kernel != V5_KERNEL:
        raise ValueError("Unreviewed combination of 0.5 job policy and kernel")
    accounts = ("cloudd", "apsd", "appleaccountd", "appleidsetupd", "akd", "cdpd",
                "followupd", "adid", "ctkd", "identityservicesd", "syncdefaultsd",
                "findmy.findmylocated", "icloud.findmydeviced", "icloud.searchpartyd")
    phone = ("CommCenter", "CommCenterMobileHelper", "telephonyutilities.callservicesd", "imagent")
    speech = ("siriknowledged", "sirittsd", "corespeechd", "siriappintentsd")
    if b"aios-iphone-17-1" not in tool or any(
            ("com.apple." + job).encode() not in tool for job in accounts + phone + speech):
        raise ValueError("Missing 0.5 service marker")
    print(f"{name} matches the reviewed 0.5.0-alpha ARM64 kernel and firmware tool.")
    print("libfwprep.so SHA-256", V5_PREP)
    print("libikernel.so SHA-256", kernel)
    print("iDroid base", REV, "with launchd jobs from", JOBS, "and AIOS changes")
    for group, labels in (("Account", accounts), ("Phone", phone), ("Speech", speech)):
        print(f"{group} on demand ({len(labels)})", ", ".join(labels))
    print("Setup Assistant remains marked complete. Apple Account sign-in and Siri are unverified.")
    print("Two synchronous QMUX interfaces. No full device-tree baseband or verified voice or SMS.")
    print("Watch companion jobs remain disabled. No Bluetooth controller or Apple Intelligence support.")
    print("Static profile only. No live guest, account or device state checked.")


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
    with ZipFile(apk) as archive:
        if archive.getinfo(MEMBER).file_size not in (len(reference), 8441200):
            raise ValueError("Unreviewed firmware tool size")
    packaged = fwprep(apk)
    kernel = kernel_digest(apk)
    if hashlib.sha256(packaged).hexdigest() == V5_PREP:
        return check_v5(apk.name, packaged, kernel)
    if packaged != reference:
        raise ValueError("Different firmware tool bytes")
    known_controller = kernel == REVIEWED_KERNEL

    # Line ranges apply only to the reviewed revision above.
    data, jobs, registry = (source(f"tools/fwprep/{name}.go") for name in ("data", "launchd", "registry"))
    sysctl = source("kernel/bsd_sysctl.cpp")
    account = ("cloudd", "apsd", "appleaccountd", "appleidsetupd", "akd", "cdpd")
    phone = ("CommCenter", "telephonyutilities.callservicesd", "identityservicesd", "imagent")
    watch = ("wcd", "pairedsyncd", "bulletindistributord", "nanophone", "watchpresenced")
    evidence = (
        (data[70:73], ("com.apple.purplebuddy.plist", '"SetupDone": true', '"SetupFinishedAllSteps": true')),
        (registry[513:514], ('drop(tree, "baseband")',)),
        (data[485:487], ("disabledLabels(watch)", "disabled[label] = true")),
        (jobs[29:30], ("var launchdDisabledLabels =",)),
        (jobs[41:54], tuple(f'"com.apple.{name}",' for name in watch)),
        (jobs[206:214], ('"com.apple.cloudpaird",', '"com.apple.bluetoothuserd",')),
        (jobs[304:308], ("var launchdReenabledLabels =", '"com.apple.nanoregistryd",',
                         '"com.apple.nanoregistrylaunchd",')),
        (jobs[519:524], ("if !watch {", "return launchdDisabledLabels")),
        (sysctl[89:93], ('"kern.hv_vmm_present"', 'strcmp(g_exe_path, "/usr/sbin/bluetoothd") == 0')),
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
    print("launchd.go 42-54, 520-523 disables iPhone companion jobs including", ", ".join(watch))
    print("launchd.go 305-308 retains NanoRegistry. Its presence does not establish a Watch pairing.")
    if known_controller:
        print("The kernel matches AIOS 0.4.0 / 0.4.1. Apple Watch pairing is unavailable.")
        print("kernel/bsd_sysctl.cpp 90-93 keeps bluetoothd idle without a guest controller.")
    else:
        print("Different kernel. Guest Bluetooth support is unknown. Watch jobs remain disabled.")
    print("Opening Settings does not demonstrate sign-in, calls or SMS.")
    print("Static profile only. No live guest, account or device state checked.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, nargs="?", default=ROOT / "build/AIOS-arm64.apk")
    try:
        check(parser.parse_args().apk)
    except (OSError, KeyError, ValueError, RuntimeError, BadZipFile, subprocess.CalledProcessError) as exc:
        parser.exit(1, f"Profile unknown. {exc}\n")
