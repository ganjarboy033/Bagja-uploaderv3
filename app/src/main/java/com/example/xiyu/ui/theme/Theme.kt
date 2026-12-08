package com.example.xiyu.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.xiyu.data.model.ThemeMode
import com.example.xiyu.data.model.ThemeSettingsEntity
import com.example.xiyu.data.model.UiDensity
import com.example.xiyu.ui.components.nexora.MeshBackground
import com.example.xiyu.ui.theme.nexora.NexoraTheme
import com.example.xiyu.ui.theme.nexora.NexoraTokens
import com.example.xiyu.ui.theme.nexora.Nx

data class KruzenPalette(
    val cream: Color = BrandCream,
    val cardBg: Color = BrandCardBg,
    val dark: Color = BrandDark,
    val darkVariant: Color = BrandDarkVariant,
    val rose: Color = BrandRose,
    val softRose: Color = BrandSoftRose,
    val palePink: Color = BrandPalePink,
    val textDark: Color = BrandTextDark,
    val textMuted: Color = BrandTextMuted,
    val accent: Color = BrandAccent,
    val border: Color = BrandBorder,
    val success: Color = BrandSuccess,
    val error: Color = BrandError,
    val isDark: Boolean = false
)

data class KruzenUiTokens(
    val themeMode: ThemeMode = ThemeMode.DEFAULT_BRAND,
    val cornerRadiusDp: Int = 16,
    val uiDensity: UiDensity = UiDensity.NYAMAN,
    val isGlass: Boolean = false,
    val isNexoraActive: Boolean = false
) {
    val cardCornerRadius: Dp get() = cornerRadiusDp.coerceIn(6, 30).dp
    val smallCornerRadius: Dp get() = (cornerRadiusDp * 0.65f).toInt().coerceIn(6, 22).dp
    val isCompact: Boolean get() = uiDensity == UiDensity.COMPACT
    val cardPadding: Dp get() = if (isCompact) 11.dp else 16.dp
    val itemSpacing: Dp get() = if (isCompact) 5.dp else 9.dp
}

val DefaultKruzenPalette = KruzenPalette()
val DefaultKruzenUiTokens = KruzenUiTokens()

val LocalKruzenPalette = staticCompositionLocalOf { DefaultKruzenPalette }
val LocalKruzenUiTokens = staticCompositionLocalOf { DefaultKruzenUiTokens }

fun parseHexColorOrNull(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6 && clean.length != 8) return null
    return runCatching {
        val colorLong = clean.toLong(16)
        val argb = if (clean.length == 6) (0xFF000000L or colorLong) else colorLong
        Color(argb.toInt())
    }.getOrNull()
}

fun isGlassThemeMode(mode: ThemeMode): Boolean {
    return mode == ThemeMode.GLASS_LIGHT || mode == ThemeMode.GLASS_DARK || mode == ThemeMode.GLASS_AURORA
}

