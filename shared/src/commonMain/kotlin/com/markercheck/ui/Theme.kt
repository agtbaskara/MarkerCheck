package com.markercheck.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Colours of the app's own pages (History, Settings) and the tab bar, for
 * light and dark mode. The camera screen, the family picker and the photo
 * result are always dark (they sit on or show camera images), so they keep
 * their own colours.
 */
data class Palette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val text: Color,
    val body: Color,
    val muted: Color,
    val divider: Color,
    /** Chips, round icon backgrounds, segmented control track. */
    val subtle: Color,
    val accent: Color,
    val onAccent: Color,
    val tabBar: Color,
    val tabIcon: Color,
    val link: Color,
)

val LightPalette = Palette(
    dark = false,
    background = Color(0xFFF7F6FB),
    card = Color(0xFFFFFFFF),
    text = Color(0xFF1D1D22),
    body = Color(0xFF3A3A44),
    muted = Color(0xFF6B6B76),
    divider = Color(0xFFE4E3EA),
    subtle = Color(0xFFE8E7F0),
    accent = Color(0xFF5C6178),
    onAccent = Color(0xFFFFFFFF),
    tabBar = Color(0xFFEEEDF4),
    tabIcon = Color(0xFF2A2B33),
    link = Color(0xFF2F5FD0),
)

val DarkPalette = Palette(
    dark = true,
    background = Color(0xFF121216),
    card = Color(0xFF1E1E24),
    text = Color(0xFFECECF1),
    body = Color(0xFFC9C9D2),
    muted = Color(0xFF9797A3),
    divider = Color(0xFF2F2F37),
    subtle = Color(0xFF2C2C34),
    accent = Color(0xFF5C6178),
    onAccent = Color(0xFFFFFFFF),
    tabBar = Color(0xFF1A1A20),
    tabIcon = Color(0xFFDCDCE4),
    link = Color(0xFF8FB4FF),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Colours of the always-dark screens (camera, family picker, photo result). */
object DarkUi {
    val sheet = Color(0xFF1C1C1E)
    val raised = Color(0xFF2C2C2E)
    val raisedLow = Color(0xFF242426)
    val segment = Color(0xFF3A3A3C)
    val tabActive = Color(0xFF636366)
    val secondary = Color(0xFF8E8E93)
    val tabText = Color(0xFFAEAEB2)
    val blue = Color(0xFF2F6FED)
    val blueText = Color(0xFF4F8BFF)
    val warning = Color(0xFFFF9F1A)
    val cameraButton = Color(0xB819140F) // rgba(25,20,15,0.72)
    val cameraButtonPressed = Color(0xD93C3732)
    val pillSubtitle = Color(0xFFD6D3CF)
    val photoBackground = Color(0xFF111111)
}
