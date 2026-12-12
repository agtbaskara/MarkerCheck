package com.markercheck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.ARUCO_ID_COUNTS
import com.markercheck.detection.ArucoRange
import com.markercheck.detection.FAMILIES
import com.markercheck.detection.LockHow
import com.markercheck.detection.MIN_ID_COUNT
import com.markercheck.detection.MarkerFamily
import com.markercheck.detection.MarkerSystem
import com.markercheck.detection.ScanMode
import com.markercheck.detection.familiesLabel
import com.markercheck.detection.familiesShareGrid
import com.markercheck.detection.sortFamilies

private enum class PickerTab { Auto, Manual }

private val RANGE_OPTIONS: List<ArucoRange> = listOf(ArucoRange.Auto) + ARUCO_ID_COUNTS.map { ArucoRange.Fixed(it) }

/**
 * Marker family settings, split into two clearly separate modes:
 * Auto (the app finds and locks the families) and Manual (tick families).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryPicker(
    mode: ScanMode,
    /** The ID range setting (Auto or fixed). */
    arucoRange: ArucoRange,
    /** IDs searched now (with Auto: what the app has learned so far). */
    arucoIdCount: Int,
    onSelectMode: (ScanMode) -> Unit,
    onSelectArucoRange: (ArucoRange) -> Unit,
    onClose: () -> Unit,
) {
    val manualMode = mode is ScanMode.Locked && mode.how == LockHow.Manual
    // Opens on the tab of the current mode.
    var tab by remember { mutableStateOf(if (manualMode) PickerTab.Manual else PickerTab.Auto) }
    val selected = if (mode is ScanMode.Locked && manualMode) mode.families else emptyList()

    fun chooseTab(next: PickerTab) {
        tab = next
        if (next == PickerTab.Auto && manualMode) {
            onSelectMode(ScanMode.Identify)
        } else if (next == PickerTab.Manual && mode is ScanMode.Locked) {
            // Start from what auto-lock found.
            onSelectMode(mode.copy(how = LockHow.Manual))
        }
    }

    fun toggle(family: MarkerFamily) {
        val next = if (family in selected) selected - family else selected + family
        // Nothing ticked: keep scanning in Auto until a family is chosen.
        onSelectMode(
            if (next.isEmpty()) {
                ScanMode.Identify
            } else {
                ScanMode.Locked(
                    sortFamilies(next),
                    LockHow.Manual,
                    // An auto ID range starts small and widens as higher IDs are seen.
                    (mode as? ScanMode.Locked)?.idCount ?: MIN_ID_COUNT,
                )
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        // Opens fully: no half-open state.
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = DarkUi.sheet,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Marker Families", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    "Done", color = DarkUi.blueText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onClose).padding(4.dp),
                )
            }

            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DarkUi.raised).padding(3.dp)) {
                for (t in PickerTab.entries) {
                    val on = t == tab
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if (on) DarkUi.tabActive else Color.Transparent)
                            .clickable(role = Role.Tab) { chooseTab(t) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t.name, color = if (on) Color.White else DarkUi.tabText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            val scroll = rememberScrollState()
            Column(Modifier.verticalScrollbar(scroll).verticalScroll(scroll)) {
                if (tab == PickerTab.Auto) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DarkUi.raised).padding(14.dp)) {
                        Text(if (mode is ScanMode.Locked) "Locked to" else "Status", color = DarkUi.secondary, fontSize = 13.sp)
                        Text(
                            if (mode is ScanMode.Locked) familiesLabel(mode.families) else "Searching all families…",
                            color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Note("Detects the marker family automatically. New marker types in view are added by themselves.")
                        if (mode is ScanMode.Locked) {
                            Box(
                                Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).background(DarkUi.blue)
                                    .clickable(role = Role.Button) {
                                        onSelectMode(ScanMode.Identify)
                                        onClose()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Text("Re-identify", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    IdRange(arucoRange, arucoIdCount, onSelectArucoRange)
                } else {
                    if (selected.isEmpty()) Note("Tick the families installed on site.")
                    for (system in MarkerSystem.entries) {
                        Text(
                            if (system == MarkerSystem.Aruco) "ArUco" else "AprilTag",
                            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        )
                        for (f in FAMILIES.filter { it.system == system }) {
                            Option(
                                label = f.label,
                                // The grid is already in "ArUco 4×4"; name it for the others.
                                detail = if (f.sizedAruco) null else f.detail,
                                selected = f.family in selected,
                            ) { toggle(f.family) }
                        }
                        if (system == MarkerSystem.Aruco) IdRange(arucoRange, arucoIdCount, onSelectArucoRange)
                    }
                    if (familiesShareGrid(selected)) {
                        Text(
                            "Same grid size: some markers may show as ambiguous. See Help in Settings.",
                            color = DarkUi.warning, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = DarkUi.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun IdRange(arucoRange: ArucoRange, arucoIdCount: Int, onSelect: (ArucoRange) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(12.dp)).background(DarkUi.raisedLow).padding(12.dp)) {
        Text("ArUco ID range (4×4 – 7×7)", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in RANGE_OPTIONS) {
                val on = r == arucoRange
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (on) DarkUi.blue else DarkUi.segment)
                        .clickable(role = Role.RadioButton) { onSelect(r) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (r) {
                            ArucoRange.Auto -> "Auto"
                            is ArucoRange.Fixed -> "0–${r.count - 1}"
                        },
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    )
                }
            }
        }
        Note(
            if (arucoRange == ArucoRange.Auto) {
                "Now 0–${arucoIdCount - 1}. Starts with the IDs seen and widens when a higher ID shows up."
            } else {
                "Only these IDs are read. Choose the smallest range that covers your markers."
            },
        )
    }
}

@Composable
private fun Option(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(if (selected) DarkUi.raised else Color.Transparent)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(5.dp))
                .background(if (selected) DarkUi.blue else Color.Transparent)
                .border(2.dp, if (selected) DarkUi.blue else DarkUi.secondary, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 17.sp)
            if (detail != null) Text(detail, color = DarkUi.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