fun buildKruzenPalette(
    settings: ThemeSettingsEntity,
    systemDark: Boolean
): KruzenPalette {
    val base = when (settings.themeMode) {
        ThemeMode.DEFAULT_BRAND -> DefaultKruzenPalette
        ThemeMode.LIGHT -> KruzenPalette(
            cream = Color(0xFFF7F7FA),
            cardBg = Color(0xFFFFFFFF),
            dark = Color(0xFF1F2430),
            darkVariant = Color(0xFF343B4D),
            rose = Color(0xFF5D6B82),
            softRose = Color(0xFFE4E8F0),
            palePink = Color(0xFFEDF1F7),
            textDark = Color(0xFF1A1D24),
            textMuted = Color(0xFF667085),
            accent = Color(0xFFB88A44),
            border = Color(0xFFDDE2EB),
            success = BrandSuccess,
            error = BrandError,
            isDark = false
        )
        ThemeMode.DARK -> KruzenPalette(
            cream = Color(0xFF121417),
            cardBg = Color(0xFF1B1F24),
            dark = Color(0xFFE6ECF5),
            darkVariant = Color(0xFF252B33),
            rose = Color(0xFF8FA3BF),
            softRose = Color(0xFF28303B),
            palePink = Color(0xFF20262F),
            textDark = Color(0xFFF1F5F9),
            textMuted = Color(0xFF94A3B8),
            accent = Color(0xFFD9BA78),
            border = Color(0xFF2C323A),
            success = Color(0xFF4ADE80),
            error = Color(0xFFF87171),
            isDark = true
        )
        ThemeMode.AMOLED_BLACK -> KruzenPalette(
            cream = Color(0xFF000000),
            cardBg = Color(0xFF0B0D10),
            dark = Color(0xFFF8FAFC),
            darkVariant = Color(0xFF161A20),
            rose = Color(0xFF94A3B8),
            softRose = Color(0xFF181C24),
            palePink = Color(0xFF11141A),
            textDark = Color(0xFFFFFFFF),
            textMuted = Color(0xFF8B95A5),
            accent = Color(0xFFE2B76A),
            border = Color(0xFF1F242D),
            success = Color(0xFF4ADE80),
            error = Color(0xFFF87171),
            isDark = true
        )
        ThemeMode.GLASS_LIGHT -> KruzenPalette(
            cream = Color(0xFFEAF0FA),
            cardBg = Color(0xCCFFFFFF),
            dark = Color(0xFF1E293B),
            darkVariant = Color(0xFF334155),
            rose = Color(0xFF3B6FD8),
            softRose = Color(0x99DBEAFE),
            palePink = Color(0xB3E4EEFF),
            textDark = Color(0xFF0F172A),
            textMuted = Color(0xFF475569),
            accent = Color(0xFF0EA5E9),
            border = Color(0xCCF8FAFC),
            success = Color(0xFF15803D),
            error = Color(0xFFDC2626),
            isDark = false
        )
        ThemeMode.GLASS_DARK -> KruzenPalette(
            cream = Color(0xFF08141E),
            cardBg = Color(0xB80E2028),
            dark = Color(0xFFE2F5F2),
            darkVariant = Color(0xFF16323B),
            rose = Color(0xFF5EEAD4),
            softRose = Color(0x66163B3D),
            palePink = Color(0x7312313A),
            textDark = Color(0xFFF0FDFB),
            textMuted = Color(0xFF99B8B4),
            accent = Color(0xFF34D399),
            border = Color(0x555EEAD4),
            success = Color(0xFF4ADE80),
            error = Color(0xFFF87171),
            isDark = true
        )
        ThemeMode.GLASS_AURORA -> KruzenPalette(
            cream = Color(0xFF131024),
            cardBg = Color(0xB3201A36),
            dark = Color(0xFFFAF5FF),
            darkVariant = Color(0xFF31244D),
            rose = Color(0xFFF472B6),
            softRose = Color(0x663B224D),
            palePink = Color(0x732C1F48),
            textDark = Color(0xFFFDF4FF),
            textMuted = Color(0xFFC4B5FD),
            accent = Color(0xFF38BDF8),
            border = Color(0x66F472B6),
            success = Color(0xFF4ADE80),
            error = Color(0xFFFB7185),
            isDark = true
        )
        ThemeMode.SYSTEM -> if (systemDark) {
            KruzenPalette(
                cream = Color(0xFF121417),
                cardBg = Color(0xFF1B1F24),
                dark = Color(0xFFE6ECF5),
                darkVariant = Color(0xFF252B33),
                rose = Color(0xFF8FA3BF),
                softRose = Color(0xFF28303B),
                palePink = Color(0xFF20262F),
                textDark = Color(0xFFF1F5F9),
                textMuted = Color(0xFF94A3B8),
                accent = Color(0xFFD9BA78),
                border = Color(0xFF2C323A),
                success = Color(0xFF4ADE80),
                error = Color(0xFFF87171),
                isDark = true
            )
        } else {
            KruzenPalette(
                cream = Color(0xFFF7F7FA),
                cardBg = Color(0xFFFFFFFF),
                dark = Color(0xFF1F2430),
                darkVariant = Color(0xFF343B4D),
                rose = Color(0xFF5D6B82),
                softRose = Color(0xFFE4E8F0),
                palePink = Color(0xFFEDF1F7),
                textDark = Color(0xFF1A1D24),
                textMuted = Color(0xFF667085),
                accent = Color(0xFFB88A44),
                border = Color(0xFFDDE2EB),
                success = BrandSuccess,
                error = BrandError,
                isDark = false
            )
        }
    }

    val primaryOverride = parseHexColorOrNull(settings.customPrimaryHex)
    val secondaryOverride = parseHexColorOrNull(settings.customSecondaryHex)
    val accentOverride = parseHexColorOrNull(settings.customAccentHex)
    val textOverride = parseHexColorOrNull(settings.customTextHex)

    return base.copy(
        dark = primaryOverride ?: base.dark,
        rose = secondaryOverride ?: base.rose,
        accent = accentOverride ?: base.accent,
        textDark = textOverride ?: base.textDark
    )
}

