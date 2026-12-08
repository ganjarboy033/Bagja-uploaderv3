package com.example.xiyu.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.theme.LocalKruzenPalette
import com.example.xiyu.ui.theme.LocalKruzenUiTokens

object GitHubLinkBuilder {
    fun repoUrl(fullName: String, htmlUrl: String? = null): String {
        return htmlUrl?.takeIf { it.isNotBlank() } ?: "https://github.com/${fullName.trim('/')}"
    }

    fun cloneHttpsUrl(fullName: String): String {
        return "https://github.com/${fullName.trim('/')}.git"
    }

    fun treeUrl(fullName: String, branch: String, path: String = ""): String {
        val cleanRepo = fullName.trim('/')
        val cleanBranch = branch.ifBlank { "main" }
        val cleanPath = path.trim('/')
        return if (cleanPath.isBlank()) {
            "https://github.com/$cleanRepo/tree/$cleanBranch"
        } else {
            "https://github.com/$cleanRepo/tree/$cleanBranch/$cleanPath"
        }
    }

    fun blobUrl(fullName: String, branch: String, path: String, htmlUrl: String? = null): String {
        if (!htmlUrl.isNullOrBlank()) return htmlUrl
        val cleanRepo = fullName.trim('/')
        val cleanBranch = branch.ifBlank { "main" }
        val cleanPath = path.trim('/')
        return "https://github.com/$cleanRepo/blob/$cleanBranch/$cleanPath"
    }

    fun rawUrl(fullName: String, branch: String, path: String, downloadUrl: String? = null): String {
        if (!downloadUrl.isNullOrBlank()) return downloadUrl
        val cleanRepo = fullName.trim('/')
        val cleanBranch = branch.ifBlank { "main" }
        val cleanPath = path.trim('/')
        return "https://raw.githubusercontent.com/$cleanRepo/$cleanBranch/$cleanPath"
    }

    fun cdnUrl(fullName: String, branch: String, path: String): String {
        val cleanRepo = fullName.trim('/')
        val cleanBranch = branch.ifBlank { "main" }
        val cleanPath = path.trim('/')
        return "https://cdn.jsdelivr.net/gh/$cleanRepo@$cleanBranch/$cleanPath"
    }

    fun actionsHubUrl(fullName: String): String {
        return "https://github.com/${fullName.trim('/')}/actions"
    }

    fun workflowRunUrl(fullName: String, runId: Long, htmlUrl: String? = null): String {
        return htmlUrl?.takeIf { it.isNotBlank() }
            ?: "https://github.com/${fullName.trim('/')}/actions/runs/$runId"
    }

    fun artifactBrowserUrl(fullName: String, runId: Long, artifactId: Long): String {
        return "https://github.com/${fullName.trim('/')}/actions/runs/$runId/artifacts/$artifactId"
    }

    fun releaseUrl(fullName: String, tagName: String, htmlUrl: String? = null): String {
        return htmlUrl?.takeIf { it.isNotBlank() }
            ?: "https://github.com/${fullName.trim('/')}/releases/tag/${tagName.trim()}"
    }

    fun commitUrl(fullName: String, commitSha: String?, htmlUrl: String? = null): String {
        if (!htmlUrl.isNullOrBlank()) return htmlUrl
        val sha = commitSha?.takeIf { it.isNotBlank() }
        return if (sha != null) {
            "https://github.com/${fullName.trim('/')}/commit/$sha"
        } else {
            "https://github.com/${fullName.trim('/')}/commits"
        }
    }
}

fun copyUrlToClipboard(
    context: Context,
    label: String,
    url: String,
    toastController: ToastController? = null
) {
    val cleanUrl = url.trim()
    if (cleanUrl.isBlank()) {
        toastController?.showError("URL tidak tersedia")
        return
    }
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, cleanUrl))
        toastController?.showSuccess("$label disalin ke clipboard!")
    } catch (e: Exception) {
        toastController?.showError("Gagal menyalin URL: ${e.localizedMessage ?: "error"}")
    }
}

fun openUrlInBrowser(
    context: Context,
    url: String,
    toastController: ToastController? = null
) {
    val cleanUrl = url.trim()
    if (cleanUrl.isBlank()) {
        toastController?.showError("URL tidak tersedia")
        return
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        toastController?.showError("Tidak dapat membuka browser: ${e.localizedMessage ?: "error"}")
    }
}

data class QuickLinkEntry(
    val title: String,
    val url: String,
    val subtitle: String? = null
)

@Composable
fun CopyAndOpenUrlButtons(
    url: String,
    label: String,
    modifier: Modifier = Modifier,
    copyText: String = "Salin URL",
    openText: String = "Buka Browser",
    compact: Boolean = true,
    copyTestTag: String? = null,
    openTestTag: String? = null
) {
    val context = LocalContext.current
    val toastController = LocalToastController.current
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = { copyUrlToClipboard(context, label, url, toastController) },
            shape = RoundedCornerShape(tokens.smallCornerRadius),
            border = BorderStroke(1.dp, palette.border),
            contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 4.dp) else PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .then(if (compact) Modifier.height(30.dp) else Modifier)
                .then(if (copyTestTag != null) Modifier.testTag(copyTestTag) else Modifier)
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = palette.dark, modifier = Modifier.size(13.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(copyText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
        }

        OutlinedButton(
            onClick = { openUrlInBrowser(context, url, toastController) },
            shape = RoundedCornerShape(tokens.smallCornerRadius),
            border = BorderStroke(1.dp, palette.rose.copy(alpha = 0.5f)),
            contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 4.dp) else PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .then(if (compact) Modifier.height(30.dp) else Modifier)
                .then(if (openTestTag != null) Modifier.testTag(openTestTag) else Modifier)
        ) {
            Icon(Icons.Default.OpenInNew, contentDescription = null, tint = palette.rose, modifier = Modifier.size(13.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(openText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.rose, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
fun QuickLinksModalDialog(
    title: String,
    links: List<QuickLinkEntry>,
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Link, contentDescription = null, tint = palette.rose)
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.dark)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                links.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        color = palette.cream.copy(alpha = 0.65f),
                        border = BorderStroke(0.75.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(entry.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                            if (!entry.subtitle.isNullOrBlank()) {
                                ThinHighlightText(entry.subtitle, color = palette.textMuted)
                            }
                            Text(
                                text = entry.url,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.rose,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            CopyAndOpenUrlButtons(
                                url = entry.url,
                                label = entry.title,
                                compact = true
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                shape = RoundedCornerShape(tokens.smallCornerRadius)
            ) {
                Text("Tutup")
            }
        },
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        containerColor = palette.cardBg
    )
}
