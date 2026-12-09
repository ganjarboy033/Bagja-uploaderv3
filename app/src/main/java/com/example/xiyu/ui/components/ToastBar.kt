package com.example.xiyu.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

enum class ToastType {
    SUCCESS, // Green
    ERROR,   // Red
    WARNING, // Yellow / Amber
    INFO     // Blue
}

data class ToastMessage(
    val id: Long = System.currentTimeMillis(),
    val message: String,
    val type: ToastType = ToastType.INFO,
    val isLoading: Boolean = false,
    val progressPercent: Int? = null,
    val detailText: String? = null,
    val durationMs: Long = 3500
)

class ToastController {
    var currentToast by mutableStateOf<ToastMessage?>(null)
        private set

    fun showSuccess(message: String) {
        show(message, ToastType.SUCCESS)
    }

    fun showError(message: String) {
        show(message, ToastType.ERROR, durationMs = 5000)
    }

    fun showWarning(message: String) {
        show(message, ToastType.WARNING, durationMs = 4500)
    }

    fun showInfo(message: String, isLoading: Boolean = false, progressPercent: Int? = null) {
        show(message, ToastType.INFO, isLoading = isLoading, progressPercent = progressPercent)
    }

    fun showProgress(message: String, percent: Int, detail: String? = null) {
        show(
            message = message,
            type = ToastType.INFO,
            isLoading = true,
            progressPercent = percent.coerceIn(0, 100),
            detailText = detail
        )
    }

    fun show(
        message: String,
        type: ToastType = ToastType.INFO,
        isLoading: Boolean = false,
        progressPercent: Int? = null,
        detailText: String? = null,
        durationMs: Long = 3500
    ) {
        currentToast = ToastMessage(
            message = message,
            type = type,
            isLoading = isLoading,
            progressPercent = progressPercent?.coerceIn(0, 100),
            detailText = detailText,
            durationMs = durationMs
        )
    }

    fun dismiss() {
        currentToast = null
    }
}

val LocalToastController = compositionLocalOf { ToastController() }

@Composable
fun ToastHost(
    controller: ToastController,
    modifier: Modifier = Modifier
) {
    val toast = controller.currentToast

    LaunchedEffect(toast) {
        if (toast != null && !toast.isLoading) {
            delay(toast.durationMs)
            if (controller.currentToast?.id == toast.id) {
                controller.dismiss()
            }
        }
    }

    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (toast != null) {
            val (bgColor, borderColor, textColor, icon) = when (toast.type) {
                ToastType.SUCCESS -> Quad(
                    Color(0xFF0F3822), // deep forest green
                    Color(0xFF22C55E), // green accent
                    Color(0xFFDCFCE7),
                    Icons.Default.CheckCircle
                )
                ToastType.ERROR -> Quad(
                    Color(0xFF3B1214), // deep maroon red
                    Color(0xFFEF4444), // red accent
                    Color(0xFFFEE2E2),
                    Icons.Default.Warning
                )
                ToastType.WARNING -> Quad(
                    Color(0xFF382A0F), // deep amber
                    Color(0xFFF59E0B), // amber accent
                    Color(0xFFFEF3C7),
                    Icons.Default.Warning
                )
                ToastType.INFO -> Quad(
                    Color(0xFF0F2642), // deep navy blue
                    Color(0xFF3B82F6), // blue accent
                    Color(0xFFDBEAFE),
                    Icons.Default.Info
                )
            }

            val pct = toast.progressPercent ?: if (toast.isLoading) 0 else null
            val animatedPct by animateFloatAsState(
                targetValue = (pct ?: 0) / 100f,
                animationSpec = tween(durationMillis = 160),
                label = "toast_progress_anim"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .border(1.dp, borderColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (toast.isLoading) {
                            if (pct != null) {
                                CircularProgressIndicator(
                                    progress = { animatedPct },
                                    color = borderColor,
                                    trackColor = textColor.copy(alpha = 0.2f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(19.dp)
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = borderColor,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        } else {
                            Icon(
                                imageVector = icon,
                                contentDescription = toast.type.name,
                                tint = borderColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = toast.message,
                                color = textColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!toast.detailText.isNullOrBlank()) {
                                Text(
                                    text = toast.detailText,
                                    color = textColor.copy(alpha = 0.78f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (pct != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(borderColor.copy(alpha = 0.22f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "$pct%",
                                    color = textColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            tint = textColor.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { controller.dismiss() }
                        )
                    }

                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { animatedPct },
                            color = borderColor,
                            trackColor = textColor.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
