package com.markercheck.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.FAMILIES
import com.markercheck.detection.MarkerSystem
import com.markercheck.detection.openCvVersion
import com.markercheck.detection.shortLabel
import com.markercheck.platform.appVersion
import com.markercheck.storage.SettingsStore
import com.markercheck.storage.ThemeSetting

/** Project page. Opened in the browser on tap; the app itself stays offline. */
private const val REPO_URL = "https://github.com/agtbaskara/markercheck"

private val STEPS = listOf(
    "Point the camera at a marker and hold the phone steady.",
    "The marker gets an outline with its family and ID. The app works out the family by itself.",
    "Everything you read is kept in History, on this phone only.",
)

private class Control(val icon: ImageVector, val title: String, val body: String)

private val CONTROLS = listOf(
    Control(Icons.gallery, "Gallery", "Read the markers in a photo you already took."),
    Control(
        Icons.tune, "Marker Families",
        "Shows which marker families are being read. Tap to tick families yourself, set the ArUco ID range, or go back to Auto-identify.",
    ),
    Control(
        Icons.repeatOne, "Single read",
        "Stops at the first marker and shows it. Tap Scan again for the next one.",
    ),
    Control(Icons.flashOn, "Flash", "Turns the torch on for dark places (phones with a flash only)."),
)

private class LegendItem(val color: Color, val sample: String, val text: String)

private val LEGEND = listOf(
    LegendItem(OverlayColors.confirmed, "ArUco 4×4 · ID 7", "Read and confirmed."),
    LegendItem(OverlayColors.pending, "ArUco 4×4 · ID 7 …", "Seen, still confirming. Hold steady."),
    LegendItem(OverlayColors.ambiguous, "Ambiguous", "The code fits more than one family. Pick the family in use."),
)

private val TROUBLESHOOTING = listOf(
    "A marker is not outlined" to
        "Move closer so the marker fills more of the screen, avoid glare, and keep the whole " +
        "marker including its white border in view. If the app is locked to other families " +
        "(see the Marker Families button), tap it and choose Auto-identify or tick the right family.",
    "It stays yellow" to
        "A marker counts once it has been read the same way for about a second. Hold the phone " +
        "still. In poor light, use the flash.",
    "It says “Ambiguous”" to
        "Some families use the same grid size and can share a code (for example ArUco 6×6 and " +
        "AprilTag 36h11). The app won’t guess. Tap the Marker Families button and tick the family " +
        "installed on site. If you tick two families with the same grid size, markers " +
        "must match exactly, so slightly damaged or blurry ones may not read.",
    "Markers appear where there are none" to
        "Busy textures can look like small markers. In the family menu, set a fixed ArUco ID " +
        "range (e.g. 0–49 if your IDs are low), or tick only the families in use.",
    "ArUco 4X4_50 or 4X4_1000?" to
        "Those dictionaries give the same ID the same code, so they can’t be told apart. The " +
        "app shows them as one family, “ArUco 4×4”. With the ID range on Auto, the app starts " +
        "with the smallest range that covers the IDs it has seen and widens it when it sees a " +
        "higher ID.",
    "Which AprilTag families work?" to
        "All of them. The classic 16h5, 25h9, 36h10 and 36h11, and the AprilTag 3 families " +
        "Standard 41h12, Standard 52h13, Circle 21h7, Circle 49h12 and Custom 48h12. Standard 52h13, " +
        "Circle 49h12 and Custom 48h12 must read exactly, so damaged or blurry ones may not read.",
)

