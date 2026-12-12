package com.markercheck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.markercheck.detection.ScanController
import com.markercheck.platform.KeyValueStore
import com.markercheck.storage.HistoryStore
import com.markercheck.storage.SettingsStore
import com.markercheck.storage.ThemeSetting
import kotlinx.coroutines.CoroutineScope

/** App-wide objects, created once per process by the platform entry point. */
class AppGraph(store: KeyValueStore, scope: CoroutineScope) {
    val settings = SettingsStore(store)
    val history = HistoryStore(store, scope)
    val scanner = ScanController(settings, history)
}

enum class Tab(val label: String, val icon: ImageVector) {
    Scan("Scan", Icons.marker),
    History("History", Icons.history),
    Settings("Settings", Icons.settings),
}

/**
 * MarkerCheck root: three tabs (Scan, History, Settings). The scanner stays
 * composed (keeps its family lock); its camera stops off-tab and the other
 * pages are drawn over it. A photo result covers everything, tab bar included.
 */
@Composable
fun MarkerCheckApp(graph: AppGraph) {
    val settings by graph.settings.state.collectAsState()
    val dark = when (settings.theme) {
        ThemeSetting.System -> isSystemInDarkTheme()
        ThemeSetting.Light -> false
        ThemeSetting.Dark -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    var tab by rememberSaveable { mutableStateOf(Tab.Scan) }
    var photo by remember { mutableStateOf<PhotoResult?>(null) }

    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            // The camera and the photo result are always dark; other pages follow the theme.
            SystemBarIcons(lightIcons = dark || tab == Tab.Scan || photo != null)
            Column(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    ScannerScreen(
                        graph = graph,
                        active = tab == Tab.Scan && photo == null,
                        onPhoto = { photo = it },
                    )
                    when (tab) {
                        Tab.Scan -> Unit
                        Tab.History -> HistoryScreen(graph.history)
                        Tab.Settings -> SettingsScreen(graph.settings)
                    }
                }
                TabBar(tab, onSelect = { tab = it })
            }
            photo?.let { PhotoResultScreen(it, settings.showOrientation, onClose = { photo = null }) }
        }
    }
}

/** Bottom navigation bar: icon in a pill when selected, label below. */
@Composable
private fun TabBar(current: Tab, onSelect: (Tab) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().background(p.tabBar)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        for (tab in Tab.entries) {
            val active = tab == current
            Column(
                Modifier.weight(1f).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Tab,
                ) { onSelect(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.width(64.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (active) p.accent else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(tab.icon, contentDescription = tab.label, Modifier.size(26.dp), tint = if (active) p.onAccent else p.tabIcon)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    tab.label,
                    color = p.tabIcon,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}