fun buildNexoraBridgePalette(
    nx: NexoraTokens,
    settings: ThemeSettingsEntity
): KruzenPalette {
    val p = nx.palette
    val base = KruzenPalette(
        cream = p.bg,
        cardBg = p.surface.copy(alpha = nx.cardAlpha),
        dark = p.text,
        darkVariant = p.variant,
        rose = nx.accent,
        softRose = p.variant,
        palePink = p.variant.copy(alpha = if (nx.isDark) 0.78f else 0.88f),
        textDark = p.text,
        textMuted = p.muted,
        accent = nx.accent,
        border = if (nx.isDark) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.75f),
        success = if (nx.isDark) Color(0xFF4ADE80) else Color(0xFF15803D),
        error = if (nx.isDark) Color(0xFFF87171) else Color(0xFFDC2626),
        isDark = nx.isDark
    )

    val primaryOverride = parseHexColorOrNull(settings.customPrimaryHex)
    val secondaryOverride = parseHexColorOrNull(settings.customSecondaryHex)
    val accentOverride = parseHexColorOrNull(settings.customAccentHex)
    val textOverride = parseHexColorOrNull(settings.customTextHex)

    return base.copy(
        dark = primaryOverride ?: base.dark,
        rose = secondaryOverride ?: base.rose,
        accent = accentOverride ?: base.accent,
        textDark = textOverride ?: base.textDark
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun KruzenGlassBackdrop(
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    if (tokens.isNexoraActive) {
        MeshBackground(modifier = modifier)
        return
    }
    if (!tokens.isGlass) return

    val baseBrush = when (tokens.themeMode) {
        ThemeMode.GLASS_LIGHT -> Brush.linearGradient(
            colors = listOf(
                Color(0xFFF3F7FE),
                Color(0xFFE5EEFC),
                Color(0xFFEDE8FA)
            )
        )
        ThemeMode.GLASS_DARK -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF07111A),
                Color(0xFF0C222B),
                Color(0xFF0B2926)
            )
        )
        else -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF120F24),
                Color(0xFF1F1638),
                Color(0xFF102438)
            )
        )
    }

    val orbColor1 = when (tokens.themeMode) {
        ThemeMode.GLASS_LIGHT -> Color(0x6693C5FD)
        ThemeMode.GLASS_DARK -> Color(0x5510B981)
        else -> palette.rose.copy(alpha = 0.35f)
    }
    val orbColor2 = when (tokens.themeMode) {
        ThemeMode.GLASS_LIGHT -> Color(0x55C4B5FD)
        ThemeMode.GLASS_DARK -> Color(0x550EA5E9)
        else -> palette.accent.copy(alpha = 0.35f)
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(10.dp)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBrush)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier)
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbColor1, Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.16f),
                    radius = size.minDimension * 0.55f
                ),
                radius = size.minDimension * 0.55f,
                center = Offset(size.width * 0.18f, size.height * 0.16f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbColor2, Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.78f),
                    radius = size.minDimension * 0.62f
                ),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.85f, size.height * 0.78f)
            )
        }
    }
}

