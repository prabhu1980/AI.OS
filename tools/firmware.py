# SPDX-License-Identifier: GPL-3.0-or-later
"""Build Android ARM64 fwprep from iDroid v0.8 with its upstream v17 job policy.

Only launchd.go and launchd_test.go come from tiann/iDroid#1627's merge.
Preparation, activation, identity and the rest of the program stay at v0.8.
No guest, IPSW, credentials or device are needed for the build or host tests.
"""
from pathlib import Path
import hashlib
import io
import os
import platform
import re
import shutil
import subprocess
import tarfile
import tempfile


ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT / "build/cache/upstream"
WORK = ROOT / "build/fw-study"
BASE = "5513f0fb126205b2e983ee9810548dd8be78907d"
TREE = "cea802a7467fe74ea70e3234aa8d31a70c44be46"
JOBS = "03b47fa93074ccf5f3d329d1106899e22150f652"
FILES = {"launchd.go": "94887f2691cd4a450bbbf9ba3a8258063069507e",
         "launchd_test.go": "2d9e76dfcee4fddeed88ff2be7676f879bb830ab"}
APFS = "github.com/blacktop/go-apfs"


def sources(dest):
    """Use pinned Git objects only. Never check out, edit or patch the source cache."""
    if not (REPO / ".git").is_dir():
        raise FileNotFoundError("Run python tools/build.py --prepare to cache iDroid")

    def git(*args):
        return subprocess.check_output(["git", "--no-replace-objects", "-c", "core.autocrlf=false",
                                        "-C", REPO, *args])

    if git("rev-parse", BASE + ":tools/fwprep").decode().strip() != TREE:
        raise ValueError("Unexpected base fwprep tree")
    # A shallow build cache can have the release pin without the later merge.
    if subprocess.call(["git", "--no-replace-objects", "-C", REPO, "cat-file", "-e", JOBS + "^{commit}"],
                       stderr=subprocess.DEVNULL):
        git("fetch", "--no-tags", "--depth=1", "https://github.com/tiann/iDroid.git", JOBS)
    raw = git("archive", "--format=tar", BASE, "tools/fwprep")
    with tarfile.open(fileobj=io.BytesIO(raw)) as archive:
        for entry in archive:
            if entry.isdir():
                continue
            if not entry.isfile() or not entry.name.startswith("tools/fwprep/") or ".." in Path(entry.name).parts:
                raise ValueError("Unexpected fwprep archive entry")
            target = dest / Path(entry.name).relative_to("tools/fwprep")
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.extractfile(entry).read())
    for name, sha in FILES.items():
        if git("rev-parse", JOBS + ":tools/fwprep/" + name).decode().strip() != sha:
            raise ValueError("Unexpected upstream job policy in " + name)
        (dest / name).write_bytes(git("cat-file", "blob", sha))


def _functions(path, *names):
    """Select complete top-level functions in the pinned sources, without rewriting them."""
    text = path.read_text(encoding="utf-8")
    functions = []
    for name in names:
        start = text.index("\nfunc " + name + "(") + 1
        end = text.index("\n}", start) + 2
        functions.append(text[start:end])
    return "\n".join(functions) + "\n"


