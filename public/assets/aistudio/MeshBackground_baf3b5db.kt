package com.nexoracloud.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.ui.theme.Palette

private fun DrawScope.blob(color: Color, cx: Float, cy: Float, r: Float, alpha: Float) {
    val center = Offset(cx, cy)
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = center, radius = r),
        radius = r,
        center = center,
    )
}

private fun DrawScope.drawMesh(p: Palette, accent: Color, a: Float, b: Float, c: Float) {
    val w = size.width
    val h = size.height
    blob(p.mesh1, w * (0.05f + 0.45f * a), h * (0.05f + 0.20f * b), w * 1.05f, 0.85f)
    blob(p.mesh2, w * (1.00f - 0.40f * b), h * (0.28f + 0.18f * c), w * 1.00f, 0.80f)
    blob(p.mesh3, w * (0.20f + 0.40f * c), h * (0.98f - 0.22f * a), w * 1.10f, 0.80f)
    blob(accent, w * (0.90f - 0.30f * a), h * (0.72f + 0.12f * b), w * 0.60f, 0.22f)
    // kilau diagonal tipis ala permukaan kaca
    drawRect(
        brush = Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.White.copy(alpha = 0.08f)),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
    )
}

/** Latar "liquid": gumpalan warna yang bergerak pelan. Statis bila animasi dimatikan. */
@Composable
fun MeshBackground(modifier: Modifier = Modifier) {
    val t = Nx.tokens
    val animate = t.animatedBg && t.motion == MotionLevel.PREMIUM
    Box(modifier.fillMaxSize().background(t.palette.bg)) {
        if (animate) {
            val inf = rememberInfiniteTransition(label = "mesh")
            val a = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(23000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
            val b = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(31000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
            val c = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(41000, easing = LinearEasing), RepeatMode.Reverse), label = "c")
            Box(Modifier.fillMaxSize().drawBehind { drawMesh(t.palette, t.accent, a.value, b.value, c.value) })
        } else {
            Box(Modifier.fillMaxSize().drawBehind { drawMesh(t.palette, t.accent, 0.5f, 0.5f, 0.5f) })
        }
    }
}
