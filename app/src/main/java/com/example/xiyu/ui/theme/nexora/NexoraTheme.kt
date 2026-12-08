package com.example.xiyu.ui.theme.nexora

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** Design tokens consumed by all Nexora-compatible components (colors animate smoothly on theme change). */
data class NexoraTokens(
    val pack: ThemePack,
    val isDark: Boolean,
    val palette: Palette,
    val accent: Color,
    val motion: MotionLevel,
    val animatedBg: Boolean,
    val cardAlpha: Float,
    val radius: Dp,
    val gridColumns: Int,
)

val LocalNexora = compositionLocalOf<NexoraTokens> { error("NexoraTheme belum dipasang") }

object Nx {
    val tokens: NexoraTokens
        @Composable @ReadOnlyComposable get() = LocalNexora.current
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun NexoraTheme(
    settings: NexoraThemeSettings = NexoraThemeSettings(),
    applySystemBars: Boolean = true,
    wrapSurface: Boolean = true,
    content: @Composable () -> Unit,
) {
    val safeSettings = settings.normalized()
    val system = isSystemInDarkTheme()
    val dark = when (safeSettings.darkMode) {
        DarkMode.SYSTEM -> system
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    val pack = packFor(safeSettings.themeId)
    val target = if (dark) pack.dark else pack.light
    val accentTarget = if (dark) lerp(pack.accent, Color.White, 0.28f) else pack.accent

    val spec = tween<Color>(if (safeSettings.motion == MotionLevel.OFF) 0 else 550)
    val bg by animateColorAsState(target.bg, spec, label = "nx_bg")
    val surface by animateColorAsState(target.surface, spec, label = "nx_surface")
    val variant by animateColorAsState(target.variant, spec, label = "nx_variant")
    val text by animateColorAsState(target.text, spec, label = "nx_text")
    val muted by animateColorAsState(target.muted, spec, label = "nx_muted")
    val m1 by animateColorAsState(target.mesh1, spec, label = "nx_m1")
    val m2 by animateColorAsState(target.mesh2, spec, label = "nx_m2")
    val m3 by animateColorAsState(target.mesh3, spec, label = "nx_m3")
    val accent by animateColorAsState(accentTarget, spec, label = "nx_accent")

    val palette = Palette(bg, surface, variant, text, muted, m1, m2, m3)
    val container = lerp(accent, surface, if (dark) 0.78f else 0.86f)
    val onPrimary = if (dark) Color(0xFF101018) else Color.White

    val scheme = if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = text,
            secondary = accent,
            background = bg,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = variant,
            onSurfaceVariant = muted,
            outline = muted.copy(alpha = 0.4f),
            outlineVariant = accent.copy(alpha = 0.18f),
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = text,
            secondary = accent,
            background = bg,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = variant,
            onSurfaceVariant = muted,
            outline = muted.copy(alpha = 0.4f),
            outlineVariant = accent.copy(alpha = 0.18f),
        )
    }

    val tokens = NexoraTokens(
        pack = pack,
        isDark = dark,
        palette = palette,
        accent = accent,
        motion = safeSettings.motion,
        animatedBg = safeSettings.animatedBg,
        cardAlpha = safeSettings.cardAlpha,
        radius = pack.radiusDp.dp,
        gridColumns = safeSettings.gridColumns,
    )

    val view = LocalView.current
    if (applySystemBars && !view.isInEditMode) {
        SideEffect {
            view.context.findActivity()?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(LocalNexora provides tokens) {
        MaterialTheme(colorScheme = scheme) {
            if (wrapSurface) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent, contentColor = text) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}
