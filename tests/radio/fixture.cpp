// SPDX-License-Identifier: GPL-3.0-or-later
#include <errno.h>
#include <fcntl.h>
#include <jni.h>

#include "aios_radio.h"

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
