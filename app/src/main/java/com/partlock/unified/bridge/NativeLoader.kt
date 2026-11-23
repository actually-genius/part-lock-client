package com.partlock.unified.bridge

import java.io.File

object NativeLoader {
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
                return
            } catch (e: UnsatisfiedLinkError) {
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
                            return
                        } catch (_: Throwable) {
                            // Continue searching alternate paths
                        }
                    }
                }

                throw e
            }
        }
    }

    val isNativeLoaded: Boolean
        get() = isLoaded
}
