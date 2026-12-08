package com.example.xiyu.ui.theme.nexora

import androidx.compose.runtime.Immutable

/**
 * Storage-agnostic theme configuration contract for NexoraTheme.
 * Host apps supply state via any persistence backend (SQLite, DataStore, in-memory)
 * through a thin adapter without coupling the theme module to business storage.
 */
@Immutable
data class NexoraThemeSettings(
    val themeId: UiThemeId = UiThemeId.LIQUID,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val motion: MotionLevel = MotionLevel.PREMIUM,
    val animatedBg: Boolean = true,
    val cardAlpha: Float = 0.62f,
    val gridColumns: Int = 3,
    val navLabels: Boolean = true,
) {
    fun normalized(): NexoraThemeSettings = copy(
        cardAlpha = cardAlpha.coerceIn(0.30f, 0.95f),
        gridColumns = gridColumns.coerceIn(2, 5),
    )
}

/**
 * Neutral reactive mutation contract used by reusable theme UI (e.g. AppearanceScreen).
 */
interface NexoraThemeController {
    val settings: NexoraThemeSettings
    fun update(transform: (NexoraThemeSettings) -> NexoraThemeSettings)

    fun setTheme(themeId: UiThemeId) = update { it.copy(themeId = themeId) }
    fun setDarkMode(darkMode: DarkMode) = update { it.copy(darkMode = darkMode) }
    fun setMotion(motion: MotionLevel) = update { it.copy(motion = motion) }
    fun setAnimatedBg(enabled: Boolean) = update { it.copy(animatedBg = enabled) }
    fun setNavLabels(enabled: Boolean) = update { it.copy(navLabels = enabled) }
    fun setGridColumns(columns: Int) = update { it.copy(gridColumns = columns.coerceIn(2, 5)) }
    fun setCardAlpha(alpha: Float) = update { it.copy(cardAlpha = alpha.coerceIn(0.30f, 0.95f)) }
}