def test_jobs(fw, env):
    """Run upstream synthetic launchd fixtures on the host, including Windows.

    The test-only package uses the exact plist readers, writers, pruning and
    migration functions. Its job runner excludes unrelated Android, dyld and
    macOS work that cannot run on the host. The APK uses the complete program.
    """
    host = fw.parent / "jobtest"
    host.mkdir()
    for name in ("go.sum", "go.mod"):
        shutil.copyfile(fw / name, host / name)
    labels = (fw / "launchd.go").read_text(encoding="utf-8")
    prefix, runner = labels.split("func jobCmd(")
    # Retain the real flag parsing and job operations, in their original order.
    start = runner[:runner.index("if isMac(*root)")]
    refresh = runner[runner.index("if err := disableDaemons("):runner.index("if err := refreshCachePatches(")]
    ensure = runner[runner.index("if err := ensureOwnJobs("):runner.index("if err := saveCPUOverlay(")]
    (host / "launchd.go").write_text(prefix + "func jobCmd(" + start + refresh + ensure
                                     + "return nil\n}\nfunc usage() { panic(\"invalid test flags\") }\n",
                                     encoding="utf-8")
    funcs = (_functions(fw / "data.go", "disableDaemons", "touch")
             + _functions(fw / "registry.go", "writeFileAtomic", "writeFileAtomicMode")
             + _functions(fw / "install.go", "writePlist"))
    (host / "support.go").write_text('package main\nimport ("bytes"; "os"; "path/filepath"; "time"; '
                                     '"github.com/blacktop/go-plist")\n' + funcs, encoding="utf-8")
    fixtures = _functions(fw / "launchd_test.go", "TestJobRepruneOldRoot", "repruneRoot",
                          "TestPruneKeepsOwnJobs", "TestPruneLaunchdCacheRebuildsZeroedOrMissing",
                          "TestWatchKeepsAccountServicesDisabled")
    (host / "jobs_test.go").write_text('package main\nimport ("bytes"; "os"; "path/filepath"; "reflect"; '
                                       '"strings"; "testing"; "github.com/blacktop/go-plist")\n' + fixtures,
                                       encoding="utf-8")
    # The upstream fixture checks all three eager triggers and the Mach service of each job.
    account = labels.split("var accountServiceLabels = []string{")[1].split("\n}")[0]
    names = set(re.findall(r'"(com\.apple\.[^"]+)"', account))
    on_demand = fixtures.split("onDemand := []string{")[1].split("\n\t}")[0]
    if len(names) < 14 or not all(f'"{name}"' in on_demand for name in names):
        raise ValueError("Incomplete account job migration coverage")
    def run_fixtures():
        return subprocess.run(["go", "test", "-count=1", "-v", "."], cwd=host, env=env,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")

    result = run_fixtures()
    # Windows indexers may briefly hold a newly closed fixture file. Retry the
    # entire suite once with new temporary roots only for a failed plist rename.
    if (os.name == "nt" and result.returncode
            and re.search(r"rename [^\n]*\.plist\.tmp-\d+ [^\n]*\.plist: .*?(denied|another process)",
                          result.stdout, re.IGNORECASE)):
        print("Retrying isolated fixtures after a Windows plist file lock", flush=True)
        result = run_fixtures()
    if result.returncode or result.stdout.count("--- PASS: TestJobRepruneOldRoot/") < 11:
        raise RuntimeError("Synthetic launchd fixture failed\n" + result.stdout[-3000:])
    print(f"Verified {len(names)} on-demand account jobs, fresh and legacy roots, cache recovery and watch exclusions",
          flush=True)


def build_firmware(overlay=None):
    """Return the verified fwprep path. An optional overlay receives a temporary source directory."""
    sdk = Path(os.environ.get("ANDROID_HOME") or Path.home() / "AppData/Local/Android/Sdk")
    ndk = Path(os.environ.get("ANDROID_NDK") or sdk / "ndk/28.2.13676358").resolve()
    host = platform.system().lower() + "-x86_64"
    clang = ndk / "toolchains/llvm/prebuilt" / host / "bin" / ("clang.exe" if os.name == "nt" else "clang")
    if not clang.is_file() or not shutil.which("go"):
        raise FileNotFoundError("fwprep needs Go 1.26+ and the Android NDK")
    if WORK.resolve() != WORK:
        raise ValueError("Unexpected firmware build directory")
    WORK.mkdir(parents=True, exist_ok=True)
    target = WORK / "libfwprep.so"
    with tempfile.TemporaryDirectory(dir=WORK) as tmp:
        stage = Path(tmp)
        fw, apfs = stage / "fwprep", stage / "apfs"
        sources(fw)
        if overlay:
            def fixed_sources():
                editable = set(FILES) | {"registry.go"}
                return {p.relative_to(fw): hashlib.sha256(p.read_bytes()).digest()
                        for p in fw.rglob("*") if p.is_file() and p.relative_to(fw).as_posix() not in editable}
            before = fixed_sources()
            overlay(fw)
            if fixed_sources() != before:
                raise ValueError("Only the launchd policy, its tests and registry.go may be overlaid")
        env = dict(os.environ, GOTOOLCHAIN="local", GOWORK="off", GOENV="off", CGO_ENABLED="0",
                   GOFLAGS="-mod=readonly", GOCACHE=str(WORK / "cache"), GOMODCACHE=str(WORK / "gomod"),
                   GIT_CEILING_DIRECTORIES=str(WORK), GOTMPDIR=tmp, TEMP=tmp, TMP=tmp, TMPDIR=tmp)
        for name in ("GOOS", "GOARCH"):
            env.pop(name, None)

        def go(*args):
            return subprocess.check_output(["go", *args], cwd=fw, env=env)

        # Mirror iDroid's with-apfs.sh. Only the private copy may be changed.
        checksum = (fw / "go.sum").read_bytes()
        go("mod", "download")
        go("mod", "verify")
        module = Path(go("list", "-m", "-f", "{{.Dir}}", APFS).decode().strip())
        if not module.resolve().is_relative_to(WORK / "gomod") or (fw / "go.sum").read_bytes() != checksum:
            raise ValueError("Unexpected fwprep dependency or checksum change")
        env["GOPROXY"] = "off"
        shutil.copytree(module, apfs, copy_function=shutil.copyfile)
        # Go's module cache is read-only. The private copy must be writable before the patch.
        for root, dirs, files in os.walk(apfs):
            os.chmod(root, 0o755)
            for name in files:
                os.chmod(Path(root) / name, 0o644)
        subprocess.run(["git", "apply", "--no-index", "--unidiff-zero", "--whitespace=error"],
                       input=(fw / "go-apfs.patch").read_bytes().replace(b"\r\n", b"\n"),
                       cwd=apfs, env=env, check=True)
        go("mod", "edit", "-replace=" + APFS + "=../apfs")
        test_jobs(fw, env)
        env.update(CGO_ENABLED="1", GOOS="android", GOARCH="arm64",
                   CC='"' + clang.as_posix() + '" --target=aarch64-linux-android29',
                   PATH=str(clang.parent) + os.pathsep + env["PATH"])
        binary = stage / "libfwprep.so"
        go("build", "-trimpath", "-buildvcs=false", "-ldflags=-s -w", "-o", binary, ".")
        data = binary.read_bytes()
        if (data[:6] != b"\x7fELF\x02\x01" or data[16:20] != b"\x03\x00\xb7\x00"
                or b"/system/bin/linker64" not in data):
            raise ValueError("Expected an Android ARM64 PIE executable")
        if any(p.encode() in data for p in (str(ROOT), ROOT.as_posix(), ndk.as_posix(), stage.as_posix())):
            raise ValueError("Local build path embedded in fwprep")
        binary.replace(target)
    print(target, hashlib.sha256(data).hexdigest(), flush=True)
    return target


if __name__ == "__main__":
    build_firmware()
