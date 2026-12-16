# SPDX-License-Identifier: GPL-3.0-or-later
"""Apply the AIOS overlays to a tiann/iDroid commit in a temporary directory.

AIOS does not vendor iDroid. The build fetches the pinned commits into
build/cache/upstream and patches a private copy. This script does that patch
on a throwaway tree so a newer commit can be tried before the pin moves.
A failure is an overlay hook the commit no longer contains. The pin is not changed.
"""
from pathlib import Path
import io
import subprocess
import sys
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
UPSTREAM = "https://github.com/tiann/iDroid.git"
# iDroid v0.8. launchd.go and launchd_test.go come from the later jobs merge.
BASE = "5513f0fb126205b2e983ee9810548dd8be78907d"
JOBS = "03b47fa93074ccf5f3d329d1106899e22150f652"
CACHE = ROOT / "build/cache/upstream"
JOB_FILES = ("launchd.go", "launchd_test.go")


def pins():
    return BASE, JOBS


def ensure_commit(sha):
    """Fetch one commit into the cache. A missing object is not an incompatible file."""
    CACHE.parent.mkdir(parents=True, exist_ok=True)
    if not (CACHE / ".git").is_dir():
        subprocess.check_call(["git", "init", "-q", CACHE])
    probe = subprocess.call(
        ["git", "--no-replace-objects", "-C", CACHE, "cat-file", "-e", sha + "^{commit}"],
        stderr=subprocess.DEVNULL)
    if probe != 0:
        subprocess.check_call(
            ["git", "-C", CACHE, "fetch", "--no-tags", "--depth=1", UPSTREAM, sha])


def _git(*args):
    return subprocess.check_output(["git", "--no-replace-objects", "-C", CACHE, *args])


def _has(sha, path):
    return subprocess.call(
        ["git", "--no-replace-objects", "-C", CACHE, "cat-file", "-e", f"{sha}:{path}"],
        stderr=subprocess.DEVNULL) == 0


def extract(dest, base, jobs):
    """Place the base tree in dest and the jobs commit's launchd files over it."""
    data = _git("archive", "--format=tar", base, "app", "kernel", "tools/fwprep")
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        for member in archive:
            if not member.isfile() or ".." in Path(member.name).parts:
                continue
            target = dest / member.name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.extractfile(member).read())
    fw = dest / "tools/fwprep"
    for name in JOB_FILES:
        blob = _git("show", f"{jobs}:tools/fwprep/{name}")
        (fw / name).write_bytes(blob)


def apply_all(root):
    """Run every build-time overlay. The first missing hook raises ValueError."""
    from overlay import overlay
    from kernel_overlay import apply as kernel_apply
    from services import apply as service_apply
    kernel_apply(root / "kernel")
    service_apply(root / "tools/fwprep")
    overlay(root / "app")


def dry_run(base, jobs):
    ensure_commit(base)
    if jobs != base:
        ensure_commit(jobs)
    with tempfile.TemporaryDirectory(prefix="aios-upstream-") as tmp:
        root = Path(tmp)
        extract(root, base, jobs)
        try:
            apply_all(root)
        except Exception as failure:
            return [f"{type(failure).__name__}: {failure}"]
    return []


def self_test():
    if pins() != (BASE, JOBS):
        raise SystemExit("self-test lost a pin")
    with tempfile.TemporaryDirectory(prefix="aios-upstream-empty-") as tmp:
        root = Path(tmp)
        (root / "app").mkdir()
        (root / "kernel").mkdir()
        (root / "tools/fwprep").mkdir(parents=True)
        try:
            apply_all(root)
        except (ValueError, FileNotFoundError, OSError) as failure:
            if not str(failure):
                raise SystemExit("self-test swallowed the overlay error")
        else:
            raise SystemExit("self-test accepted an empty tree")
    print("upstream self-test passed (empty tree is rejected; --check applies the real overlays)")


def main(argv):
    if "--self-test" in argv:
        self_test()
        return 0
    print(f"upstream {UPSTREAM}")
    print(f"base {BASE}")
    print(f"jobs {JOBS}")
    if "--against" in argv:
        sha = argv[argv.index("--against") + 1]
        ensure_commit(sha)
        jobs = sha if _has(sha, "tools/fwprep/launchd.go") else JOBS
        if jobs != sha:
            print(f"jobs stay at {JOBS}; {sha} has no launchd.go")
        found = dry_run(sha, jobs)
    elif "--check" in argv:
        found = dry_run(BASE, JOBS)
    else:
        print("Run with --self-test, --check, or --against <commit>.")
        print("--check fetches both pins if the cache does not have them, then applies every overlay.")
        return 0
    if found:
        print("\n".join(found))
        return 1
    print("overlays applied")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
