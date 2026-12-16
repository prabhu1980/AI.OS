# SPDX-License-Identifier: GPL-3.0-or-later
"""Check a tiann/iDroid commit against the lines AIOS patches.

AIOS does not vendor iDroid. The build fetches the pinned commit into
build/cache/upstream and applies this repository's overlays there. This
script is how a newer upstream commit is tried before the pin moves:
it counts the anchor strings. It does not copy upstream into the AIOS tree
and it does not change the pin.
"""
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = "https://github.com/tiann/iDroid.git"
# iDroid v0.8. launchd.go and launchd_test.go are taken from the later jobs merge.
BASE = "5513f0fb126205b2e983ee9810548dd8be78907d"
JOBS = "03b47fa93074ccf5f3d329d1106899e22150f652"
CACHE = ROOT / "build/cache/upstream"

# (which pin, path inside that commit, exact text that must occur once)
ANCHORS = (
    ("base", "app/src/dev/idroid/panel/Device.java", "new Device[] {PHONE, PAD, MAC, WATCH}"),
    ("base", "app/src/dev/idroid/panel/BatteryLink.java",
     "int percent = Math.max(0, Math.min(100, level * 100 / scale));"),
    ("base", "kernel/bsd_sysctl.cpp",
     '{"kern.hv_vmm_present", {0}, [] { return i32(identity::ios() && strcmp(g_exe_path, "/usr/sbin/bluetoothd") == 0); }},'),
    ("base", "kernel/bsd.cpp", '#include "torch.h"'),
    ("base", "kernel/iokit.cpp", "ILOG(kLoad, \"IOKit registry: %zu nodes\""),
    ("base", "tools/fwprep/registry.go", "reg = buildRegistry(dt, false)"),
    ("base", "tools/fwprep/registry.go", 'drop(tree, "baseband")'),
    ("jobs", "tools/fwprep/launchd.go", '\t"com.apple.gamed",\n'),
    ("jobs", "tools/fwprep/launchd.go", '\t"com.apple.gamepolicyd",\n'),
    ("jobs", "tools/fwprep/launchd.go", 'const launchdPruneVersion = "p1-2-v17\\n"'),
    ("jobs", "tools/fwprep/launchd_test.go", "onDemand := []string{\n"),
)


def pins():
    return {"base": BASE, "jobs": JOBS}


def problems(blobs, anchors=ANCHORS):
    """blobs maps (pin name, path) to file text, or None when the file is absent."""
    found = []
    for pin, path, needle in anchors:
        text = blobs.get((pin, path))
        if text is None:
            found.append(f"missing {pin}:{path}")
            continue
        count = text.count(needle)
        if count != 1:
            found.append(f"{pin}:{path} contains {needle!r} {count} times")
    return found


def self_test():
    blobs = {}
    for pin, path, needle in ANCHORS:
        blobs[(pin, path)] = blobs.get((pin, path), "before\n") + needle + "\nafter\n"
    if problems(blobs):
        raise SystemExit("self-test failed on a complete tree: " + "; ".join(problems(blobs)))
    broken = dict(blobs)
    pin, path, needle = ANCHORS[0]
    broken[(pin, path)] = "no anchor here"
    if len(problems(broken)) != 1:
        raise SystemExit("self-test failed to see a missing anchor")
    print(f"upstream self-test passed ({len(ANCHORS)} anchors)")


def _git(*args):
    return subprocess.check_output(["git", "--no-replace-objects", "-C", CACHE, *args])


def check_pins():
    if not (CACHE / ".git").is_dir():
        raise FileNotFoundError("No upstream cache. Run python tools/build.py --prepare")
    blobs = {}
    for pin, path, _needle in ANCHORS:
        rev = pins()[pin]
        try:
            blobs[(pin, path)] = _git("show", f"{rev}:{path}").decode("utf-8")
        except subprocess.CalledProcessError:
            blobs[(pin, path)] = None
    return problems(blobs)


def fetch_commit(sha):
    if not (CACHE / ".git").is_dir():
        subprocess.check_call(["git", "init", "-q", CACHE])
    subprocess.check_call(["git", "-C", CACHE, "fetch", "--no-tags", "--depth=1", UPSTREAM, sha])


def main(argv):
    if "--self-test" in argv:
        self_test()
        return 0
    print(f"upstream {UPSTREAM}")
    print(f"base {BASE}")
    print(f"jobs {JOBS}")
    print(f"anchors {len(ANCHORS)}")
    if "--against" in argv:
        sha = argv[argv.index("--against") + 1]
        fetch_commit(sha)
        blobs = {}
        for _pin, path, _needle in ANCHORS:
            try:
                blobs[("base", path)] = _git("show", f"{sha}:{path}").decode("utf-8")
                blobs[("jobs", path)] = blobs[("base", path)]
            except subprocess.CalledProcessError:
                blobs[("base", path)] = None
                blobs[("jobs", path)] = None
        found = problems(blobs)
    elif "--check" in argv:
        found = check_pins()
    else:
        print("Run with --self-test, --check, or --against <commit>.")
        return 0
    if found:
        print("\n".join(found))
        return 1
    print("anchors matched")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
