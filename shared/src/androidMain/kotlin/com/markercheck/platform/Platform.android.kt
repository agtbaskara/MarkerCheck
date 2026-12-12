package com.markercheck.platform

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Android app context, set once by the activity before the UI is created. */
object AndroidPlatform {
    lateinit var context: Context
        private set

    fun init(context: Context) {
        this.context = context.applicationContext
    }
}

private const val TAG = "MarkerCheck"

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun logInfo(message: String) {
    Log.i(TAG, message)
}

actual fun logWarn(message: String) {
    Log.w(TAG, message)
}

actual val appVersion: String by lazy {
    val context = AndroidPlatform.context
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
}

actual val isDebugBuild: Boolean by lazy {
    (AndroidPlatform.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
}

actual fun formatTime(epochMs: Long): String {
    val date = Date(epochMs)
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(date)
    val day = Calendar.getInstance().apply { timeInMillis = epochMs }
    val today = Calendar.getInstance()
    val sameDay = day.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        day.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) time else "${DateFormat.getDateInstance(DateFormat.SHORT).format(date)} $time"
}

private class PrefsStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("markercheck", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

actual fun createKeyValueStore(): KeyValueStore = PrefsStore(AndroidPlatform.context)

actual class BackgroundWorker actual constructor(name: String) {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }

    actual fun <T> start(task: () -> T): Pending<T> {
        val future = executor.submit<T> { task() }
        return object : Pending<T> {
            override val isDone: Boolean get() = future.isDone

            override fun await(): T = try {
                future.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }
}
