package com.markercheck.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.readingLabel
import com.markercheck.detection.status
import kotlin.math.min

/** A photo with the markers found in it outlined and listed. Always dark. */
@Composable
fun PhotoResultScreen(photo: PhotoResult, showAxes: Boolean, onClose: () -> Unit) {
    PlatformBackHandler(enabled = true, onBack = onClose)
    val result = photo.result
    var box by remember { mutableStateOf(IntSize.Zero) }

    // The image is drawn with ContentScale.Fit: same scale on both axes, centred.
    val toView: (FloatArray) -> FloatArray = { c ->
        val s = min(box.width.toFloat() / result.frameWidth, box.height.toFloat() / result.frameHeight)
        val ox = (box.width - result.frameWidth * s) / 2
        val oy = (box.height - result.frameHeight * s) / 2
        FloatArray(8) { i -> if (i % 2 == 0) ox + c[i] * s else oy + c[i] * s }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(DarkUi.photoBackground)) {
        val listMax = maxHeight * 0.3f
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Photo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(
                    Icons.close, contentDescription = "Close", tint = Color.White,
                    modifier = Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).padding(4.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { box = it }) {
                Image(photo.image, contentDescription = "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (box != IntSize.Zero) {
                    PhotoMarkerOverlay(result, showAxes, toView, Modifier.fillMaxSize())
                }
            }
            // Results panel: set off from the photo by a border, a lighter
            // background and its own heading.
            HorizontalDivider(thickness = 1.dp, color = Color(0xFF3A3A3C))
            Column(Modifier.fillMaxWidth().background(DarkUi.sheet)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Results", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val n = result.markers.size
                Text(if (n == 1) "1 marker" else "$n markers", color = DarkUi.secondary, fontSize = 14.sp)
            }
            val listScroll = rememberScrollState()
            Column(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars).fillMaxWidth().heightIn(max = listMax)
                    .verticalScrollbar(listScroll).verticalScroll(listScroll)
                    .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            ) {
                if (result.markers.isEmpty()) {
                    Text("No markers found in this photo.", color = Color(0xFFBBBBBB), fontSize = 16.sp, modifier = Modifier.padding(vertical = 16.dp))
                }
                result.markers.forEachIndexed { i, m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(m.status().color()), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (m.ambiguous) {
                                "Ambiguous: " + (listOf(m.reading) + m.alternatives).joinToString(" / ") { readingLabel(it) }
                            } else {
                                readingLabel(m.reading)
                            },
                            color = Color.White, fontSize = 16.sp,
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF3A3A3C))
                }
            }
            }
        }
    }
}
