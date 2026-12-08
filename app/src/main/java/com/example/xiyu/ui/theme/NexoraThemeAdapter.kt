package com.example.xiyu.ui.theme

import com.example.xiyu.data.model.ThemeSettingsEntity
import com.example.xiyu.ui.theme.nexora.DarkMode
import com.example.xiyu.ui.theme.nexora.MotionLevel
import com.example.xiyu.ui.theme.nexora.NexoraThemeController
import com.example.xiyu.ui.theme.nexora.NexoraThemeSettings
import com.example.xiyu.ui.theme.nexora.UiThemeId

/**
 * Thin persistence adapter mapping host SQLite [ThemeSettingsEntity] to the storage-agnostic
 * [NexoraThemeSettings] contract and vice-versa.
 */
fun ThemeSettingsEntity.toNexoraSettings(): NexoraThemeSettings {
    val parsedThemeId = runCatching { UiThemeId.valueOf(nexoraThemeId) }.getOrDefault(UiThemeId.LIQUID)
    val parsedDarkMode = runCatching { DarkMode.valueOf(nexoraDarkMode) }.getOrDefault(DarkMode.SYSTEM)
    val parsedMotion = runCatching { MotionLevel.valueOf(nexoraMotionLevel) }.getOrDefault(MotionLevel.PREMIUM)
    return NexoraThemeSettings(
        themeId = parsedThemeId,
        darkMode = parsedDarkMode,
        motion = parsedMotion,
        animatedBg = nexoraAnimatedBg,
        cardAlpha = nexoraCardAlpha.coerceIn(0.30f, 0.95f),
        gridColumns = nexoraGridColumns.coerceIn(2, 5),
        navLabels = nexoraNavLabels,
    )
}

fun ThemeSettingsEntity.withNexoraSettings(
    nx: NexoraThemeSettings,
    nexoraEnabled: Boolean = true,
): ThemeSettingsEntity {
    val safe = nx.normalized()
    return copy(
        nexoraEnabled = nexoraEnabled,
        nexoraThemeId = safe.themeId.name,
        nexoraDarkMode = safe.darkMode.name,
        nexoraMotionLevel = safe.motion.name,
        nexoraAnimatedBg = safe.animatedBg,
        nexoraCardAlpha = safe.cardAlpha,
        nexoraGridColumns = safe.gridColumns,
        nexoraNavLabels = safe.navLabels,
    )
}

class SqliteNexoraThemeController(
    override val settings: NexoraThemeSettings,
    private val onPersist: (NexoraThemeSettings) -> Unit,
) : NexoraThemeController {
    override fun update(transform: (NexoraThemeSettings) -> NexoraThemeSettings) {
        onPersist(transform(settings).normalized())
    }
}
