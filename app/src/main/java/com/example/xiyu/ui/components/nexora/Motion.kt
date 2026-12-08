package com.example.xiyu.ui.components.nexora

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
import com.example.xiyu.ui.theme.nexora.MotionLevel
import com.example.xiyu.ui.theme.nexora.Nx
import kotlinx.coroutines.delay

/** Spring spec that automatically collapses to instant snap when motion is OFF. */
fun <T> nxSpring(off: Boolean, damping: Float = 0.62f, stiffness: Float = 380f): FiniteAnimationSpec<T> =
    if (off) snap() else spring(dampingRatio = damping, stiffness = stiffness)

/** Clickable modifier with bouncy scale press feedback. */
fun Modifier.pressable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val off = Nx.tokens.motion == MotionLevel.OFF
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = if (off) snap() else spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "nx_press",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}

/** Staggered entrance (fade + slide up + slight scale) for item at [index]. */
@Composable
fun Modifier.staggerIn(index: Int): Modifier {
    val premium = Nx.tokens.motion == MotionLevel.PREMIUM
    val progress = remember { Animatable(if (premium) 0f else 1f) }
    LaunchedEffect(premium) {
        if (premium) {
            delay(index.coerceIn(0, 14) * 40L)
            progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 220f))
        } else {
            progress.snapTo(1f)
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
