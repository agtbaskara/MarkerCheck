package com.markercheck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.ArucoRange
import com.markercheck.detection.LiveFrame
import com.markercheck.detection.LiveMarker
import com.markercheck.detection.LockHow
import com.markercheck.detection.MarkerDetection
import com.markercheck.detection.markerCaption
import com.markercheck.detection.status
import com.markercheck.detection.ScanMode
import com.markercheck.detection.familiesLabel
import com.markercheck.detection.familiesShortLabel
import com.markercheck.detection.info
import com.markercheck.detection.label
import com.markercheck.platform.isDebugBuild
import kotlinx.coroutines.delay

private val ROUND_BUTTON = 60.dp

/** How long the single read / continuous message stays up. */
private const val TOAST_MS = 2000L

/**
 * The Scan tab: full-screen camera with live marker outlines, the family pill
 * (opens the family picker), gallery and flash buttons.
 */
@Composable
fun ScannerScreen(graph: AppGraph, active: Boolean, onPhoto: (PhotoResult) -> Unit) {
    val controller = graph.scanner
    val permission = rememberCameraPermission()
    val mode by controller.mode.collectAsState()
    val settings by graph.settings.state.collectAsState()
    var pickerOpen by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Pair<String, String>?>(null) }
    var topBarBottom by remember { mutableFloatStateOf(0f) }
    var toast by remember { mutableStateOf<String?>(null) }
    val read by controller.singleRead.collectAsState()
    val density = LocalDensity.current

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(TOAST_MS)
            toast = null
        }
    }
    // Back closes the single-read prompt (scan again) instead of leaving.
    PlatformBackHandler(enabled = active && read != null) { controller.resumeScanning() }

    val picker = rememberPhotoPicker(
        controller,
        onResult = onPhoto,
        onError = { title, message -> error = title to message },
    )

    // Ask once on first open; after that the user drives it from the button.
    LaunchedEffect(Unit) { if (!permission.granted) permission.request() }

    if (!permission.granted) {
        Message(
            title = "Camera access needed",
            body = "MarkerCheck uses the camera to read markers. Nothing leaves the phone.",
            action = "Allow camera" to { permission.request() },
        )
        return
    }

    val idCount = controller.arucoIdCount(mode, settings.arucoRange)
    // Family pill: what is searched (title) and how it was chosen (subtitle).
    val (title, subtitle, a11y) = when (val m = mode) {
        ScanMode.Identify -> Triple("Auto-identify", "Searching all families", "Auto-identify")
        is ScanMode.Locked -> {
            val range = if (m.families.any { it.info.sizedAruco }) {
                " · IDs 0–${idCount - 1}" + if (settings.arucoRange == ArucoRange.Auto) " (auto)" else ""
            } else {
                ""
            }
            Triple(
                familiesShortLabel(m.families),
                (if (m.how == LockHow.Auto) "Auto-locked" else "Manual") + range,
                familiesLabel(m.families),
            )
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(
            controller = controller,
            active = active,
            // Only with the camera on: the torch goes off with it.
            torch = torch && active,
            onHasTorch = { hasTorch = it },
            modifier = Modifier.fillMaxSize(),
        )
        val current = read
        if (current == null) {
            LiveMarkerOverlay(
                frame = controller.live.collectAsState(),
                showAxes = settings.showOrientation,
                minLabelTop = topBarBottom + with(density) { 4.dp.toPx() },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val frozenFrame = remember(current) {
                mutableStateOf(
                    LiveFrame(listOf(LiveMarker(current.viewQuad, markerCaption(current.marker, 1), current.marker.status()))),
                )
            }
            LiveMarkerOverlay(
                frame = frozenFrame,
                showAxes = settings.showOrientation,
                minLabelTop = with(density) { WindowInsets.statusBars.getTop(this) + 8.dp.toPx() },
                modifier = Modifier.fillMaxSize(),
            )
            SingleReadCard(
                current.marker,
                onScanAgain = controller::resumeScanning,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (current == null) Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 16.dp, start = 20.dp, end = 20.dp)
                .onGloballyPositioned { topBarBottom = it.boundsInParent().bottom },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundButton(
                icon = Icons.gallery,
                label = "Read a photo from the gallery",
                onClick = { picker.pick() },
                // Debug: long-press to read the pushed test image.
                onLongClick = if (isDebugBuild) ({ picker.readTestImage() }) else null,
            )
            ModePill(title, subtitle, a11y, Modifier.weight(1f).padding(horizontal = 8.dp)) { pickerOpen = true }
            if (hasTorch) {
                RoundButton(
                    icon = if (torch) Icons.flashOn else Icons.flashOff,
                    label = if (torch) "Turn flash off" else "Turn flash on",
                    onClick = { torch = !torch },
                )
            } else {
                Spacer(Modifier.width(ROUND_BUTTON))
            }
        }

        // Right column, below the flash: single read / continuous.
        if (current == null) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .padding(top = with(density) { topBarBottom.toDp() } + 12.dp, end = 20.dp),
            ) {
                RoundButton(
                    icon = if (settings.singleRead) Icons.repeatOne else Icons.repeat,
                    label = if (settings.singleRead) "Single read is on. Tap to read continuously" else "Reading continuously. Tap for single read",
                    onClick = {
                        val single = !settings.singleRead
                        graph.settings.update { it.copy(singleRead = single) }
                        controller.resetSingleRead()
                        toast = if (single) "Single read: stops at the first marker" else "Continuous: reads every marker in view"
                    },
                )
            }
        }

        toast?.let { text ->
            Text(
                text,
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
                    .clip(RoundedCornerShape(16.dp)).background(DarkUi.cameraButton)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        if (pickerOpen) {
            DictionaryPicker(
                mode = mode,
                arucoRange = settings.arucoRange,
                arucoIdCount = idCount,
                onSelectMode = controller::setMode,
                onSelectArucoRange = { r -> graph.settings.update { it.copy(arucoRange = r) } },
                onClose = { pickerOpen = false },
            )
        }
    }

    error?.let { (t, msg) ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(t) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
        )
    }
}