/** The Settings tab: app settings at the top, then help and about. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(store: SettingsStore) {
    val p = LocalPalette.current
    val settings by store.state.collectAsState()
    val uriHandler = LocalUriHandler.current

    // The inset is padding on the page, not the scroll content, so text never
    // scrolls under the status bar.
    Box(Modifier.fillMaxSize().background(p.background).windowInsetsPadding(WindowInsets.statusBars)) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScrollbar(scroll, p.muted).verticalScroll(scroll).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 32.dp)) {
            Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.padding(horizontal = 4.dp))

            Card("Appearance") {
                ItemTitle("Theme")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.subtle).padding(3.dp)) {
                    for (t in ThemeSetting.entries) {
                        val on = settings.theme == t
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (on) p.accent else Color.Transparent)
                                .clickable(role = Role.RadioButton) { store.update { it.copy(theme = t) } }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (on) p.onAccent else p.text)
                        }
                    }
                }
            }

            Card("Scan screen") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ItemTitle("Show orientation")
                        Body("Draws each marker's X (right) and Y (down) axes, so you can see how it is turned.")
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.showOrientation,
                        onCheckedChange = { v -> store.update { it.copy(showOrientation = v) } },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = p.accent,
                            checkedThumbColor = Color.White,
                            uncheckedTrackColor = p.subtle,
                            uncheckedBorderColor = p.muted,
                            uncheckedThumbColor = p.muted,
                        ),
                    )
                }
            }

            Text(
                "Help", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.text,
                modifier = Modifier.padding(top = 32.dp).padding(horizontal = 4.dp),
            )

            Card("Quick start") {
                STEPS.forEachIndexed { i, step ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = p.onAccent, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Body(step)
                    }
                }
            }

            Card("Buttons on the scan screen") {
                for (c in CONTROLS) {
                    Row(verticalAlignment = Alignment.Top) {
                        // Same dark round buttons as on the camera screen.
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xD919140F)), contentAlignment = Alignment.Center) {
                            Icon(c.icon, contentDescription = null, Modifier.size(22.dp), tint = Color.White)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            ItemTitle(c.title)
                            Body(c.body)
                        }
                    }
                }
            }

            Card("What the outlines mean") {
                for (l in LEGEND) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(40.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF222222))
                                    .border(4.dp, l.color, RoundedCornerShape(3.dp)),
                            )
                            Text(
                                l.sample, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp).widthIn(max = 128.dp)
                                    .clip(RoundedCornerShape(6.dp)).background(Color(0xBF000000))
                                    .border(2.dp, l.color, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Body(l.text, Modifier.weight(1f))
                    }
                }
            }

            Card("How the family is found") {
                Body(
                    "At first the app tries every family, accepting only exact codes, and locks once a marker " +
                        "reads the same way for about a second. Locked, it is faster and copes better with blur and " +
                        "distance. It keeps checking in the background, so another marker type that comes into view is " +
                        "added by itself.",
                )
            }

            Card("Troubleshooting", flush = true) {
                TROUBLESHOOTING.forEachIndexed { i, (q, a) ->
                    if (i > 0) HorizontalDivider(thickness = 0.5.dp, color = p.divider)
                    Collapsible(q, a)
                }
            }

            Card("Supported markers") {
                for (system in MarkerSystem.entries) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ItemTitle(if (system == MarkerSystem.Aruco) "ArUco" else "AprilTag")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (f in FAMILIES.filter { it.system == system }) {
                                Text(
                                    f.shortLabel(), color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(p.subtle)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            Card("About") {
                ItemTitle("MarkerCheck $appVersion")
                Body("No data leaves this phone, and History is stored only on this device.")
                Body("Marker detection by OpenCV $openCvVersion and the AprilTag library 3.4.5", color = p.muted)
                Column(Modifier.clickable(role = Role.Button) {
                    try {
                        uriHandler.openUri(REPO_URL)
                    } catch (_: Exception) {
                        // no browser
                    }
                }) {
                    ItemTitle("Source code on GitHub")
                    Text(
                        REPO_URL.removePrefix("https://"), fontSize = 15.sp, color = p.link,
                        textDecoration = TextDecoration.Underline,
                    )
                }
            }
        }
    }
}

@Composable
private fun Card(title: String, flush: Boolean = false, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 20.dp)) {
        Text(
            title.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.muted, letterSpacing = 0.5.sp,
            modifier = Modifier.padding(bottom = 8.dp).padding(horizontal = 4.dp),
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.card)
                .then(if (flush) Modifier else Modifier.padding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(if (flush) 0.dp else 14.dp),
        ) { content() }
    }
}

@Composable
private fun ItemTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.text, modifier = modifier.padding(bottom = 2.dp))
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.body, size: TextUnit = 15.sp) {
    Text(text, fontSize = size, lineHeight = 21.sp, color = color, modifier = modifier)
}

@Composable
private fun Collapsible(title: String, body: String) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemTitle(title, Modifier.weight(1f))
            Text(if (open) "−" else "+", fontSize = 22.sp, color = p.muted, modifier = Modifier.width(24.dp))
        }
        if (open) Body(body, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
    }
}
