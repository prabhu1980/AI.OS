"""Add the AIOS QMUX character-device transport to the exact pinned iDroid kernel."""
from pathlib import Path


def apply(kernel_dir: Path):
    path = kernel_dir / "bsd.cpp"
    text = path.read_text(encoding="utf8")
    for key, before in [
        ('#include "torch.h"', '#include "aios_radio.h"\n'),
        ('  if (!strcmp(host_path, torch::kDevice))', '''
  if (aios_radio::channel(host_path)) {
    if (!identity::ios()) return Sys::fail(d::ENOENT_);
    return host(aios_radio::open_channel(path::root(), g_exe_path, host_path, lflags));
  }
'''),
        ('  if (r != 0 && errno == ENOENT && !strcmp(host_path, torch::kDevice))', '''
  if (r != 0 && errno == ENOENT && identity::ios() && aios_radio::channel(host_path)
      && aios_radio::carrier(g_exe_path)) {
    memset(&st, 0, sizeof st);
    st.st_mode = S_IFCHR | 0600;
    st.st_nlink = 1;
    st.st_ino = 0x5100 + aios_radio::channel(host_path);
    st.st_rdev = 0x5200 + aios_radio::channel(host_path);
    st.st_blksize = 4096;
    d::stat_from_linux(st, gp<d::stat64_>(out));
    return Sys::ok();
  }
'''),
        ('      if (!strcmp(hp, torch::kDevice)) {', '''
      if (aios_radio::channel(hp)) {
        if (!identity::ios() || !aios_radio::carrier(g_exe_path)) return Sys::fail(d::ENOENT_);
        return (amode & X_OK) ? Sys::fail(d::EACCES_) : Sys::ok();
      }
''')
    ]:
        if text.count(key) != 1:
            raise ValueError("Unexpected iDroid device dispatch at " + key)
        text = text.replace(key, before + key)
    path.write_text(text, encoding="utf8", newline="\n")