private fun scaledTypography(scale: Float, textColor: Color, mutedColor: Color): Typography {
    val s = scale.coerceIn(0.8f, 1.4f)
    return Typography(
        headlineLarge = Typography.headlineLarge.copy(
            fontSize = Typography.headlineLarge.fontSize * s,
            lineHeight = Typography.headlineLarge.lineHeight * s,
            color = textColor
        ),
        headlineMedium = Typography.headlineMedium.copy(
            fontSize = Typography.headlineMedium.fontSize * s,
            lineHeight = Typography.headlineMedium.lineHeight * s,
            color = textColor
        ),
        headlineSmall = Typography.headlineSmall.copy(
            fontSize = Typography.headlineSmall.fontSize * s,
            lineHeight = Typography.headlineSmall.lineHeight * s,
            color = textColor
        ),
        titleLarge = Typography.titleLarge.copy(
            fontSize = Typography.titleLarge.fontSize * s,
            lineHeight = Typography.titleLarge.lineHeight * s,
            color = textColor
        ),
        titleMedium = Typography.titleMedium.copy(
            fontSize = Typography.titleMedium.fontSize * s,
            lineHeight = Typography.titleMedium.lineHeight * s,
            color = textColor
        ),
        bodyLarge = Typography.bodyLarge.copy(
            fontSize = Typography.bodyLarge.fontSize * s,
            lineHeight = Typography.bodyLarge.lineHeight * s,
            color = textColor
        ),
        bodyMedium = Typography.bodyMedium.copy(
            fontSize = Typography.bodyMedium.fontSize * s,
            lineHeight = Typography.bodyMedium.lineHeight * s,
            color = mutedColor
        ),
        bodySmall = Typography.bodySmall.copy(
            fontSize = Typography.bodySmall.fontSize * s,
            lineHeight = Typography.bodySmall.lineHeight * s,
            color = mutedColor
        ),
        labelLarge = Typography.labelLarge.copy(
            fontSize = Typography.labelLarge.fontSize * s,
            lineHeight = Typography.labelLarge.lineHeight * s
        ),
        labelSmall = Typography.labelSmall.copy(
            fontSize = Typography.labelSmall.fontSize * s
        )
    )
}

