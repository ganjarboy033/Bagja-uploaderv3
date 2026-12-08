package com.example.xiyu.ui.components.nexora

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.xiyu.ui.theme.nexora.Nx

/**
 * Translucent liquid-glass surface: alpha-layered surface + diagonal white sheen + bright vertical edge + soft shadow.
 * Intentionally avoids expensive real-time RenderEffect blur so it runs smoothly across Android 8+ devices.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Nx.tokens.radius),
    strong: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val t = Nx.tokens
    val alpha = if (strong) (t.cardAlpha + 0.18f).coerceAtMost(0.96f) else t.cardAlpha
    val sheen = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (t.isDark) 0.10f else 0.50f),
            Color.Transparent,
            Color.White.copy(alpha = if (t.isDark) 0.05f else 0.22f),
        ),
    )
    val edge = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (t.isDark) 0.26f else 0.85f),
            Color.White.copy(alpha = if (t.isDark) 0.06f else 0.12f),
        ),
    )
    val base = modifier
        .shadow(
            elevation = 8.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(0.10f),
            spotColor = Color.Black.copy(0.20f),
        )
        .clip(shape)
        .background(t.palette.surface.copy(alpha = alpha))
        .background(sheen)
        .border(1.dp, edge, shape)
    Box(
        modifier = if (onClick != null) base.pressable(onClick = onClick) else base,
        content = content,
    )
}

/** Grouped list item corner shape: large outer ends, tight 8.dp inner corners (Google Photos Lavender style). */
@Composable
fun groupShape(index: Int, count: Int): Shape {
    val big = Nx.tokens.radius
    val small = 8.dp
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

val PillShape: Shape = CircleShape
