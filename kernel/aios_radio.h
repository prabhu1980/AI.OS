// SPDX-License-Identifier: GPL-3.0-or-later
// AIOS changes to iDroid's BSD device dispatch. Modelled on its open_haptic
// transport and the QMUX character device interface documented by OneiOS.
// The BSD and IOKit transports share packet channels. No physical baseband access.
#pragma once
#include <cerrno>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

namespace aios_radio {
inline int channel(const char* path) {
  if (!std::strcmp(path, "/dev/qmux1")) return 1;
  if (!std::strcmp(path, "/dev/qmux2")) return 2;
  return 0;
}

inline bool carrier(const char* exe) {
  return !std::strcmp(exe, "/System/Library/Frameworks/CoreTelephony.framework/Support/CommCenter")
      || !std::strcmp(exe, "/usr/sbin/CommCenter");
}

inline int open_channel(const char* root, const char* exe, const char* path, int flags) {
  const int n = channel(path);
  if (!n || !carrier(exe) || (flags & O_ACCMODE) != O_RDWR ||
      (flags & (O_TRUNC | O_APPEND | O_CREAT))) {
    errno = EACCES;
    return -1;
  }
  sockaddr_un addr{};
  addr.sun_family = AF_UNIX;
  const int len = std::snprintf(addr.sun_path, sizeof addr.sun_path, "%s/../aios-qmux%d.sock", root, n);
  if (len <= 0 || static_cast<size_t>(len) >= sizeof addr.sun_path) {
    errno = ENAMETOOLONG;
    return -1;
  }
  // Never wait for a full accept queue. Preserve one complete QMI message per write.
  int fd = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
  if (fd < 0) return -1;
  ucred peer{};
  socklen_t size = sizeof peer;
  int error = 0;
  if (connect(fd, reinterpret_cast<sockaddr*>(&addr), sizeof addr) < 0)
    error = errno;
  else if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &peer, &size) || size != sizeof peer ||
           peer.uid != getuid()) error = EACCES;
  else if (!(flags & O_NONBLOCK) && fcntl(fd, F_SETFL, 0) < 0) error = errno;
  if (!error) return fd;
  close(fd);
  errno = error;
  return -1;
}
}  // namespace aios_radio
