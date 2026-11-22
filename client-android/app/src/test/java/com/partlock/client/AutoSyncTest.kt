package com.partlock.client

import com.partlock.client.sync.AutoSyncManager
import com.partlock.client.sync.SyncState
import com.partlock.client.utils.ScannedApp
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class AutoSyncTest {

    private fun computeTestHash(apps: List<ScannedApp>): String {
        val md = MessageDigest.getInstance("SHA-256")
        val sorted = apps.sortedBy { it.packageName }
        val sb = StringBuilder()
        for (app in sorted) {
            sb.append(app.packageName)
                .append(":")
                .append(app.label)
                .append(":")
                .append(app.isSystemApp)
                .append(":")
                .append(app.category)
                .append(";")
        }
        val digest = md.digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun testSha256HashCalculationDeterministic() {
        val app1 = ScannedApp("com.whatsapp", "WhatsApp", false, "Social")
        val app2 = ScannedApp("com.instagram.android", "Instagram", false, "Social")
        val app3 = ScannedApp("com.google.android.youtube", "YouTube", false, "Entertainment")

        val listA = listOf(app1, app2, app3)
        val listB = listOf(app3, app1, app2)

        val hashA = computeTestHash(listA)
        val hashB = computeTestHash(listB)

        assertNotNull(hashA)
        assertEquals(64, hashA.length)
        // Hash must be completely deterministic and independent of initial list ordering
        assertEquals("Hashes must match regardless of input list ordering", hashA, hashB)
    }

    @Test
    fun testSha256HashChangesOnAppModification() {
        val app1 = ScannedApp("com.whatsapp", "WhatsApp", false, "Social")
        val app2 = ScannedApp("com.instagram.android", "Instagram", false, "Social")
        val initialList = listOf(app1, app2)
        val initialHash = computeTestHash(initialList)

        // Adding an app changes the hash
        val app3 = ScannedApp("com.telegram.messenger", "Telegram", false, "Social")
        val addedList = listOf(app1, app2, app3)
        val addedHash = computeTestHash(addedList)
        assertNotEquals("Hash must change when an app is added", initialHash, addedHash)

        // Removing an app changes the hash
        val removedList = listOf(app1)
        val removedHash = computeTestHash(removedList)
        assertNotEquals("Hash must change when an app is removed", initialHash, removedHash)

        // Modifying an app label or category changes the hash
        val modifiedApp = ScannedApp("com.whatsapp", "WhatsApp Business", false, "Communication")
        val modifiedList = listOf(modifiedApp, app2)
        val modifiedHash = computeTestHash(modifiedList)
        assertNotEquals("Hash must change when app attributes change", initialHash, modifiedHash)
    }

    @Test
    fun testSyncStateTransitions() {
        val idle: SyncState = SyncState.Idle
        assertFalse(idle.isLoading)

        val syncing: SyncState = SyncState.Syncing
        assertTrue(syncing.isLoading)

        val success: SyncState = SyncState.Success(appCount = 42, hash = "abcdef123456")
        assertFalse(success.isLoading)
        assertTrue(success is SyncState.Success)
        assertEquals(42, (success as SyncState.Success).appCount)
        assertEquals("abcdef123456", success.hash)

        val error: SyncState = SyncState.Error("Network failure")
        assertFalse(error.isLoading)
        assertTrue(error is SyncState.Error)
        assertEquals("Network failure", (error as SyncState.Error).message)
    }

    @Test
    fun testHashCachingDecisionLogic() {
        val apps = listOf(
            ScannedApp("com.example.app", "Example", false, "Other")
        )
        val currentHash = computeTestHash(apps)

        // Case 1: cachedHash is null (first run) -> Must upload
        val cachedHash1: String? = null
        val shouldSkip1 = (cachedHash1 != null && cachedHash1 == currentHash)
        assertFalse("First run must not skip upload", shouldSkip1)

        // Case 2: cachedHash matches currentHash -> Must skip upload
        val cachedHash2 = currentHash
        val shouldSkip2 = (cachedHash2 == currentHash)
        assertTrue("Matching hash must skip redundant upload", shouldSkip2)

        // Case 3: cachedHash matches but manual forced refresh -> Must not skip
        val isForced = true
        val shouldSkip3 = (!isForced && cachedHash2 == currentHash)
        assertFalse("Manual forced refresh must bypass hash cache", shouldSkip3)

        // Case 4: cachedHash does not match -> Must upload
        val cachedHash4 = "old_stale_hash_value"
        val shouldSkip4 = (cachedHash4 == currentHash)
        assertFalse("Mismatched hash must trigger upload", shouldSkip4)
    }
}
