package com.markercheck.platform

/** Wall-clock time in epoch milliseconds. */
expect fun nowMillis(): Long

/** Info log line (Android: logcat tag "MarkerCheck"; filter with `adb logcat | grep marker`). */
expect fun logInfo(message: String)

expect fun logWarn(message: String)

/** The app's version name, e.g. "1.0.0". */
expect val appVersion: String

/** True in debug builds (perf logs, debug test image). */
expect val isDebugBuild: Boolean

/** "14:05" for today, otherwise the local date plus time. */
expect fun formatTime(epochMs: Long): String

/** Small persistent key → string store, on this device only. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

expect fun createKeyValueStore(): KeyValueStore
