package com.markercheck.storage

import com.markercheck.detection.ARUCO_ID_COUNTS
import com.markercheck.detection.ArucoRange
import com.markercheck.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

enum class ThemeSetting(val key: String) { System("system"), Light("light"), Dark("dark") }

data class Settings(
    val theme: ThemeSetting = ThemeSetting.System,
    /** Draw each marker's X/Y axes on the scan screen and photo results. */
    val showOrientation: Boolean = false,
    /** Auto: the range follows the highest ArUco ID seen (see ScanMode.kt). */
    val arucoRange: ArucoRange = ArucoRange.Auto,
    /** Single read: stop after one marker and show it (like a QR reader). */
    val singleRead: Boolean = false,
)

val DEFAULT_SETTINGS = Settings()

// Bump the version (and migrate) if Settings changes incompatibly; new fields
// just fall back to their defaults.
private const val STORAGE_KEY = "settings.v1"

/** Stored JSON → Settings, keeping only valid values (defaults for the rest). */
fun parseSettings(json: String?): Settings {
    val raw = try {
        json?.let { Json.parseToJsonElement(it) } as? JsonObject
    } catch (_: Exception) {
        null // corrupt: use the defaults
    } ?: return DEFAULT_SETTINGS
    val theme = (raw["theme"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.let { key -> ThemeSetting.entries.firstOrNull { it.key == key } }
    val showOrientation = (raw["showOrientation"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    val singleRead = (raw["singleRead"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    val range = (raw["arucoRange"] as? JsonPrimitive)?.let { p ->
        when {
            p.isString && p.contentOrNull == "auto" -> ArucoRange.Auto
            !p.isString -> p.intOrNull?.takeIf { it in ARUCO_ID_COUNTS }?.let { ArucoRange.Fixed(it) }
            else -> null
        }
    }
    return Settings(
        theme = theme ?: DEFAULT_SETTINGS.theme,
        showOrientation = showOrientation ?: DEFAULT_SETTINGS.showOrientation,
        arucoRange = range ?: DEFAULT_SETTINGS.arucoRange,
        singleRead = singleRead ?: DEFAULT_SETTINGS.singleRead,
    )
}

fun encodeSettings(s: Settings): String = buildJsonObject {
    put("theme", s.theme.key)
    put("showOrientation", s.showOrientation)
    when (val r = s.arucoRange) {
        ArucoRange.Auto -> put("arucoRange", "auto")
        is ArucoRange.Fixed -> put("arucoRange", r.count)
    }
    put("singleRead", s.singleRead)
}.toString()

/** App settings, loaded at start-up and saved on every change (on-device only). */
class SettingsStore(private val store: KeyValueStore) {
    private val _state = MutableStateFlow(parseSettings(store.getString(STORAGE_KEY)))
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun update(transform: (Settings) -> Settings) {
        _state.update(transform)
        store.putString(STORAGE_KEY, encodeSettings(_state.value))
    }
}
