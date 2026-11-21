package com.partlock.controller

import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, thread-safe in-memory SharedPreferences implementation for pure JVM unit testing.
 * Eliminates the need for Robolectric, Android instrumentation, or Mockito stubbing.
 */
class FakeSharedPreferences : SharedPreferences {

    private val storage = ConcurrentHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(storage)

    override fun getString(key: String?, defValue: String?): String? {
        val v = storage[key]
        return if (v is String) v else defValue
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        val v = storage[key]
        return if (v is Set<*>) (v as Set<String>).toMutableSet() else defValues
    }

    override fun getInt(key: String?, defValue: Int): Int = (storage[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (storage[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (storage[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (storage[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = storage.containsKey(key)

    override fun edit(): SharedPreferences.Editor = FakeEditor(storage)

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    class FakeEditor(private val parentStorage: ConcurrentHashMap<String, Any?>) : SharedPreferences.Editor {
        private val staging = mutableMapOf<String, Any?>()
        private var clearRequested = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) staging[key] = value
            return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            if (key != null) staging[key] = values?.toSet()
            return this
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            if (key != null) staging[key] = value
            return this
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            if (key != null) staging[key] = value
            return this
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            if (key != null) staging[key] = value
            return this
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            if (key != null) staging[key] = value
            return this
        }

        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) staging[key] = this // sentinel for removal
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clearRequested = true
            return this
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearRequested) {
                parentStorage.clear()
            }
            for ((k, v) in staging) {
                if (v === this) {
                    parentStorage.remove(k)
                } else if (v != null) {
                    parentStorage[k] = v
                } else {
                    parentStorage.remove(k)
                }
            }
        }
    }
}
