package com.partlock.unified.profile

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class ProfileManager(private val prefs: SharedPreferences) {

    private val gson = Gson()
    private val lock = Any()

    companion object {
        private const val PREFS_NAME = "partlock_unified_profiles"
        private const val KEY_PROFILES_JSON = "profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"

        @Volatile
        private var instance: ProfileManager? = null

        fun getInstance(context: Context): ProfileManager {
            return instance ?: synchronized(this) {
                instance ?: ProfileManager(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }
    }

    /**
     * Retrieves all saved profiles.
     */
    fun getAllProfiles(): List<Profile> = synchronized(lock) {
        val json = prefs.getString(KEY_PROFILES_JSON, null) ?: return emptyList()
        val type = object : TypeToken<List<Profile>>() {}.type
        return try {
            gson.fromJson<List<Profile>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Gets the currently selected active profile, or null if no profiles exist.
     */
    fun getActiveProfile(): Profile? = synchronized(lock) {
        val profiles = getAllProfiles()
        if (profiles.isEmpty()) return null

        val activeId = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)
        return profiles.find { it.id == activeId } ?: profiles.first().also {
            setActiveProfileId(it.id)
        }
    }

    /**
     * Sets the active profile by ID.
     */
    fun setActiveProfileId(profileId: String): Boolean = synchronized(lock) {
        val profiles = getAllProfiles()
        val exists = profiles.any { it.id == profileId }
        if (exists) {
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, profileId).apply()
            return true
        }
        return false
    }

    /**
     * Adds a new profile. If it is the first profile, automatically sets it as active.
     */
    fun addProfile(profile: Profile): Boolean = synchronized(lock) {
        val current = getAllProfiles().toMutableList()
        if (current.any { it.id == profile.id }) {
            return false
        }
        current.add(profile)
        saveProfiles(current)

        if (current.size == 1 || getActiveProfile() == null) {
            setActiveProfileId(profile.id)
        }
        return true
    }

    /**
     * Updates an existing profile.
     */
    fun updateProfile(profile: Profile): Boolean = synchronized(lock) {
        val current = getAllProfiles().toMutableList()
        val index = current.indexOfFirst { it.id == profile.id }
        if (index == -1) return false

        current[index] = profile
        saveProfiles(current)
        return true
    }

    /**
     * Switches the role of a profile, strictly enforcing the role-switch constraint invariant:
     * A profile's role can only be changed if it is NOT paired to any device.
     */
    fun switchRole(profileId: String, newRole: ProfileRole): Boolean = synchronized(lock) {
        val current = getAllProfiles().toMutableList()
        val index = current.indexOfFirst { it.id == profileId }
        if (index == -1) return false

        val profile = current[index]
        if (!profile.canChangeRole()) {
            // Cannot change role while actively paired
            return false
        }

        profile.role = newRole
        current[index] = profile
        saveProfiles(current)
        return true
    }

    /**
     * Deletes a profile by ID. If the active profile was deleted, switches active to another.
     */
    fun deleteProfile(profileId: String): Boolean = synchronized(lock) {
        val current = getAllProfiles().toMutableList()
        val removed = current.removeAll { it.id == profileId }
        if (!removed) return false

        saveProfiles(current)

        val activeId = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)
        if (activeId == profileId) {
            val next = current.firstOrNull()
            if (next != null) {
                setActiveProfileId(next.id)
            } else {
                prefs.edit().remove(KEY_ACTIVE_PROFILE_ID).apply()
            }
        }
        return true
    }

    /**
     * Returns true if there are any paired Sub profiles on this device,
     * indicating that the background Sub enforcement service should be running.
     */
    fun hasActiveSubService(): Boolean = synchronized(lock) {
        return getAllProfiles().any { it.role == ProfileRole.SUB && it.isPaired }
    }

    /**
     * Returns true if there are any paired Dom profiles on this device.
     */
    fun hasActiveDomService(): Boolean = synchronized(lock) {
        return getAllProfiles().any { it.role == ProfileRole.DOM && it.isPaired }
    }

    private fun saveProfiles(profiles: List<Profile>) {
        val json = gson.toJson(profiles)
        prefs.edit().putString(KEY_PROFILES_JSON, json).apply()
    }

    /**
     * Clears all profiles (used in tests or factory reset).
     */
    fun clear() = synchronized(lock) {
        prefs.edit().clear().apply()
    }
}
