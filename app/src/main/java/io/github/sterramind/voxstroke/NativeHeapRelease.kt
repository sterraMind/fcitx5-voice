package io.github.sterramind.voxstroke

import android.util.Log

/**
 * Asks the Android native allocator to hand freed pages back to the kernel.
 *
 * `libvoxstrokeheap.so` answers with the purge mode it achieved:
 * 2 = `M_PURGE_ALL` (Android 14+), 1 = `M_PURGE`, 0 = not executed.
 * Loading and the JNI call both go through injectable functions so JVM unit tests
 * never touch the native library; any failure is logged and reported as 0.
 */
internal class NativeHeapRelease(
    private val load: () -> Unit = { System.loadLibrary(LIBRARY) },
    private val purge: () -> Int = { nativePurge() },
    private val log: (String, Throwable) -> Unit = { message, error -> Log.w(TAG, message, error) },
) {
    private var loaded = false

    fun release(): Int {
        if (!loaded) {
            try {
                load()
                loaded = true
            } catch (error: Throwable) {
                log("NATIVE_PURGE_LOAD_FAILED reason=${error.javaClass.simpleName}: ${error.message}", error)
                return 0
            }
        }
        return try {
            val mode = purge()
            if (mode == 2 || mode == 1) mode else 0
        } catch (error: Throwable) {
            log("NATIVE_PURGE_FAILED reason=${error.javaClass.simpleName}: ${error.message}", error)
            0
        }
    }

    companion object {
        private const val TAG = "VoxstrokeHeap"
        private const val LIBRARY = "voxstrokeheap"

        private val shared by lazy { NativeHeapRelease() }

        fun release(): Int = shared.release()

        @JvmStatic
        private external fun nativePurge(): Int
    }
}
