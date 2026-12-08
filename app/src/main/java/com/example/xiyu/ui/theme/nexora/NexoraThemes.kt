package com.example.xiyu.ui.theme.nexora

import androidx.compose.ui.graphics.Color

enum class UiThemeId { LIQUID, PHOTOS, MATERIAL3, AURORA, SAKURA, MIDNIGHT, FOREST, SUNSET }
enum class MotionLevel { PREMIUM, CALM, OFF }
enum class DarkMode { SYSTEM, LIGHT, DARK }

data class Palette(
    val bg: Color,
    val surface: Color,
    val variant: Color,
    val text: Color,
    val muted: Color,
    val mesh1: Color,
    val mesh2: Color,
    val mesh3: Color,
)

data class ThemePack(
    val id: UiThemeId,
    val name: String,
    val tagline: String,
    val accent: Color,
    val radiusDp: Int,
    val light: Palette,
    val dark: Palette,
)

private fun c(rgb: Long) = Color(0xFF000000L or rgb)
private fun pal(bg: Long, surface: Long, variant: Long, text: Long, muted: Long, m1: Long, m2: Long, m3: Long) =
    Palette(c(bg), c(surface), c(variant), c(text), c(muted), c(m1), c(m2), c(m3))

/** Exact 8 Nexora Theme Packs preserving original palettes, accents, taglines, and radii. */
val ThemePacks: List<ThemePack> = listOf(
    ThemePack(
        UiThemeId.LIQUID, "Liquid Glass", "Kaca perak berkilau", c(0x4F6BED), 28,
        light = pal(0xCFD6E2, 0xF4F7FC, 0xE3E9F3, 0x141A26, 0x566178, 0xFFFFFF, 0x9FB2D4, 0xD8C9E6),
        dark = pal(0x0D1118, 0x1A2130, 0x232C3F, 0xEEF2FB, 0x9AA6BF, 0x3A4A7A, 0x1D2A4A, 0x5A3D78),
    ),
    ThemePack(
        UiThemeId.PHOTOS, "Google Foto", "Bersih, putih, lavender", c(0x7C4DFF), 24,
        light = pal(0xFAF8FE, 0xFFFFFF, 0xF2EEF9, 0x181523, 0x655F78, 0xEDE7FF, 0xE0F0FF, 0xFDE7F3),
        dark = pal(0x110F18, 0x1B1826, 0x252134, 0xF5F3FF, 0xA9A1C2, 0x34255C, 0x1A2A4A, 0x4A1F3D),
    ),
    ThemePack(
        UiThemeId.MATERIAL3, "Material 3", "Dynamic color ala Android", c(0x6750A4), 28,
        light = pal(0xFEF7FF, 0xFFFFFF, 0xECE6F0, 0x1D1B20, 0x625B71, 0xEADDFF, 0xFFD8E4, 0xD0E8FF),
        dark = pal(0x141218, 0x211F26, 0x2B2930, 0xE6E0E9, 0xCAC4D0, 0x4F378B, 0x633B48, 0x1F3A5C),
    ),
    ThemePack(
        UiThemeId.AURORA, "Aurora", "Hijau-ungu langit utara", c(0x0EA5A4), 30,
        light = pal(0xE8F6F6, 0xF7FDFD, 0xD8EEEE, 0x0C2222, 0x456767, 0xA7F3D0, 0xC4B5FD, 0xA5F3FC),
        dark = pal(0x07141A, 0x0F2229, 0x163038, 0xE6FBFB, 0x8FB7B9, 0x0F766E, 0x5B21B6, 0x155E75),
    ),
    ThemePack(
        UiThemeId.SAKURA, "Sakura", "Pink lembut & hangat", c(0xDB2777), 30,
        light = pal(0xFDEEF4, 0xFFF8FB, 0xFBDFEB, 0x2A1019, 0x7A4A5C, 0xFBCFE8, 0xFDE68A, 0xE9D5FF),
        dark = pal(0x170B11, 0x26121B, 0x341A26, 0xFFEEF5, 0xC79BB0, 0x831843, 0x7C2D12, 0x581C87),
    ),
    ThemePack(
        UiThemeId.MIDNIGHT, "Midnight OLED", "Hitam pekat hemat baterai", c(0x60A5FA), 26,
        light = pal(0xE9EEF7, 0xF8FAFF, 0xDDE5F3, 0x0B1220, 0x4B5A75, 0xBFDBFE, 0xC7D2FE, 0xE0E7FF),
        dark = pal(0x000000, 0x0B0D12, 0x14181F, 0xF2F6FF, 0x8D98AD, 0x1E3A8A, 0x0F172A, 0x312E81),
    ),
    ThemePack(
        UiThemeId.FOREST, "Forest", "Hijau zamrud tenang", c(0x059669), 26,
        light = pal(0xEAF5EE, 0xF8FDF9, 0xD9ECDF, 0x0F2218, 0x4A6A57, 0xBBF7D0, 0xD9F99D, 0xA7F3D0),
        dark = pal(0x07130C, 0x102018, 0x182D22, 0xE9FBEF, 0x93B9A2, 0x14532D, 0x365314, 0x134E4A),
    ),
    ThemePack(
        UiThemeId.SUNSET, "Sunset", "Jingga senja menyala", c(0xEA580C), 30,
        light = pal(0xFFF1E6, 0xFFFAF5, 0xFFE2CC, 0x2A1508, 0x7F5A43, 0xFED7AA, 0xFECDD3, 0xFDE68A),
        dark = pal(0x170D07, 0x27150B, 0x361E10, 0xFFF1E6, 0xC9A58B, 0x9A3412, 0x9F1239, 0x854D0E),
    ),
)

fun packFor(id: UiThemeId): ThemePack = ThemePacks.first { it.id == id }
