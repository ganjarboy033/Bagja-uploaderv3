package com.example.xiyu.ui.components.nexora

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.theme.nexora.Nx

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    Box(modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        GlassSurface(Modifier.padding(4.dp)) {
            Column(
                Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = t.accent, modifier = Modifier.size(34.dp)) }
                Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, textAlign = TextAlign.Center)
                Text(message, color = t.palette.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                if (actionLabel != null && onAction != null) {
                    Box(
                        Modifier.clip(CircleShape).background(t.accent).pressable(onClick = onAction)
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                    ) { Text(actionLabel, color = Color.White, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
