// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from iDroid's guest/location/idroid-location.m. The host fix arrives on
// net.aios.location. CLSimulationManager is the same private interface Xcode uses.
// The ad-hoc signature does not carry com.apple.locationd.simulation, so locationd
// may refuse this client. No phone boot has confirmed delivery. Coordinates are not logged.
#if __has_include(<CoreLocation/CoreLocation.h>)
#import <CoreLocation/CoreLocation.h>
#import <Foundation/Foundation.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdint.h>
#include <string.h>
#include <sys/sysctl.h>
#include <unistd.h>
#else
typedef unsigned int uint32_t;
typedef long long int64_t;
typedef unsigned long size_t;
typedef signed char BOOL;
enum { YES = 1, NO = 0 };
#ifndef nil
#define nil ((id)0)
#endif
#ifndef NULL
#define NULL ((void *)0)
#endif
__attribute__((objc_root_class))
@interface NSObject
+ (instancetype)alloc;
+ (instancetype)new;
+ (BOOL)instancesRespondToSelector:(SEL)selector;
+ (BOOL)respondsToSelector:(SEL)selector;
@end
@interface NSDate : NSObject
+ (instancetype)dateWithTimeIntervalSinceNow:(double)seconds;
@end
@interface NSString : NSObject
@end
extern void NSLog(NSString *format, ...);
extern id NSClassFromString(NSString *name);
typedef struct { double latitude; double longitude; } CLLocationCoordinate2D;
static inline CLLocationCoordinate2D CLLocationCoordinate2DMake(double latitude, double longitude) {
    CLLocationCoordinate2D coordinate = {latitude, longitude};
    return coordinate;
}
@interface CLLocation : NSObject
- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)coordinate
                          altitude:(double)altitude
                horizontalAccuracy:(double)horizontalAccuracy
                  verticalAccuracy:(double)verticalAccuracy
                            course:(double)course
                             speed:(double)speed
                         timestamp:(NSDate *)timestamp;
@end
@interface CLLocationManager : NSObject
+ (BOOL)locationServicesEnabled;
+ (void)setLocationServicesEnabled:(BOOL)enabled;
@end
@interface CLSimulationManager : NSObject
- (void)clearSimulatedLocations;
- (void)appendSimulatedLocation:(CLLocation *)location;
- (void)flush;
- (void)startLocationSimulation;
- (void)stopLocationSimulation;
@end
extern void *dlopen(const char *path, int mode);
extern int sysctlbyname(const char *name, void *oldp, size_t *oldlenp, void *newp, size_t newlen);
extern unsigned sleep(unsigned seconds);
extern int access(const char *path, int mode);
extern int open(const char *path, int flags, ...);
extern int close(int fd);
extern char *strerror(int errnum);
extern int *__error(void);
extern void *memset(void *dest, int value, size_t length);
#define errno (*__error())
enum { RTLD_NOW = 2, F_OK = 0, O_WRONLY = 1, O_CREAT = 0x200, O_CLOEXEC = 0x1000000, ENOENT = 2 };
#endif

static const char kEnabledMark[] = "/private/var/db/aios-location-enabled";
static const int64_t kMaxFirstAgeMs = 2 * 60 * 1000;

struct __attribute__((packed)) Fix {
    double latitude, longitude;
    float altitude, horizontal_accuracy, vertical_accuracy, speed, course;
};
struct __attribute__((packed)) Value {
    uint32_t generation, zero;
    int64_t age_ms;
    struct Fix fix;
};
_Static_assert(sizeof(struct Value) == 52, "net.aios.location layout");

static BOOL read_fix(struct Value *value) {
    size_t length = sizeof *value;
    memset(value, 0, sizeof *value);
    if (sysctlbyname("net.aios.location", value, &length, NULL, 0) != 0 || length != sizeof *value)
        return NO;
    if (value->generation == 0 || value->zero != 0) {
        errno = ENOENT;
        return NO;
    }
    return YES;
}

static void enable_once(void) {
    if (access(kEnabledMark, F_OK) == 0) return;
    if (![CLLocationManager locationServicesEnabled] &&
        [CLLocationManager respondsToSelector:@selector(setLocationServicesEnabled:)]) {
        [CLLocationManager setLocationServicesEnabled:YES];
        NSLog(@"AIOS location: Location Services %@",
              [CLLocationManager locationServicesEnabled] ? @"read as on" : @"still read as off");
    }
    int fd = open(kEnabledMark, O_WRONLY | O_CREAT | O_CLOEXEC, 0644);
    if (fd >= 0) close(fd);
}

static CLLocation *location_of(const struct Value *value) {
    const struct Fix *fix = &value->fix;
    CLLocationCoordinate2D coordinate = CLLocationCoordinate2DMake(fix->latitude, fix->longitude);
    const BOOL has_altitude = __builtin_isfinite(fix->altitude);
    NSDate *when = [NSDate dateWithTimeIntervalSinceNow:-(double)(value->age_ms > 0 ? value->age_ms : 0) / 1000.0];
    return [[CLLocation alloc] initWithCoordinate:coordinate
                                         altitude:has_altitude ? fix->altitude : 0
                               horizontalAccuracy:fix->horizontal_accuracy
                                 verticalAccuracy:has_altitude && fix->vertical_accuracy > 0 ? fix->vertical_accuracy : -1
                                           course:fix->course >= 0 ? fix->course : -1
                                            speed:fix->speed >= 0 ? fix->speed : -1
                                        timestamp:when];
}

int main(void) {
    @autoreleasepool {
        if (!dlopen("/System/Library/Frameworks/CoreLocation.framework/CoreLocation", RTLD_NOW)) {
            NSLog(@"AIOS location: Core Location is unavailable");
            return 0;
        }
        Class manager_class = NSClassFromString(@"CLSimulationManager");
        if (!manager_class || ![manager_class instancesRespondToSelector:@selector(appendSimulatedLocation:)]) {
            NSLog(@"AIOS location: this Core Location has no simulation client");
            return 0;
        }
        CLSimulationManager *simulation = [manager_class new];
        uint32_t sent = 0;
        BOOL said_waiting = NO;
        for (;;) {
            @autoreleasepool {
                struct Value value;
                memset(&value, 0, sizeof value);
                errno = 0;
                const BOOL have = read_fix(&value);
                const BOOL fresh = have && value.age_ms >= 0 && value.age_ms <= kMaxFirstAgeMs;
                if (fresh) {
                    if (value.generation != sent) {
                        if (!sent) {
                            enable_once();
                            [simulation stopLocationSimulation];
                            NSLog(@"AIOS location: simulating a host fix");
                        }
                        [simulation clearSimulatedLocations];
                        [simulation appendSimulatedLocation:location_of(&value)];
                        [simulation flush];
                        [simulation startLocationSimulation];
                        sent = value.generation;
                        said_waiting = NO;
                    }
                } else if (sent && (!have ? errno == ENOENT : YES)) {
                    [simulation stopLocationSimulation];
                    [simulation clearSimulatedLocations];
                    [simulation flush];
                    sent = 0;
                    if (!said_waiting) NSLog(@"AIOS location: host fix withdrawn");
                    said_waiting = YES;
                } else if (!sent && !said_waiting) {
                    NSLog(errno == ENOENT || value.age_ms > kMaxFirstAgeMs
                          ? @"AIOS location: no current host fix"
                          : @"AIOS location: cannot read the host fix");
                    said_waiting = YES;
                }
            }
            sleep(1);
        }
    }
}
