package com.partlock.controller.utils

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(
    val id: Long,
    val timestamp: Long,
    val timeFormatted: String,
    val level: String, // "D", "I", "W", "E"
    val tag: String,
    val message: String,
    val throwableMessage: String? = null
)

/**
 * Unified Logcat and in-app logger for PartLock Controller application.
 * All logs are output to Android Logcat under the master tag "PartLockCtrl",
 * and simultaneously stored in an in-memory buffer exposed to the in-app UI.
 */
object AppLogger {
    const val MASTER_TAG = "PartLockCtrl"
    private const val MAX_LOGS = 600

    private var nextId = 1L
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    @Synchronized
    private fun recordLog(level: String, tag: String, message: String, throwable: Throwable? = null) {
        val now = System.currentTimeMillis()
        val entry = LogEntry(
            id = nextId++,
            timestamp = now,
            timeFormatted = timeFormat.format(Date(now)),
            level = level,
            tag = tag,
            message = message,
            throwableMessage = throwable?.let { "${it.javaClass.simpleName}: ${it.message}" }
        )
        val current = _logs.value
        val updated = if (current.size >= MAX_LOGS) {
            current.drop(current.size - MAX_LOGS + 1) + entry
        } else {
            current + entry
        }
        _logs.value = updated
    }

    fun d(subTag: String, message: String) {
        Log.d("$MASTER_TAG:$subTag", message)
        recordLog("D", subTag, message)
    }

    fun i(subTag: String, message: String) {
        Log.i("$MASTER_TAG:$subTag", message)
        recordLog("I", subTag, message)
    }

    fun w(subTag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            Log.w("$MASTER_TAG:$subTag", message, throwable)
        } else {
            Log.w("$MASTER_TAG:$subTag", message)
        }
        recordLog("W", subTag, message, throwable)
    }

    fun e(subTag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            Log.e("$MASTER_TAG:$subTag", message, throwable)
        } else {
            Log.e("$MASTER_TAG:$subTag", message)
        }
        recordLog("E", subTag, message, throwable)
    }

    @Synchronized
    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun getAllLogsText(): String {
        return _logs.value.joinToString("\n") { entry ->
            val err = if (entry.throwableMessage != null) " (${entry.throwableMessage})" else ""
            "[${entry.timeFormatted}] [${entry.level}/${entry.tag}] ${entry.message}$err"
        }
    }
}
