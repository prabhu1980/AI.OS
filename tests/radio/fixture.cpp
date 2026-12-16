// SPDX-License-Identifier: GPL-3.0-or-later
#include <errno.h>
#include <fcntl.h>
#include <jni.h>

#include "aios_pci.h"

// Exercise the same synchronous IOKit endpoint class as the ARM64 kernel.
// The real registry and Apple clients still require the ARM64 phone.
static bool exchange(const char* root) {
    using namespace aios_pci;
    const char* exe = "/System/Library/Frameworks/CoreTelephony.framework/Support/CommCenter";
    const char* other = "/System/Library/CoreServices/SpringBoard.app/SpringBoard";
    if (available(root, other) || !available(root, exe)) return false;
    Interface controller;
    uint32_t len = 0;
    if (controller.call(services[0], root, exe, 1, 0, nullptr, 0, nullptr, len) != 0) return false;
    controller.release(1);
    for (int i = 1; i <= 2; ++i) {
        Interface channel;
        const auto& s = services[i];
        const uint8_t request[] = {1,11,0,0,0,0,0,0x80,0x21,0,0,0};
        const uint8_t reply[] = {1,52,0,128,0,0,1,128,33,0,41,0,2,4,0,0,0,0,0,1,31,0,6,
                0,0,0,1,0,2,0,0,1,0,3,0,0,1,0,5,0,0,1,0,9,0,0,1,0,11,0,0,1,0};
        uint8_t buf[64]{};
        auto call = [&](int owner, int op, uint32_t max = 0) {
            len = max;
            return channel.call(s, root, exe, owner, op, op == 2 ? request : nullptr,
                                op == 2 ? sizeof request : 0, buf, len);
        };
        if (call(1, 2) != not_ready || call(1, 0) || call(2, 0) != busy ||
            call(2, 2) != not_ready || call(1, 5) != unsupported || call(1, 2)) return false;
        int32_t rc = not_ready;
        for (int retry = 0; retry < 500 && rc == not_ready; ++retry) {
            rc = call(1, 3, 4);
            if (rc == not_ready) usleep(5000);
        }
        if (rc != no_space || call(1, 3, sizeof buf) || len != sizeof reply ||
            memcmp(buf, reply, sizeof reply) != 0 || call(1, 1) || call(1, 2) != not_ready)
            return false;
    }
    return true;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_aios_mobile_MainActivity_testPci(JNIEnv* env, jclass, jstring root) {
    const char* directory = env->GetStringUTFChars(root, nullptr);
    if (!directory) return JNI_FALSE;
    bool ok = exchange(directory);
    env->ReleaseStringUTFChars(root, directory);
    return ok;
}

// Invoke the guest kernel's actual channel opener. The fixture never opens a
// physical device or supplies a phone number to native code.
extern "C" JNIEXPORT jint JNICALL
Java_dev_aios_mobile_MainActivity_openChannel(JNIEnv* env, jclass, jstring root,
                                             jint channel, jboolean authorized) {
    if (!root || (channel != 1 && channel != 2)) return -EINVAL;
    const char* directory = env->GetStringUTFChars(root, nullptr);
    if (!directory) return -ENOMEM;
    const char* exe = authorized
        ? "/System/Library/Frameworks/CoreTelephony.framework/Support/CommCenter"
        : "/System/Library/CoreServices/SpringBoard.app/SpringBoard";
    const char* path = channel == 1 ? "/dev/qmux1" : "/dev/qmux2";
    errno = 0;
    int fd = aios_radio::open_channel(directory, exe, path, O_RDWR | O_CLOEXEC);
    int error = errno;
    env->ReleaseStringUTFChars(root, directory);
    return fd >= 0 ? fd : -(error ? error : EIO);
}
