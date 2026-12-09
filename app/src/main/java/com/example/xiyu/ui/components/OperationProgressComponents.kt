package com.example.xiyu.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.theme.LocalKruzenPalette
import com.example.xiyu.ui.theme.LocalKruzenUiTokens
import kotlin.math.exp

data class OperationProgressState(
    val isActive: Boolean = false,
    val stageLabel: String = "",
    val percent: Int = 0,
    val detailText: String? = null
)

object ProgressMath {
    fun clamp(percent: Int): Int = percent.coerceIn(0, 100)

    fun fractionPercent(current: Int, total: Int, minPct: Int = 0, maxPct: Int = 100): Int {
        if (total <= 0) return minPct.coerceIn(0, 100)
        val ratio = current.toDouble() / total.toDouble()
        val mapped = minPct + (ratio * (maxPct - minPct))
        return mapped.toInt().coerceIn(minPct.coerceIn(0, 100), maxPct.coerceIn(0, 100))
    }

    /**
     * Computes deterministic 0–99% progress for HTTP streaming downloads.
     * Uses exact ratio when Content-Length is provided, or an asymptotic curve when chunked (-1).
     */
    fun streamDownloadPercent(
        bytesRead: Long,
        contentLength: Long,
        minPct: Int = 5,
        maxPct: Int = 95
    ): Int {
        if (bytesRead <= 0L) return minPct.coerceIn(0, 100)
        if (contentLength > 0L) {
            val ratio = (bytesRead.toDouble() / contentLength.toDouble()).coerceIn(0.0, 1.0)
            return (minPct + ratio * (maxPct - minPct)).toInt().coerceIn(minPct, maxPct)
        }
        val span = (maxPct - minPct).coerceAtLeast(1)
        val estimated = minPct + ((1.0 - exp(-bytesRead.toDouble() / 262_144.0)) * span)
        return estimated.toInt().coerceIn(minPct, maxPct - 1)
    }
}

@Composable
fun OperationProgressCard(
    progress: OperationProgressState,
    modifier: Modifier = Modifier,
    testTagName: String? = null
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val clamped = progress.percent.coerceIn(0, 100)
    val animatedFraction by animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = tween(durationMillis = 180),
        label = "operation_progress_fraction"
    )

    AnimatedVisibility(
        visible = progress.isActive,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            color = palette.palePink.copy(alpha = if (tokens.isGlass) 0.55f else 0.72f),
            border = BorderStroke(1.dp, palette.rose.copy(alpha = 0.45f)),
            modifier = modifier
                .fillMaxWidth()
                .let { m -> if (testTagName != null) m.testTag(testTagName) else m }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = palette.rose,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = progress.stageLabel.ifBlank { "Memproses..." },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.dark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .background(palette.dark, RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$clamped%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.cream
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { animatedFraction },
                    color = palette.accent,
                    trackColor = palette.cardBg.copy(alpha = 0.75f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )

                if (!progress.detailText.isNullOrBlank()) {
                    Text(
                        text = progress.detailText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun InlineLinearProgressBar(
    stageLabel: String,
    percent: Int,
    modifier: Modifier = Modifier,
    detailText: String? = null
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val clamped = percent.coerceIn(0, 100)
    val animatedFraction by animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = tween(durationMillis = 160),
        label = "inline_progress_fraction"
    )

    Surface(
        shape = RoundedCornerShape(tokens.smallCornerRadius),
        color = palette.palePink.copy(alpha = 0.55f),
        border = BorderStroke(0.75.dp, palette.rose.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stageLabel.ifBlank { "Memproses..." },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$clamped%",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.rose
                )
            }
            LinearProgressIndicator(
                progress = { animatedFraction },
                color = palette.accent,
                trackColor = palette.cardBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            if (!detailText.isNullOrBlank()) {
                Text(
                    text = detailText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
