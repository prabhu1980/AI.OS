// SPDX-License-Identifier: GPL-3.0-or-later
// Guest ABI reference (service names, properties and selectors):
// https://github.com/akshaynexus/OneiOS/blob/5af86cb168bba558d92092a32f4f5e7e459336e1/runtime/ikernel/src/baseband.rs
// AIOS implements synchronous QMUX packets only, on its own app-private sockets.
#pragma once
#include "aios_radio.h"
#include <cstdint>
#include <mutex>
#include <new>
#include <sys/stat.h>

namespace aios_pci {
struct Service {
  const char *name, *cls, *client, *path;
};
// AppleIPAppender exists so cellular CommCenter does not crash on a null data-path
// service before it opens QMUX. Filter offload stays unsupported: there is no
// packet accelerator and no Apple baseband firmware behind this node.
constexpr Service services[] = {
  {"AppleBasebandPCIControl", "AppleBasebandPCIControl", "AppleBasebandPCIControlUserClient", nullptr},
  {"qmux1", "AppleBasebandPCIInterface", "AppleBasebandPCIUserClient", "/dev/qmux1"},
  {"qmux2", "AppleBasebandPCIInterface", "AppleBasebandPCIUserClient", "/dev/qmux2"},
  {"AppleIPAppender", "AppleIPAppender", "AppleIPAppenderUserClient", nullptr},
};
constexpr int kCount = sizeof(services) / sizeof(services[0]);

inline bool available(const char* root, const char* exe) {
  if (!aios_radio::carrier(exe)) return false;
  for (int n = 1; n <= 2; ++n) {
    char path[sizeof(sockaddr_un::sun_path)];
    const auto len = std::snprintf(path, sizeof path, "%s/../aios-qmux%d.sock", root, n);
    struct stat st{};
    if (len <= 0 || static_cast<size_t>(len) >= sizeof path || lstat(path, &st) ||
        !S_ISSOCK(st.st_mode) || st.st_uid != getuid()) return false;
  }
  return true;
}

// Keep a single owner for each interface. All transfers are nonblocking, including
// when an Android activity is pausing or a channel was closed during a read.
constexpr int32_t bad = static_cast<int32_t>(0xe00002c2);
constexpr int32_t unsupported = static_cast<int32_t>(0xe00002c7);
constexpr int32_t not_ready = static_cast<int32_t>(0xe00002d8);
constexpr int32_t busy = static_cast<int32_t>(0xe00002c5);
constexpr int32_t no_space = static_cast<int32_t>(0xe00002db);
constexpr int32_t offline = static_cast<int32_t>(0xe00002c0);
class Interface {
  std::mutex lock;
  bool opened = false;
  uint64_t owner = 0;
  int fd = -1;

  void reset() {
    if (fd >= 0) ::close(fd);
    fd = -1;
    opened = false;
  }
  int32_t failed() {
    if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) return not_ready;
    reset();
    return offline;
  }
 public:
  void after_fork() {
    new (&lock) std::mutex();
    reset();
  }
  void release(uint64_t id) {
    std::lock_guard<std::mutex> hold(lock);
    if (opened && owner == id) reset();
  }
  int32_t call(const Service& s, const char* root, const char* exe, uint64_t id,
               uint32_t op, const void* input, size_t size, void* output, uint32_t& capacity) {
    const auto max = capacity;
    capacity = 0;
    if (!aios_radio::carrier(exe)) return offline;
    // QMUX channels only implement open, close, write and read.
    // The control node also answers later selectors with a simulated boot stage
    // so CommCenter can leave "waiting for kOnline". That acknowledgement is not
    // a power switch for Apple baseband firmware, and it does not enable RF.
    // AppleIPAppender stays unsupported past open/close.
    if (s.path ? op > 3 : (op > 1 && std::strcmp(s.cls, "AppleBasebandPCIControl") != 0))
      return unsupported;
    std::lock_guard<std::mutex> hold(lock);
    if (op == 0) {
      if (opened) return busy;
      if (!available(root, exe)) return offline;
      if (s.path) {
        fd = aios_radio::open_channel(root, exe, s.path, O_RDWR | O_NONBLOCK);
        if (fd < 0) return offline;
      }
      owner = id;
      opened = true;
      return 0;
    }
    if (!opened || owner != id) return not_ready;
    if (op == 1) { reset(); return 0; }
    if (!s.path) {
      // bootstage 3: the virtual modem is already online. Four little-endian bytes.
      if (output && max >= 4) {
        auto bytes = static_cast<uint8_t*>(output);
        bytes[0] = 3;
        bytes[1] = bytes[2] = bytes[3] = 0;
        capacity = 4;
      }
      return 0;
    }
    if (op == 2) {
      if (!input || size < 12 || size > 4096) return bad;
      auto data = static_cast<const uint8_t*>(input);
      if (data[0] != 1 || 1u + data[1] + (data[2] << 8) != size || data[3] != 0) return bad;
      auto sent = send(fd, input, size, MSG_DONTWAIT | MSG_NOSIGNAL);
      if (sent < 0) return failed();
      if (static_cast<size_t>(sent) == size) return 0;
    } else {
      if (!output || max == 0) return bad;
      uint8_t prefix = 0;
      auto count = recv(fd, &prefix, 1, MSG_DONTWAIT | MSG_PEEK | MSG_TRUNC);
      if (count < 0) return failed();
      if (count > max) return no_space; // Do not consume a packet on a short read.
      if (count > 0 && count <= 4096 && prefix == 1) {
        auto got = recv(fd, output, max, MSG_DONTWAIT);
        if (got < 0) return failed();
        if (got == count) { capacity = static_cast<uint32_t>(got); return 0; }
      }
    }
    reset();
    return offline;
  }
};
}  // namespace aios_pci
