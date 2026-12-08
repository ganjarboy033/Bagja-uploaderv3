package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.delay

/** Pegas (spring) yang otomatis jadi instan bila animasi dimatikan. */
fun <T> nxSpring(off: Boolean, damping: Float = 0.62f, stiffness: Float = 380f): FiniteAnimationSpec<T> =
    if (off) snap() else spring(dampingRatio = damping, stiffness = stiffness)

/** Klik dengan efek mengempis kenyal saat ditekan (tanpa ripple bawaan). */
fun Modifier.pressable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val off = Nx.tokens.motion == MotionLevel.OFF
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = if (off) snap() else spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "press",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}

/** Muncul berurutan (fade + naik + sedikit membesar) untuk item ke-[index]. */
@Composable
fun Modifier.staggerIn(index: Int): Modifier {
    val premium = Nx.tokens.motion == MotionLevel.PREMIUM
    val progress = remember { Animatable(if (premium) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (premium) {
            delay(index.coerceIn(0, 14) * 40L)
            progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 220f))
        }
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * 48f
        val s = 0.94f + 0.06f * p
        scaleX = s
        scaleY = s
    }
}
