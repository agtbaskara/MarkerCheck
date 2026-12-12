package com.markercheck

import com.markercheck.detection.ArucoRange
import com.markercheck.detection.MarkerFamily
import com.markercheck.detection.MarkerReading
import com.markercheck.storage.DEFAULT_SETTINGS
import com.markercheck.storage.HistoryEntry
import com.markercheck.storage.HistorySource
import com.markercheck.storage.Settings
import com.markercheck.storage.ThemeSetting
import com.markercheck.storage.addSightings
import com.markercheck.storage.encodeHistory
import com.markercheck.storage.encodeSettings
import com.markercheck.storage.mergeEntries
import com.markercheck.storage.parseHistory
import com.markercheck.storage.parseSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest {
    @Test fun usesTheDefaultsForMissingOrCorruptData() {
        assertEquals(DEFAULT_SETTINGS, parseSettings(null))
        assertEquals(DEFAULT_SETTINGS, parseSettings("not json"))
        assertEquals(DEFAULT_SETTINGS, parseSettings("[]"))
    }

    @Test fun keepsValidValuesAndDropsInvalidOnes() {
        assertEquals(
            Settings(ThemeSetting.Dark, true, ArucoRange.Fixed(100)),
            parseSettings("""{"theme":"dark","showOrientation":true,"arucoRange":100}"""),
        )
        assertEquals(DEFAULT_SETTINGS, parseSettings("""{"theme":"blue","showOrientation":1,"arucoRange":7}"""))
    }

    @Test fun roundTrips() {
        val s = Settings(ThemeSetting.Light, true, ArucoRange.Fixed(250), singleRead = true)
        assertEquals(s, parseSettings(encodeSettings(s)))
        // Settings saved without singleRead keep continuous reading.
        assertEquals(false, parseSettings("""{"theme":"dark","showOrientation":true,"arucoRange":"auto"}""").singleRead)
        assertEquals(DEFAULT_SETTINGS, parseSettings(encodeSettings(DEFAULT_SETTINGS)))
    }
}

class HistoryTest {
    private val seven = MarkerReading(MarkerFamily.Aruco4x4, 7)
    private val tag = MarkerReading(MarkerFamily.AprilTag36h11, 3)

    @Test fun addsNewEntriesAndCountsResightings() {
        var list = addSightings(emptyList(), listOf(seven), HistorySource.Camera, 1000)
        list = addSightings(list, listOf(tag), HistorySource.Photo, 2000)
        list = addSightings(list, listOf(seven), HistorySource.Camera, 3000)
        assertEquals(listOf(seven, tag), list.map { it.reading })
        val e = list.first()
        assertEquals(1000, e.firstSeen)
        assertEquals(3000, e.lastSeen)
        assertEquals(2, e.count)
    }

    @Test fun mergesStoredAndNewEntries() {
        val stored = listOf(HistoryEntry(MarkerFamily.Aruco4x4, 7, 100, 200, 3, HistorySource.Camera))
        val fresh = listOf(HistoryEntry(MarkerFamily.Aruco4x4, 7, 500, 600, 1, HistorySource.Photo))
        val merged = mergeEntries(stored, fresh).single()
        assertEquals(100, merged.firstSeen)
        assertEquals(600, merged.lastSeen)
        assertEquals(4, merged.count)
        assertEquals(HistorySource.Photo, merged.source)
    }

    @Test fun readsStoredJsonAndSkipsUnknownFamilies() {
        val json = """[{"family":"apriltag36h11","id":3,"firstSeen":1,"lastSeen":2,"count":1,"source":"photo"},""" +
            """{"family":"someFutureFamily","id":1,"firstSeen":1,"lastSeen":1,"count":1,"source":"camera"}]"""
        val list = parseHistory(json)
        assertEquals(listOf(tag), list.map { it.reading })
        assertEquals(list, parseHistory(encodeHistory(list)))
    }
}

class AmbiguousHistoryTest {
    private val aruco = MarkerReading(MarkerFamily.Aruco4x4, 227)
    private val april = MarkerReading(MarkerFamily.AprilTag16h5, 16)

    @Test fun keepsAmbiguousReadsApartFromClearOnes() {
        var list = com.markercheck.storage.addCandidateSightings(emptyList(), listOf(listOf(aruco, april)), HistorySource.Camera, 1000)
        list = com.markercheck.storage.addCandidateSightings(list, listOf(listOf(april, aruco)), HistorySource.Camera, 2000)
        list = addSightings(list, listOf(aruco), HistorySource.Camera, 3000)
        assertEquals(2, list.size)
        val amb = list.single { it.ambiguous }
        assertEquals(2, amb.count)
        assertEquals(setOf(aruco, april), amb.candidates.toSet())
        assertEquals(1, list.single { !it.ambiguous }.count)
    }

    @Test fun storesCandidatesOnlyForAmbiguousEntries() {
        val list = com.markercheck.storage.addCandidateSightings(emptyList(), listOf(listOf(aruco, april)), HistorySource.Camera, 1000) +
            addSightings(emptyList(), listOf(aruco), HistorySource.Photo, 500)
        val text = encodeHistory(list)
        assertEquals(list, parseHistory(text))
        // Clear entries have no alternatives field.
        assertEquals(1, Regex("alternatives").findAll(text).count())
    }
}
