package com.nexoracloud.app.ui.theme

import android.app.Activity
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
import com.nexoracloud.app.data.SettingsStore

/** Token desain yang dibaca semua komponen (warna sudah beranimasi saat ganti tema). */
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

@Composable
fun NexoraTheme(settings: SettingsStore, content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    val dark = when (settings.darkMode) {
        DarkMode.SYSTEM -> system
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    val pack = packFor(settings.themeId)
    val target = if (dark) pack.dark else pack.light
    val accentTarget = if (dark) lerp(pack.accent, Color.White, 0.28f) else pack.accent

    val spec = tween<Color>(if (settings.motion == MotionLevel.OFF) 0 else 550)
    val bg by animateColorAsState(target.bg, spec, label = "bg")
    val surface by animateColorAsState(target.surface, spec, label = "surface")
    val variant by animateColorAsState(target.variant, spec, label = "variant")
    val text by animateColorAsState(target.text, spec, label = "text")
    val muted by animateColorAsState(target.muted, spec, label = "muted")
    val m1 by animateColorAsState(target.mesh1, spec, label = "m1")
    val m2 by animateColorAsState(target.mesh2, spec, label = "m2")
    val m3 by animateColorAsState(target.mesh3, spec, label = "m3")
    val accent by animateColorAsState(accentTarget, spec, label = "accent")

    val palette = Palette(bg, surface, variant, text, muted, m1, m2, m3)
    val container = lerp(accent, surface, if (dark) 0.78f else 0.86f)
    val onPrimary = if (dark) Color(0xFF101018) else Color.White

    val scheme = if (dark) {
        darkColorScheme(
            primary = accent, onPrimary = onPrimary, primaryContainer = container, onPrimaryContainer = text,
            secondary = accent, background = bg, onBackground = text, surface = surface, onSurface = text,
            surfaceVariant = variant, onSurfaceVariant = muted, outline = muted.copy(alpha = 0.4f),
            outlineVariant = accent.copy(alpha = 0.18f),
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = onPrimary, primaryContainer = container, onPrimaryContainer = text,
            secondary = accent, background = bg, onBackground = text, surface = surface, onSurface = text,
            surfaceVariant = variant, onSurfaceVariant = muted, outline = muted.copy(alpha = 0.4f),
            outlineVariant = accent.copy(alpha = 0.18f),
        )
    }

    val tokens = NexoraTokens(
        pack = pack, isDark = dark, palette = palette, accent = accent, motion = settings.motion,
        animatedBg = settings.animatedBg, cardAlpha = settings.cardAlpha,
        radius = pack.radiusDp.dp, gridColumns = settings.gridColumns,
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalNexora provides tokens) {
        MaterialTheme(colorScheme = scheme) {
            Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent, contentColor = text) {
                content()
            }
        }
    }
}
