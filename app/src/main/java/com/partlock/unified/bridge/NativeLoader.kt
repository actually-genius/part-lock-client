package com.partlock.unified.bridge

import java.io.File

object NativeLoader {
    private const val TAG = "NativeLoader"

    @Volatile
    private var isLoaded = false
    private val lock = Any()

    fun loadLibrary(libName: String = "partlock") {
        if (isLoaded) return

        synchronized(lock) {
            if (isLoaded) return

            try {
                System.loadLibrary(libName)
                isLoaded = true
                logI("Successfully loaded native library '$libName' via System.loadLibrary")
                return
            } catch (e: UnsatisfiedLinkError) {
                logW("System.loadLibrary('$libName') failed: ${e.message}. Searching fallback paths...")
                // For desktop JVM unit tests (./gradlew test), attempt loading host-compiled .so directly
                val userDir = System.getProperty("user.dir") ?: "."
                val searchPaths = listOf(
                    "$userDir/rust/target/release/lib$libName.so",
                    "$userDir/rust/target/debug/lib$libName.so",
                    "$userDir/../rust/target/release/lib$libName.so",
                    "$userDir/../rust/target/debug/lib$libName.so",
                    "$userDir/../../rust/target/release/lib$libName.so",
                    "$userDir/../../rust/target/debug/lib$libName.so",
                    "rust/target/release/lib$libName.so",
                    "rust/target/debug/lib$libName.so",
                    "../rust/target/release/lib$libName.so",
                    "../rust/target/debug/lib$libName.so",
                    "../../rust/target/release/lib$libName.so",
                    "../../rust/target/debug/lib$libName.so"
                )

                for (path in searchPaths) {
                    val file = File(path).canonicalFile
                    if (file.exists()) {
                        try {
                            System.load(file.absolutePath)
                            isLoaded = true
                            logI("Successfully loaded native library '$libName' from fallback path: ${file.absolutePath}")
                            return
                        } catch (loadErr: Throwable) {
                            logW("Failed loading fallback path '$path': ${loadErr.message}")
                        }
                    }
                }

                logE("All native library loading paths exhausted for '$libName'", e)
                throw e
            } catch (t: Throwable) {
                logE("Unexpected error loading native library '$libName'", t)
                throw t
            }
        }
    }

    val isNativeLoaded: Boolean
        get() {
            if (!isLoaded) {
                try {
                    loadLibrary("partlock")
                } catch (_: Throwable) {
                    // Suppress throw on read; caller handles offline state
                }
            }
            return isLoaded
        }

    private fun logI(msg: String) {
        try {
            android.util.Log.i(TAG, msg)
        } catch (_: Throwable) {
            println("[$TAG] $msg")
        }
    }

    private fun logW(msg: String) {
        try {
            android.util.Log.w(TAG, msg)
        } catch (_: Throwable) {
            System.err.println("[$TAG] WARN: $msg")
        }
    }

    private fun logE(msg: String, t: Throwable?) {
        try {
            if (t != null) {
                android.util.Log.e(TAG, msg, t)
            } else {
                android.util.Log.e(TAG, msg)
            }
        } catch (_: Throwable) {
            System.err.println("[$TAG] ERROR: $msg ${t?.message ?: ""}")
        }
    }
}
