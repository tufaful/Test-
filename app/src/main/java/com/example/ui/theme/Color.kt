package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Dark Precision Studio Palette
val DarkBackground = Color(0xFF0D1117)
val DarkSurface = Color(0xFF161B22)
val DarkSurfaceVariant = Color(0xFF1F2937)
val DarkBorder = Color(0xFF30363D)
val DarkOnBackground = Color(0xFFF1F5F9)
val DarkOnSurface = Color(0xFFE2E8F0)
val DarkOnSurfaceMuted = Color(0xFF94A3B8)

val TealPrimaryDark = Color(0xFF2DD4BF)
val TealOnPrimaryDark = Color(0xFF042F2E)
val TealContainerDark = Color(0xFF115E59)
val SkySecondaryDark = Color(0xFF38BDF8)
val SkyContainerDark = Color(0xFF0C4A6E)
val AmberTertiaryDark = Color(0xFFFBBF24)
val CoralErrorDark = Color(0xFFF43F5E)

// Light Precision Studio Palette
val LightBackground = Color(0xFFF8FAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFE2E8F0)
val LightBorder = Color(0xFFCBD5E1)
val LightOnBackground = Color(0xFF0F172A)
val LightOnSurface = Color(0xFF1E293B)
val LightOnSurfaceMuted = Color(0xFF64748B)

val TealPrimaryLight = Color(0xFF0F766E)
val TealOnPrimaryLight = Color(0xFFFFFFFF)
val TealContainerLight = Color(0xFFCCFBF1)
val SkySecondaryLight = Color(0xFF0284C7)
val SkyContainerLight = Color(0xFFE0F2FE)
val AmberTertiaryLight = Color(0xFFD97706)
val CoralErrorLight = Color(0xFFE11D48)

// Semantic status badges
val StatusOkGreen = Color(0xFF10B981)
val StatusWarnAmber = Color(0xFFF59E0B)
val StatusErrorCoral = Color(0xFFF43F5E)
val MethodGetSky = Color(0xFF38BDF8)
val MethodPostEmerald = Color(0xFF34D399)
val MethodOtherViolet = Color(0xFFA78BFA)

// Code Editor Syntax Palettes (Precision Studio Dark & Light)
data class SyntaxPalette(
    val gutterBg: Color,
    val lineNumber: Color,
    val foreground: Color,
    val keyword: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val tag: Color,
    val variable: Color
)

val DarkSyntaxPalette = SyntaxPalette(
    gutterBg = Color(0xFF111827),
    lineNumber = Color(0xFF475569),
    foreground = DarkOnSurface,
    keyword = Color(0xFFC084FC),
    string = Color(0xFF34D399),
    number = AmberTertiaryDark,
    comment = Color(0xFF64748B),
    tag = SkySecondaryDark,
    variable = Color(0xFFFB7185)
)

val LightSyntaxPalette = SyntaxPalette(
    gutterBg = LightBackground,
    lineNumber = Color(0xFF94A3B8),
    foreground = LightOnBackground,
    keyword = Color(0xFF7C3AED),
    string = Color(0xFF059669),
    number = AmberTertiaryLight,
    comment = LightOnSurfaceMuted,
    tag = SkySecondaryLight,
    variable = CoralErrorLight
)
