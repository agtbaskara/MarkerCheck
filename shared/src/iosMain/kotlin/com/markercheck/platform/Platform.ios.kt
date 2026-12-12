package com.markercheck.platform

import platform.Foundation.NSBundle
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLog
import platform.Foundation.NSUserDefaults
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import kotlin.experimental.ExperimentalNativeApi

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

actual fun logInfo(message: String) {
    NSLog("MarkerCheck %@", message)
}

actual fun logWarn(message: String) {
    NSLog("MarkerCheck WARN %@", message)
}

@OptIn(ExperimentalNativeApi::class)
actual val appVersion: String
    get() = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?"

actual val isDebugBuild: Boolean = Platform.isDebugBinary

actual fun formatTime(epochMs: Long): String {
    val date = NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)
    val formatter = NSDateFormatter().apply {
        timeStyle = NSDateFormatterShortStyle
        dateStyle = if (NSCalendar.currentCalendar.isDateInToday(date)) NSDateFormatterNoStyle else NSDateFormatterShortStyle
    }
    return formatter.stringFromDate(date)
}

private class DefaultsStore : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun getString(key: String): String? = defaults.stringForKey(key)

    override fun putString(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }
}

actual fun createKeyValueStore(): KeyValueStore = DefaultsStore()

actual class BackgroundWorker actual constructor(name: String) {
    actual fun <T> start(task: () -> T): Pending<T> {
        val result = runCatching(task)
        return object : Pending<T> {
            override val isDone: Boolean = true

            override fun await(): T = result.getOrThrow()
        }
    }
}
