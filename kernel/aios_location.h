// SPDX-License-Identifier: GPL-3.0-or-later
// The latest Android location fix, for /usr/libexec/idroid-location only.
// The file is the daemon's 52-byte value plus the host boot time of the write.
// age_ms returned to the daemon includes the time the file has sat unread.
// Other guest processes get an empty result. Coordinates are not logged.
#pragma once
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <unistd.h>

namespace aios_location {
struct Published {
  uint32_t generation;
  uint32_t zero;
  int64_t age_ms;
  double latitude, longitude;
  float altitude, horizontal_accuracy, vertical_accuracy, speed, course;
} __attribute__((packed));
static_assert(sizeof(Published) == 52, "location fix layout");

inline bool reader(const char* exe) {
  return exe && !std::strcmp(exe, "/usr/libexec/idroid-location");
}

struct Record {
  Published published;
  int64_t published_boot_ns;
} __attribute__((packed));
static_assert(sizeof(Record) == 60, "location record");

inline int64_t boot_ns() {
  timespec now{};
  if (clock_gettime(CLOCK_BOOTTIME, &now) != 0 || now.tv_sec < 0 || now.tv_nsec < 0) return -1;
  if (now.tv_sec > (INT64_C(0x7fffffffffffffff) / 1000000000)) return -1;
  return static_cast<int64_t>(now.tv_sec) * 1000000000 + static_cast<int64_t>(now.tv_nsec);
}

inline Published read_file(const char* root) {
  Published published{};
  if (!root) return published;
  char path[512];
  if (std::snprintf(path, sizeof path, "%s/../aios-location.bin", root) <= 0) return published;
  int fd = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
  if (fd < 0) return published;
  Record stored{};
  ssize_t n = read(fd, &stored, sizeof stored);
  close(fd);
  Published& got = stored.published;
  if (n != static_cast<ssize_t>(sizeof stored) || got.generation == 0 || got.zero != 0) return published;
  if (!(got.latitude >= -90 && got.latitude <= 90 && got.longitude >= -180 && got.longitude <= 180))
    return published;
  if (!(got.horizontal_accuracy > 0) || got.age_ms < 0 || stored.published_boot_ns < 0) return published;
  int64_t now = boot_ns();
  // A backwards boot clock means this file is from another boot. Do not serve it.
  if (now < stored.published_boot_ns) return published;
  int64_t elapsed_ms = (now - stored.published_boot_ns) / 1000000;
  if (elapsed_ms > INT64_C(0x7fffffffffffffff) - got.age_ms) return published;
  got.age_ms += elapsed_ms;
  if (got.age_ms > 120000) return published;
  return got;
}
}  // namespace aios_location
