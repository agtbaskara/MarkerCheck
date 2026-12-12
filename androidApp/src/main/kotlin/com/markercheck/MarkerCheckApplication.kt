package com.markercheck

import android.app.Application
import com.markercheck.platform.AndroidPlatform
import com.markercheck.platform.createKeyValueStore
import com.markercheck.ui.AppGraph
import kotlinx.coroutines.MainScope

/** Holds the app-wide objects (scanner state, History, Settings) for the whole process. */
class MarkerCheckApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this)
        graph = AppGraph(createKeyValueStore(), MainScope())
    }
}
