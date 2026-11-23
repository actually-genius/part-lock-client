package com.partlock.unified

import com.partlock.unified.bridge.NativeUnifiedBridge
import org.junit.Assert.*
import org.junit.Test

class NativeUnifiedBridgeTest {

    @Test
    fun testNativeDomInit() {
        val handle = NativeUnifiedBridge.nativeDomInit("/tmp")
        assertEquals(1L, handle)
    }

    @Test
    fun testNativeDomGenerateKeyPair() {
        val keyPairJson = NativeUnifiedBridge.nativeDomGenerateKeyPair()
        assertNotNull(keyPairJson)
        assertFalse("Key pair generation should not return error: $keyPairJson", keyPairJson.contains("error"))
        assertTrue("Must contain public_key: $keyPairJson", keyPairJson.contains("public_key") || keyPairJson.contains("publicKey"))
        assertTrue("Must contain private_key: $keyPairJson", keyPairJson.contains("private_key") || keyPairJson.contains("privateKey"))
    }

    @Test
    fun testNativeSubInit() {
        val handle = NativeUnifiedBridge.nativeSubInit("/tmp", "http://localhost:3000", "dev_sub_123")
        assertEquals(1L, handle)
    }

    @Test
    fun testNativeSubComputeInventoryHash() {
        val appsJson = """[{"packageName":"com.example.app","label":"App"}]"""
        val hash = NativeUnifiedBridge.nativeSubComputeInventoryHash(appsJson)
        assertNotNull(hash)
        assertFalse("Hash must not contain error: $hash", hash.contains("error"))
        assertEquals(64, hash.length)
    }

    @Test
    fun testNativeSubClampLockDuration72Hours() {
        // 100 hours in milliseconds: 100 * 3600 * 1000 = 360,000,000 ms
        val hundredHours = 100L * 3600L * 1000L
        val clamped = NativeUnifiedBridge.nativeSubClampLockDuration(hundredHours)
        val seventyTwoHours = 72L * 3600L * 1000L // 259,200,000 ms
        assertEquals("Lock duration exceeding 72h must be clamped to 72h (259,200,000 ms)", seventyTwoHours, clamped)

        // 1 hour should remain 1 hour
        val oneHour = 3600L * 1000L
        assertEquals(oneHour, NativeUnifiedBridge.nativeSubClampLockDuration(oneHour))
    }
}