@Composable
fun XIYUUploaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeSettings: ThemeSettingsEntity = ThemeSettingsEntity(),
    content: @Composable () -> Unit
) {
    val nxSettings = themeSettings.toNexoraSettings()

    NexoraTheme(
        settings = nxSettings,
        applySystemBars = false,
        wrapSurface = false
    ) {
        val nx = Nx.tokens
        val useNexora = themeSettings.nexoraEnabled

        val palette = if (useNexora) {
            buildNexoraBridgePalette(nx, themeSettings)
        } else {
            buildKruzenPalette(themeSettings, darkTheme)
        }

        val resolvedCornerDp = if (useNexora) {
            nx.pack.radiusDp
        } else {
            themeSettings.cornerRadiusDp.coerceIn(6, 30)
        }

        val uiTokens = KruzenUiTokens(
            themeMode = themeSettings.themeMode,
            cornerRadiusDp = resolvedCornerDp,
            uiDensity = themeSettings.uiDensity,
            isGlass = useNexora || isGlassThemeMode(themeSettings.themeMode),
            isNexoraActive = useNexora
        )

        val colorScheme = if (useNexora) {
            val container = lerp(palette.accent, nx.palette.surface, if (palette.isDark) 0.78f else 0.86f)
            val onPrimary = if (palette.isDark) Color(0xFF101018) else Color.White
            if (palette.isDark) {
                darkColorScheme(
                    primary = palette.accent,
                    onPrimary = onPrimary,
                    primaryContainer = container,
                    onPrimaryContainer = palette.textDark,
                    secondary = palette.rose,
                    onSecondary = onPrimary,
                    secondaryContainer = palette.softRose,
                    onSecondaryContainer = palette.textDark,
                    tertiary = palette.accent,
                    background = palette.cream,
                    onBackground = palette.textDark,
                    surface = nx.palette.surface,
                    onSurface = palette.textDark,
                    surfaceVariant = nx.palette.variant,
                    onSurfaceVariant = palette.textMuted,
                    outline = palette.textMuted.copy(alpha = 0.4f),
                    outlineVariant = palette.accent.copy(alpha = 0.18f)
                )
            } else {
                lightColorScheme(
                    primary = palette.accent,
                    onPrimary = onPrimary,
                    primaryContainer = container,
                    onPrimaryContainer = palette.textDark,
                    secondary = palette.rose,
                    onSecondary = onPrimary,
                    secondaryContainer = palette.softRose,
                    onSecondaryContainer = palette.textDark,
                    tertiary = palette.accent,
                    background = palette.cream,
                    onBackground = palette.textDark,
                    surface = nx.palette.surface,
                    onSurface = palette.textDark,
                    surfaceVariant = nx.palette.variant,
                    onSurfaceVariant = palette.textMuted,
                    outline = palette.textMuted.copy(alpha = 0.4f),
                    outlineVariant = palette.accent.copy(alpha = 0.18f)
                )
            }
        } else if (palette.isDark) {
            darkColorScheme(
                primary = palette.dark,
                onPrimary = Color(0xFF111418),
                primaryContainer = palette.palePink,
                onPrimaryContainer = palette.textDark,
                secondary = palette.rose,
                onSecondary = Color(0xFF111418),
                secondaryContainer = palette.softRose,
                onSecondaryContainer = palette.textDark,
                tertiary = palette.accent,
                background = palette.cream,
                onBackground = palette.textDark,
                surface = palette.cardBg,
                onSurface = palette.textDark,
                surfaceVariant = palette.cream,
                onSurfaceVariant = palette.textMuted,
                outline = palette.border
            )
        } else {
            lightColorScheme(
                primary = palette.dark,
                onPrimary = palette.cream,
                primaryContainer = palette.palePink,
                onPrimaryContainer = palette.dark,
                secondary = palette.rose,
                onSecondary = palette.cream,
                secondaryContainer = palette.softRose,
                onSecondaryContainer = palette.dark,
                tertiary = palette.accent,
                background = palette.cream,
                onBackground = palette.textDark,
                surface = palette.cardBg,
                onSurface = palette.textDark,
                surfaceVariant = palette.cream,
                onSurfaceVariant = palette.textMuted,
                outline = palette.border
            )
        }

        val shapes = Shapes(
            extraSmall = RoundedCornerShape((uiTokens.cornerRadiusDp * 0.4f).toInt().coerceIn(4, 12).dp),
            small = RoundedCornerShape(uiTokens.smallCornerRadius),
            medium = RoundedCornerShape(uiTokens.cardCornerRadius),
            large = RoundedCornerShape((uiTokens.cornerRadiusDp + 4).coerceIn(10, 32).dp),
            extraLarge = RoundedCornerShape((uiTokens.cornerRadiusDp + 8).coerceIn(14, 34).dp)
        )

        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                view.context.findActivity()?.window?.let { window ->
                    @Suppress("DEPRECATION")
                    window.statusBarColor = if (useNexora) Color.Transparent.toArgb() else colorScheme.background.toArgb()
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !palette.isDark
                    controller.isAppearanceLightNavigationBars = !palette.isDark
                }
            }
        }

        val currentDensity = LocalDensity.current
        val customDensity = Density(
            density = currentDensity.density,
            fontScale = (currentDensity.fontScale * themeSettings.fontScale).coerceIn(0.75f, 1.8f)
        )

        CompositionLocalProvider(
            LocalKruzenPalette provides palette,
            LocalKruzenUiTokens provides uiTokens,
            LocalDensity provides customDensity
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = scaledTypography(themeSettings.fontScale, palette.textDark, palette.textMuted),
                shapes = shapes,
                content = content
            )
        }
    }
}
