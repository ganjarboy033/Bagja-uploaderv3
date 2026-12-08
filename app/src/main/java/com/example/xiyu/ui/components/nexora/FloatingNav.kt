package com.example.xiyu.ui.components.nexora

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.theme.nexora.MotionLevel
import com.example.xiyu.ui.theme.nexora.Nx

enum class Tab(val label: String, val icon: ImageVector) {
    PHOTOS("Foto", Icons.Rounded.PhotoLibrary),
    SAFE("Aman", Icons.Rounded.Lock),
    ALBUMS("Album", Icons.Rounded.Collections),
    SEARCH("Cari", Icons.Rounded.Search),
}

/** Floating glass capsule navigation bar with spring-sliding indicator pill. */
@Composable
fun FloatingNav(
    current: Tab,
    showLabels: Boolean,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val off = t.motion == MotionLevel.OFF
    val haptic = LocalHapticFeedback.current
    val tabs = Tab.entries

    GlassSurface(
        modifier = modifier.fillMaxWidth().widthIn(max = 460.dp).height(68.dp),
        shape = CircleShape,
        strong = true,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val itemW: Dp = maxWidth / tabs.size
            val x by animateDpAsState(itemW * current.ordinal, nxSpring(off), label = "nx_indicator")

            Box(
                Modifier
                    .offset { IntOffset(x.roundToPx(), 0) }
                    .width(itemW)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(t.accent.copy(alpha = if (t.isDark) 0.34f else 0.26f), t.accent.copy(alpha = 0.12f)),
                        ),
                    )
                    .border(1.dp, t.accent.copy(alpha = 0.28f), CircleShape),
            )

            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                tabs.forEach { tab ->
                    val selected = tab == current
                    val tint by animateColorAsState(if (selected) t.accent else t.palette.muted, label = "nx_nav_tint")
                    val scale by animateFloatAsState(if (selected) 1.18f else 1f, nxSpring(off, 0.5f, 450f), label = "nx_nav_scale")
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .pressable {
                                if (tab != current) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(tab)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                        )
                        if (showLabels) {
                            Text(
                                tab.label,
                                color = tint,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
