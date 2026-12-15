# SPDX-License-Identifier: GPL-3.0-or-later
"""Build iDroid's pinned Android ARM64 ikernel with AIOS source changes.

Run python tools/build.py --prepare once to fill the source cache. This script
never updates the checkout or modifies the app's generated source tree.
"""
import hashlib
import io
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import sys
import tarfile
import tempfile


ROOT = Path(__file__).resolve().parents[1]
REV = "5513f0fb126205b2e983ee9810548dd8be78907d"
REPO = ROOT / "build/cache/upstream"
WORK = ROOT / "build/radio-compile"


def sources(dest):
    def git(*args):
        return subprocess.check_output(["git", "--no-replace-objects", "-C", REPO, *args])

    if not (REPO / ".git").is_dir():
        raise FileNotFoundError("Missing iDroid cache. Run python tools/build.py --prepare")
    for name, expected in {"kernel": "321a3c2b0ec40fc2aece2944013cc39e57bf7ed9",
                           "CMakeLists.txt": "9b1fd913601cdc3943c1790ec9e12415e063b8d0"}.items():
        if git("rev-parse", REV + ":" + name).decode().strip() != expected:
            raise ValueError("Unexpected upstream " + name)
    data = git("archive", "--format=tar", REV, "kernel", "CMakeLists.txt")
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        for member in archive:
            if member.isdir():
                continue
            if (not member.isfile() or ".." in Path(member.name).parts or
                    not (member.name == "CMakeLists.txt" or member.name.startswith("kernel/"))):
                raise ValueError("Unexpected kernel archive member")
            path = dest / member.name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(archive.extractfile(member).read())
    kernel_dir = dest / "kernel"
    if (ROOT / "kernel").is_dir():
        shutil.copytree(ROOT / "kernel", kernel_dir, dirs_exist_ok=True)
    hook = ROOT / "tools/kernel_overlay.py"
    if hook.is_file():
        runpy.run_path(str(hook))["apply"](kernel_dir)


def build_kernel():
    sdk = Path(os.environ.get("ANDROID_HOME") or Path.home() / "AppData/Local/Android/Sdk")
    ndk = Path(os.environ.get("ANDROID_NDK") or sdk / "ndk/28.2.13676358").resolve()
    cmake_dir = sdk / "cmake/3.22.1/bin"
    exe = ".exe" if os.name == "nt" else ""
    cmake = cmake_dir / ("cmake" + exe)
    ninja = cmake_dir / ("ninja" + exe)
    toolchain = ndk / "build/cmake/android.toolchain.cmake"
    for tool in (cmake, ninja, toolchain):
        if not tool.is_file():
            raise FileNotFoundError("Missing build dependency " + str(tool))
    if WORK.resolve() != WORK:
        raise ValueError("Invalid kernel build directory")
    WORK.mkdir(parents=True, exist_ok=True)
    target = WORK / "libikernel.so"
    log = WORK / "build.log"
    with tempfile.TemporaryDirectory(dir=WORK) as temp, log.open("wb") as stream:
        src = Path(temp) / "src"
        out = Path(temp) / "obj"
        sources(src)
        # Match upstream scripts/build.sh. Strip debug information and remap
        # __FILE__ so builds never include the workstation's path in the APK.
        flags = f'-ffile-prefix-map="{src.as_posix()}"=.'
        def run(*args):
            if subprocess.call(args, stdout=stream, stderr=subprocess.STDOUT):
                stream.flush()
                print("\n".join(log.read_text(errors="replace").splitlines()[-18:]), file=sys.stderr)
                raise RuntimeError("ikernel build failed. See " + str(log))
        run(cmake, "-S", src, "-B", out, "-G", "Ninja", f"-DCMAKE_MAKE_PROGRAM={ninja.as_posix()}",
            "-DCMAKE_BUILD_TYPE=RelWithDebInfo", f"-DCMAKE_TOOLCHAIN_FILE={toolchain.as_posix()}",
            "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-33",
            f"-DCMAKE_CXX_FLAGS={flags}", f"-DCMAKE_ASM_FLAGS={flags}",
            "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--strip-debug,-z,max-page-size=16384")
        run(cmake, "--build", out, "--target", "ikernel", "--parallel",
            os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", str(min(6, os.cpu_count() or 1))))
        binary = out / "ikernel"
        data = binary.read_bytes()
        if data[:6] != b"\x7fELF\x02\x01" or data[16:20] != b"\x02\x00\xb7\x00":
            raise ValueError("Expected an Android ARM64 executable")
        if any(p.encode() in data for p in (str(ROOT), ROOT.as_posix(), src.as_posix(), ndk.as_posix())):
            raise ValueError("Local build path embedded in ikernel")
        binary.replace(target)
    print(target, hashlib.sha256(data).hexdigest(), flush=True)
    return target


if __name__ == "__main__":
    build_kernel()
