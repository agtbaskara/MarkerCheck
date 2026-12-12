package com.markercheck.storage

import com.markercheck.detection.MarkerFamily
import com.markercheck.detection.MarkerReading
import com.markercheck.detection.markerKey
import com.markercheck.platform.KeyValueStore
import com.markercheck.platform.logWarn
import com.markercheck.platform.nowMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * History: every confirmed marker reading, one entry per family + ID (an
 * ambiguous marker: one entry per set of candidates), saved as JSON on the device only. The scanner decides what
 * counts as a new sighting (RESIGHT_AFTER_MS); this file only stores and merges.
 */

enum class HistorySource { Camera, Photo }

/** One marker (family + ID) the app has read, kept on the phone only. */
data class HistoryEntry(
    val family: MarkerFamily,
    val id: Int,
    /** Epoch ms. */
    val firstSeen: Long,
    val lastSeen: Long,
    /** Separate sightings (camera: after being out of view for a while; photo: per image). */
    val count: Int,
    /** Where it was last read. */
    val source: HistorySource,
    /** Other families + IDs the marker can be (ambiguous read); empty if clear. */
    val alternatives: List<MarkerReading> = emptyList(),
) {
    val reading: MarkerReading get() = MarkerReading(family, id)
    val ambiguous: Boolean get() = alternatives.isNotEmpty()
    val candidates: List<MarkerReading> get() = listOf(reading) + alternatives
}

private fun candidatesKey(candidates: List<MarkerReading>): String =
    candidates.map { markerKey(it) }.sorted().joinToString("|")

fun entryKey(e: HistoryEntry): String = candidatesKey(e.candidates)

/** Adds sightings to the list (pure: returns a new list, newest first). */
fun addSightings(
    entries: List<HistoryEntry>,
    readings: List<MarkerReading>,
    source: HistorySource,
    now: Long,
): List<HistoryEntry> = addCandidateSightings(entries, readings.map { listOf(it) }, source, now)

/**
 * Like [addSightings], each sighting given as every family + ID the marker can
 * be (one for a clear reading, several for an ambiguous one).
 */
fun addCandidateSightings(
    entries: List<HistoryEntry>,
    sightings: List<List<MarkerReading>>,
    source: HistorySource,
    now: Long,
): List<HistoryEntry> {
    val byKey = LinkedHashMap<String, HistoryEntry>()
    entries.forEach { byKey[entryKey(it)] = it }
    for (c in sightings) {
        if (c.isEmpty()) continue
        val key = candidatesKey(c)
        val old = byKey[key]
        byKey[key] = old?.copy(lastSeen = now, count = old.count + 1, source = source) ?: HistoryEntry(
            family = c[0].family,
            id = c[0].id,
            firstSeen = now,
            lastSeen = now,
            count = 1,
            source = source,
            alternatives = c.drop(1),
        )
    }
    return byKey.values.sortedByDescending { it.lastSeen }
}

/** Combines two lists of entries for the same markers (e.g. stored + new). */
fun mergeEntries(a: List<HistoryEntry>, b: List<HistoryEntry>): List<HistoryEntry> {
    val byKey = LinkedHashMap<String, HistoryEntry>()
    a.forEach { byKey[entryKey(it)] = it }
    for (e in b) {
        val key = entryKey(e)
        val old = byKey[key]
        byKey[key] = if (old == null) e else (if (e.lastSeen >= old.lastSeen) e else old).copy(
            firstSeen = minOf(old.firstSeen, e.firstSeen),
            lastSeen = maxOf(old.lastSeen, e.lastSeen),
            count = old.count + e.count,
        )
    }
    return byKey.values.sortedByDescending { it.lastSeen }
}

/** "aruco4x4#7" → reading; null if malformed or an unknown family. */
private fun parseMarkerKey(key: String): MarkerReading? {
    val hash = key.lastIndexOf('#')
    if (hash <= 0) return null
    val family = MarkerFamily.fromKey(key.substring(0, hash)) ?: return null
    val id = key.substring(hash + 1).toIntOrNull() ?: return null
    return MarkerReading(family, id)
}

// Stored form: JSON under "history.v1".
@Serializable
private data class StoredEntry(
    val family: String,
    val id: Int,
    val firstSeen: Long,
    val lastSeen: Long,
    val count: Int,
    val source: String,
    /** "family#id" of the other candidates; only written for ambiguous reads. */
    val alternatives: List<String>? = null,
)

private const val STORAGE_KEY = "history.v1"

/** Writes are batched: at most one save per this many ms of changes. */
private const val SAVE_DELAY_MS = 1000L

private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
private val listSerializer = ListSerializer(StoredEntry.serializer())

fun encodeHistory(entries: List<HistoryEntry>): String = json.encodeToString(
    listSerializer,
    entries.map {
        StoredEntry(
            it.family.key, it.id, it.firstSeen, it.lastSeen, it.count, it.source.name.lowercase(),
            it.alternatives.map { a -> markerKey(a) }.ifEmpty { null },
        )
    },
)

/** Stored JSON → entries; unknown families or corrupt data are skipped. */
fun parseHistory(text: String?): List<HistoryEntry> {
    if (text == null) return emptyList()
    val stored = try {
        json.decodeFromString(listSerializer, text)
    } catch (e: Exception) {
        logWarn("[history] load failed: ${e.message}")
        return emptyList()
    }
    return stored.mapNotNull { s ->
        val family = MarkerFamily.fromKey(s.family) ?: return@mapNotNull null
        HistoryEntry(
            family, s.id, s.firstSeen, s.lastSeen, s.count,
            if (s.source == "photo") HistorySource.Photo else HistorySource.Camera,
            s.alternatives.orEmpty().mapNotNull { parseMarkerKey(it) },
        )
    }.sortedByDescending { it.lastSeen }
}

/** History, loaded at start-up and saved (debounced) after changes. Thread-safe. */
@OptIn(FlowPreview::class)
class HistoryStore(private val store: KeyValueStore, scope: CoroutineScope) {
    private val _entries = MutableStateFlow(parseHistory(store.getString(STORAGE_KEY)))
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    init {
        _entries.drop(1).debounce(SAVE_DELAY_MS)
            .onEach { store.putString(STORAGE_KEY, encodeHistory(it)) }
            .launchIn(scope)
    }

    fun record(readings: List<MarkerReading>, source: HistorySource) {
        if (readings.isEmpty()) return
        _entries.update { addSightings(it, readings, source, nowMillis()) }
    }

    /** Records one sighting given as all its candidates (see [addCandidateSightings]). */
    fun recordCandidates(candidates: List<MarkerReading>, source: HistorySource) {
        if (candidates.isEmpty()) return
        _entries.update { addCandidateSightings(it, listOf(candidates), source, nowMillis()) }
    }

    fun remove(entry: HistoryEntry) {
        val key = entryKey(entry)
        _entries.update { list -> list.filter { entryKey(it) != key } }
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
