// Lets Kotlin ask the native allocator to hand freed pages back to the kernel.
//
// A released recognizer is gone from the allocator's books right away, but the
// pages it used can stay mapped until the allocator decides to release them.
// Android's malloc answers two requests for an immediate release: M_PURGE_ALL
// (API 34+) examines everything, M_PURGE (API 28+) does the shorter pass. Both
// are plain mallopt() options, so no allocator internals are touched here.

#include <android/api-level.h>
#include <jni.h>
#include <malloc.h>

extern "C" JNIEXPORT jint JNICALL
Java_io_github_sterramind_voxstroke_NativeHeapRelease_nativePurge(JNIEnv* /*env*/, jclass /*clazz*/) {
    // M_PURGE_ALL only exists on Android 14 (API 34); on older devices mallopt()
    // rejects the option, so skip the call entirely below that level.
    if (android_get_device_api_level() >= 34 && mallopt(M_PURGE_ALL, 0) == 1) return 2;
    if (mallopt(M_PURGE, 0) == 1) return 1;
    return 0;
}
