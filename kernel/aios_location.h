// SPDX-License-Identifier: GPL-3.0-or-later
// The latest Android location fix, for /usr/libexec/idroid-location only.
// Layout matches that daemon's packed value: generation, zero, age_ms, then the fix.
// Other guest processes get an empty result. Coordinates are not logged.
#pragma once
#include <cstdint>
#include <cstdio>
#include <cstring>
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

inline Published read_file(const char* root) {
  Published published{};
  if (!root) return published;
  char path[512];
  if (std::snprintf(path, sizeof path, "%s/../aios-location.bin", root) <= 0) return published;
  int fd = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
  if (fd < 0) return published;
  Published got{};
  ssize_t n = read(fd, &got, sizeof got);
  close(fd);
  if (n != static_cast<ssize_t>(sizeof got) || got.generation == 0 || got.zero != 0) return published;
  if (!(got.latitude >= -90 && got.latitude <= 90 && got.longitude >= -180 && got.longitude <= 180))
    return published;
  if (!(got.horizontal_accuracy > 0)) return published;
  return got;
}
}  // namespace aios_location