/**
 * Single read: what was read, with the button to go on. An ambiguous marker
 * lists every family and ID it can be.
 */
@Composable
private fun SingleReadCard(marker: MarkerDetection, onScanAgain: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp))
            .background(DarkUi.sheet).padding(20.dp),
    ) {
        if (marker.ambiguous) {
            Text("Ambiguous marker", color = DarkUi.warning, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "This pattern is a valid code in more than one family. It can be",
                color = DarkUi.tabText, fontSize = 14.sp,
            )
            Spacer(Modifier.height(10.dp))
            (listOf(marker.reading) + marker.alternatives).forEach { r ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(DarkUi.warning))
                    Spacer(Modifier.width(10.dp))
                    Text(r.family.label, color = Color.White, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Text("ID ${r.id}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Saved to History as ambiguous.", color = DarkUi.secondary, fontSize = 13.sp)
        } else {
            Text("Marker read", color = DarkUi.secondary, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text(marker.family.label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("ID ${marker.id}", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DarkUi.blue)
                .combinedClickable(role = Role.Button, onClick = onScanAgain)
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Scan again", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.size(ROUND_BUTTON).clip(CircleShape)
            .background(if (pressed) DarkUi.cameraButtonPressed else DarkUi.cameraButton)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(28.dp), tint = Color.White)
    }
}

@Composable
private fun ModePill(title: String, subtitle: String, a11y: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(ROUND_BUTTON).clip(RoundedCornerShape(ROUND_BUTTON / 2))
            .background(DarkUi.cameraButton)
            .combinedClickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Marker Families: $a11y. $subtitle. Tap to change." }
            .padding(start = 14.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.tune, contentDescription = null, Modifier.size(20.dp), tint = Color.White)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = DarkUi.pillSubtitle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Message(title: String, body: String, action: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxSize().background(DarkUi.photoBackground).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(body, color = Color(0xFFCCCCCC), fontSize = 16.sp, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(DarkUi.blue)
                    .combinedClickable(role = Role.Button, onClick = action.second)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(action.first, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
