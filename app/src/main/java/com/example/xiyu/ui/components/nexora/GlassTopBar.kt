package com.example.xiyu.ui.components.nexora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.theme.nexora.Nx

/** Capsule-shaped liquid glass top bar with search trigger and gradient avatar pill. */
@Composable
fun GlassTopBar(
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Cari di Nexora Cloud",
    avatarLabel: String = "N",
) {
    val t = Nx.tokens
    GlassSurface(
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = CircleShape,
        strong = true,
        onClick = onSearch,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp).height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = t.palette.muted, modifier = Modifier.size(22.dp))
            Text(
                text = placeholder,
                color = t.palette.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(t.accent, t.accent.copy(alpha = 0.55f))))
                    .pressable(onClick = onProfile),
                contentAlignment = Alignment.Center,
            ) {
                Text(avatarLabel, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
    }
}
