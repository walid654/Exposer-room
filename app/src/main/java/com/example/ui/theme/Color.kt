package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class RetroColors(
    val isDark: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val panel: Color,
    val btnTop: Color,
    val btnBottom: Color,
    val edge: Color,
    val ink: Color,
    val muted: Color,
    val dock: Color,
    val dockOn: Color,
    val inset: Color,
    val hi: Color,
    val track: Color,
    val ledOff: Color,
    val dotHalo: Color,
    val photoBg: Color,
    val cropScrim: Color,
    val sheetBackdrop: Color,
    val panelShadow: Color,
    // Shared tactile accent & hardware palette
    val accentOrange: Color = Color(0xFFD8720C),
    val accentLed: Color = Color(0xFFF5901E),
    val amberTop: Color = Color(0xFFFFB84F),
    val amberBottom: Color = Color(0xFFF7941F),
    val amberEdge: Color = Color(0xFFB96308),
    val amberInk: Color = Color(0xFF2B1700),
    val goldTop: Color = Color(0xFFFBD98C),
    val goldBottom: Color = Color(0xFFF0BB58),
    val goldEdge: Color = Color(0xFFB9893F),
    val goldInk: Color = Color(0xFF33200A),
    val darkroomTop: Color = Color(0xFFC99443),
    val darkroomMid: Color = Color(0xFFF2C264),
    val darkroomBottom: Color = Color(0xFFFBD98C),
    val darkroomLogo: Color = Color(0xFF3A2607),
    val badgeBg: Color = Color(0xFFF6C56A),
    val badgeInk: Color = Color(0xFF33200A),
    val thumbTop: Color = Color(0xFFFFFEFB),
    val thumbBottom: Color = Color(0xFFDCD9D2),
    val thumbBorder: Color = Color(0xFFB9B4AA),
    val danger: Color = Color(0xFFB8332A),
    val success: Color = Color(0xFF2A7A4B),
    val coolCyan: Color = Color(0xFF38A3C7),
    val warmHighlight: Color = Color(0xFFF59E0B),
    val magentaTint: Color = Color(0xFFD946EF),
    val greenTint: Color = Color(0xFF22C55E)
)

val LightRetroColors = RetroColors(
    isDark = false,
    bgTop = Color(0xFFE5E2DC),
    bgBottom = Color(0xFFD6D2CA),
    panel = Color(0xFFEFEEE9),
    btnTop = Color(0xFFFBFAF7),
    btnBottom = Color(0xFFE8E6E0),
    edge = Color(0xFFBBB6AD),
    ink = Color(0xFF3F3A33),
    muted = Color(0xFF5F5A52),
    dock = Color(0xFFCFCCC4),
    dockOn = Color(0xFFE9E7E1),
    inset = Color(0xFFE2DFD8),
    hi = Color(0xFFFFFFFF),
    track = Color(0xFF57524A),
    ledOff = Color(0xFFC4C0B8),
    dotHalo = Color(0xFFD4CFC5),
    photoBg = Color(0xFF2B2722),
    cropScrim = Color(0x8C1E1810),
    sheetBackdrop = Color(0x732D2416),
    panelShadow = Color(0x2E3C321E),
    danger = Color(0xFFB8332A),
    success = Color(0xFF2A7A4B)
)

val DarkRetroColors = RetroColors(
    isDark = true,
    bgTop = Color(0xFF25221E),
    bgBottom = Color(0xFF151311),
    panel = Color(0xFF2C2925),
    btnTop = Color(0xFF47433C),
    btnBottom = Color(0xFF37342F),
    edge = Color(0xFF0D0C0A),
    ink = Color(0xFFEEE9DF),
    muted = Color(0xFFB5AEA1),
    dock = Color(0xFF121110),
    dockOn = Color(0xFF24211E),
    inset = Color(0xFF1E1C19),
    hi = Color(0x17FFFFFF),
    track = Color(0xFF0E0D0C),
    ledOff = Color(0xFF3E3A34),
    dotHalo = Color(0xFF47423B),
    photoBg = Color(0xFF1E1B18),
    cropScrim = Color(0x8C1E1810),
    sheetBackdrop = Color(0x990D0C0A),
    panelShadow = Color(0x66000000),
    danger = Color(0xFFF0746A),
    success = Color(0xFF4CC983)
)

// Semantic color aliases mapped to the Retro palette so legacy references stay cohesive
val ApertureGold = Color(0xFFD8720C)
val ApertureLed = Color(0xFFF5901E)
val CoolCyan = Color(0xFF38A3C7)
val WarmHighlight = Color(0xFFF59E0B)
val MagentaTint = Color(0xFFD946EF)
val GreenTint = Color(0xFF22C55E)
val SuccessGreen = Color(0xFF2A7A4B)
val ErrorRed = Color(0xFFB8332A)
