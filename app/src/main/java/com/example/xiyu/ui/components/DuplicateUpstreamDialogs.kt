package com.example.xiyu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.data.model.DuplicateRepoOptions
import com.example.xiyu.data.model.GitHubRepo
import com.example.xiyu.data.model.RepoUpstreamEntity
import com.example.xiyu.data.model.UpstreamDiffResult
import com.example.xiyu.ui.theme.LocalKruzenPalette
import com.example.xiyu.ui.theme.LocalKruzenUiTokens
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.launch

@Composable
fun DuplicateRepoDialog(
    appViewModel: AppStateViewModel,
    ownRepos: List<GitHubRepo>,
    initialSourceRepo: GitHubRepo?,
    ownerLogin: String,
    onDismiss: () -> Unit,
    onDuplicated: (GitHubRepo) -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current
    val scope = rememberCoroutineScope()
    val dashState by appViewModel.dashboardState.collectAsState()
    val isRefreshingRepos by appViewModel.isRefreshingRepos.collectAsState()
    val liveOwnRepos = dashState.repos.ifEmpty { ownRepos }

    var sourceMode by remember { mutableStateOf("OWN") } // "OWN" or "PUBLIC"
    var selectedOwnRepo by remember { mutableStateOf(initialSourceRepo ?: liveOwnRepos.firstOrNull()) }
    var publicSourceInput by remember {
        mutableStateOf(initialSourceRepo?.fullName ?: "")
    }
    var newRepoName by remember {
        val base = initialSourceRepo?.name ?: ownRepos.firstOrNull()?.name ?: "repo"
        mutableStateOf("$base-copy")
    }
    var descriptionInput by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(true) }
    var copyAllBranches by remember { mutableStateOf(false) }

    var nameCheckStatus by remember { mutableStateOf<String?>(null) }
    var isCheckingName by remember { mutableStateOf(false) }
    var isDuplicating by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var dupPercent by remember { mutableIntStateOf(0) }

    fun autoSuggestCopyName(sourceBase: String, suffix: String = "-copy") {
        scope.launch {
            isCheckingName = true
            val suggested = appViewModel.repository.suggestAvailableCopyName(
                targetOwner = ownerLogin,
                sourceRepoName = sourceBase,
                preferredSuffix = suffix
            )
            newRepoName = suggested
            nameCheckStatus = "✓ Nama \"$suggested\" tersedia!"
            isCheckingName = false
        }
    }

    LaunchedEffect(initialSourceRepo?.fullName) {
        val base = initialSourceRepo?.name ?: ownRepos.firstOrNull()?.name
        if (!base.isNullOrBlank()) {
            autoSuggestCopyName(base, "-copy")
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isDuplicating) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.FileCopy, contentDescription = null, tint = palette.rose)
                Text("Gandakan Repo Otomatis", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.dark)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ThinHighlightText(
                    text = "Salin struktur Git Tree, file, dan branch ke repositori baru dengan nama otomatis berbeda, sekaligus mencatat relasi upstream.",
                    color = palette.textMuted
                )

                // Source Type Switch: Own Repo vs Public owner/repo
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = sourceMode == "OWN",
                        onClick = { if (!isDuplicating) sourceMode = "OWN" },
                        enabled = !isDuplicating,
                        label = { Text("Repo Saya", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = sourceMode == "PUBLIC",
                        onClick = { if (!isDuplicating) sourceMode = "PUBLIC" },
                        enabled = !isDuplicating,
                        label = { Text("Public (owner/repo)", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (sourceMode == "OWN") {
                    SearchableDropdownField(
                        title = "Pilih Repo Sumber",
                        items = liveOwnRepos,
                        selectedItem = selectedOwnRepo,
                        selectedDisplayText = selectedOwnRepo?.fullName ?: "Pilih repositori...",
                        itemLabel = { it.fullName },
                        itemBadge = { if (it.isPrivate) "Private" else "Public" },
                        leadingIcon = Icons.Default.FolderCopy,
                        searchPlaceholder = "🔍 Cari repo yang akan digandakan...",
                        onSelect = { repo ->
                            selectedOwnRepo = repo
                            autoSuggestCopyName(repo.name, "-copy")
                        },
                        onRefresh = {
                            appViewModel.rescanAllRepositoriesWithSummary { summary, err ->
                                if (err == null) {
                                    toastController.showSuccess(
                                        summary?.buildToastMessage("Daftar repositori diperbarui")
                                            ?: "Daftar repositori diperbarui"
                                    )
                                } else {
                                    toastController.showError(err)
                                }
                            }
                        },
                        isRefreshing = isRefreshingRepos,
                        modifier = Modifier.fillMaxWidth(),
                        testTagName = "duplicate_source_own_dropdown"
                    )
                } else {
                    OutlinedTextField(
                        value = publicSourceInput,
                        onValueChange = { publicSourceInput = it },
                        label = { Text("Sumber Publik (owner/repo)") },
                        placeholder = { Text("misal: octocat/Hello-World") },
                        singleLine = true,
                        enabled = !isDuplicating,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier.fillMaxWidth().testTag("duplicate_public_source_input")
                    )
                }

                OutlinedTextField(
                    value = newRepoName,
                    onValueChange = {
                        newRepoName = it
                        nameCheckStatus = null
                    },
                    label = { Text("Nama Repo Tujuan Baru") },
                    singleLine = true,
                    enabled = !isDuplicating,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    isCheckingName = true
                                    val available = appViewModel.repository
                                        .checkRepoNameAvailable(ownerLogin, newRepoName)
                                        .getOrDefault(false)
                                    nameCheckStatus = if (available) {
                                        "✓ Tersedia di @$ownerLogin"
                                    } else {
                                        "⚠ Nama sudah terpakai (akan diberi sufiks otomatis)"
                                    }
                                    isCheckingName = false
                                }
                            },
                            enabled = !isDuplicating && newRepoName.isNotBlank()
                        ) {
                            if (isCheckingName) {
                                Text("...", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.rose)
                            } else {
                                Icon(Icons.Default.Verified, contentDescription = "Cek Nama", tint = palette.rose)
                            }
                        }
                    },
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth().testTag("duplicate_new_name_input")
                )

                // Quick suffix chips: -copy / -v2 / -backup
                val baseSrc = remember(sourceMode, selectedOwnRepo, publicSourceInput) {
                    if (sourceMode == "OWN") selectedOwnRepo?.name ?: "repo"
                    else publicSourceInput.substringAfterLast('/').trim().ifBlank { "repo" }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("-copy", "-v2", "-backup").forEach { suffix ->
                        AssistChip(
                            onClick = { if (!isDuplicating) autoSuggestCopyName(baseSrc, suffix) },
                            label = { Text(suffix, fontSize = 10.sp) }
                        )
                    }
                }

                if (!nameCheckStatus.isNullOrBlank()) {
                    ThinHighlightText(
                        text = nameCheckStatus!!,
                        color = if (nameCheckStatus!!.startsWith("✓")) Color(0xFF16A34A) else Color(0xFFD97706)
                    )
                }

                OutlinedTextField(
                    value = descriptionInput,
                    onValueChange = { descriptionInput = it },
                    label = { Text("Deskripsi (Opsional)") },
                    singleLine = true,
                    enabled = !isDuplicating,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Jadikan Privat (Private)", fontSize = 12.sp, color = palette.dark)
                    Switch(checked = isPrivate, onCheckedChange = { isPrivate = it }, enabled = !isDuplicating)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Salin Semua Branch", fontSize = 12.sp, color = palette.dark)
                        ThinHighlightText("OFF = Hanya main/default branch", color = palette.textMuted)
                    }
                    Switch(checked = copyAllBranches, onCheckedChange = { copyAllBranches = it }, enabled = !isDuplicating)
                }

                if (isDuplicating) {
                    InlineLinearProgressBar(
                        stageLabel = progressText.ifBlank { "Menggandakan repositori..." },
                        percent = dupPercent
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val srcPair = if (sourceMode == "OWN") {
                        val s = selectedOwnRepo
                        if (s == null) {
                            toastController.showError("Pilih repo sumber terlebih dahulu!")
                            return@Button
                        }
                        s.fullName.substringBefore('/') to s.name
                    } else {
                        val cleaned = publicSourceInput.trim().removePrefix("https://github.com/").trim('/')
                        if (!cleaned.contains('/')) {
                            toastController.showError("Masukkan sumber format owner/repo yang valid!")
                            return@Button
                        }
                        cleaned.substringBefore('/') to cleaned.substringAfter('/').substringBefore('/')
                    }
                    if (newRepoName.isBlank()) {
                        toastController.showError("Nama repo tujuan tidak boleh kosong!")
                        return@Button
                    }

                    isDuplicating = true
                    progressText = "Memulai duplikasi..."
                    dupPercent = 4
                    scope.launch {
                        appViewModel.repository.duplicateRepository(
                            options = DuplicateRepoOptions(
                                sourceOwner = srcPair.first,
                                sourceRepo = srcPair.second,
                                newRepoName = newRepoName.trim(),
                                description = descriptionInput.ifBlank { null },
                                isPrivate = isPrivate,
                                copyAllBranches = copyAllBranches
                            ),
                            onProgress = { progressText = it },
                            onProgressPercent = { msg, pct ->
                                scope.launch {
                                    progressText = msg
                                    dupPercent = pct
                                }
                            }
                        ).fold(
                            onSuccess = { created ->
                                isDuplicating = false
                                onDuplicated(created)
                            },
                            onFailure = { err ->
                                isDuplicating = false
                                toastController.showError("Gagal menggandakan repo: ${err.localizedMessage}")
                            }
                        )
                    }
                },
                enabled = !isDuplicating && newRepoName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                modifier = Modifier.testTag("confirm_duplicate_repo_btn")
            ) {
                Text(if (isDuplicating) "Menyalin ($dupPercent%)..." else "Gandakan Sekarang")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = { if (!isDuplicating) onDismiss() }, enabled = !isDuplicating) {
                Text("Batal")
            }
        },
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        containerColor = palette.cardBg
    )
}

@Composable
fun UpstreamSyncDialog(
    appViewModel: AppStateViewModel,
    targetRepo: GitHubRepo,
    savedUpstream: RepoUpstreamEntity?,
    onDismiss: () -> Unit,
    onSynced: (String) -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current
    val scope = rememberCoroutineScope()

    val targetOwner = remember(targetRepo.fullName) { targetRepo.fullName.substringBefore('/') }
    var upstreamInput by remember(targetRepo.fullName, savedUpstream) {
        mutableStateOf(savedUpstream?.upstreamFullName ?: "")
    }
    var targetBranch by remember(targetRepo.fullName) { mutableStateOf(targetRepo.defaultBranch.ifBlank { "main" }) }
    var upstreamBranch by remember(targetRepo.fullName) { mutableStateOf(targetRepo.defaultBranch.ifBlank { "main" }) }

    var diffResult by remember { mutableStateOf<UpstreamDiffResult?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var checkPercent by remember { mutableIntStateOf(0) }
    var isSyncing by remember { mutableStateOf(false) }
    var syncProgress by remember { mutableStateOf("") }
    var syncPercent by remember { mutableIntStateOf(0) }

    fun parseUpstream(): Pair<String, String>? {
        val clean = upstreamInput.trim().removePrefix("https://github.com/").trim('/')
        if (!clean.contains('/')) return null
        return clean.substringBefore('/') to clean.substringAfter('/').substringBefore('/')
    }

    AlertDialog(
        onDismissRequest = { if (!isSyncing) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Sync, contentDescription = null, tint = palette.rose)
                Text("Upstream Sync", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.dark)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Repo Anda: ${targetRepo.fullName}",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = palette.dark
                )
                ThinHighlightText(
                    text = "Periksa pembaruan tree terbaru dari repo sumber (hasil Gandakan Repo atau repo publik mana saja) dan tarik commit sinkronisasi ke branch Anda.",
                    color = palette.textMuted
                )

                OutlinedTextField(
                    value = upstreamInput,
                    onValueChange = {
                        upstreamInput = it
                        diffResult = null
                    },
                    label = { Text("Sumber Upstream (owner/repo)") },
                    placeholder = { Text("misal: pemilik-asli/nama-repo") },
                    singleLine = true,
                    enabled = !isSyncing,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth().testTag("upstream_source_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = upstreamBranch,
                        onValueChange = { upstreamBranch = it; diffResult = null },
                        label = { Text("Branch Upstream") },
                        singleLine = true,
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = targetBranch,
                        onValueChange = { targetBranch = it; diffResult = null },
                        label = { Text("Branch Anda") },
                        singleLine = true,
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedButton(
                    onClick = {
                        val up = parseUpstream()
                        if (up == null) {
                            toastController.showError("Isi sumber upstream dengan format owner/repo!")
                            return@OutlinedButton
                        }
                        isChecking = true
                        checkPercent = 25
                        scope.launch {
                            appViewModel.repository.checkUpstreamDiff(
                                targetOwner = targetOwner,
                                targetRepo = targetRepo.name,
                                targetBranch = targetBranch.ifBlank { "main" },
                                upstreamOwner = up.first,
                                upstreamRepo = up.second,
                                upstreamBranch = upstreamBranch.ifBlank { "main" }
                            ).fold(
                                onSuccess = { res ->
                                    checkPercent = 100
                                    diffResult = res
                                    isChecking = false
                                },
                                onFailure = { err ->
                                    checkPercent = 0
                                    isChecking = false
                                    toastController.showError("Gagal cek upstream: ${err.localizedMessage}")
                                }
                            )
                        }
                    },
                    enabled = !isChecking && !isSyncing && upstreamInput.isNotBlank(),
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth().testTag("check_upstream_diff_btn")
                ) {
                    Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isChecking) "Memeriksa Upstream ($checkPercent%)..." else "Cek Pembaruan Upstream",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (isChecking) {
                    InlineLinearProgressBar(
                        stageLabel = "Membandingkan commit dengan upstream...",
                        percent = checkPercent
                    )
                }

                diffResult?.let { diff ->
                    val statusColor = when (diff.status) {
                        "identical" -> Color(0xFF16A34A)
                        "behind", "diverged" -> Color(0xFFD97706)
                        else -> palette.rose
                    }
                    Surface(
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        color = statusColor.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Status: ${diff.status.uppercase()} (${diff.behindBy} perubahan baru)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = statusColor
                            )
                            Text(diff.summaryMessage, fontSize = 11.sp, color = palette.dark)
                        }
                    }
                }

                if (isSyncing) {
                    InlineLinearProgressBar(
                        stageLabel = syncProgress.ifBlank { "Menyinkronkan..." },
                        percent = syncPercent
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val up = parseUpstream()
                    if (up == null) {
                        toastController.showError("Isi sumber upstream dengan format owner/repo!")
                        return@Button
                    }
                    isSyncing = true
                    syncProgress = "Menyinkronkan dari ${up.first}/${up.second}..."
                    syncPercent = 5
                    scope.launch {
                        appViewModel.repository.syncFromUpstream(
                            targetOwner = targetOwner,
                            targetRepo = targetRepo.name,
                            targetBranch = targetBranch.ifBlank { "main" },
                            upstreamOwner = up.first,
                            upstreamRepo = up.second,
                            upstreamBranch = upstreamBranch.ifBlank { "main" },
                            onProgress = { syncProgress = it },
                            onProgressPercent = { msg, pct ->
                                scope.launch {
                                    syncProgress = msg
                                    syncPercent = pct
                                }
                            }
                        ).fold(
                            onSuccess = { res ->
                                isSyncing = false
                                val msg = if (res.fileCount == 0) {
                                    "${targetRepo.name} sudah sama persis dengan upstream!"
                                } else {
                                    "${res.fileCount} pembaruan dari ${up.first}/${up.second} berhasil disinkronkan!"
                                }
                                onSynced(msg)
                            },
                            onFailure = { err ->
                                isSyncing = false
                                toastController.showError("Sync upstream gagal: ${err.localizedMessage}")
                            }
                        )
                    }
                },
                enabled = !isSyncing && upstreamInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                modifier = Modifier.testTag("confirm_upstream_sync_btn")
            ) {
                Text(if (isSyncing) "Sinkronkan ($syncPercent%)..." else "Sinkronkan Sekarang")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = { if (!isSyncing) onDismiss() }, enabled = !isSyncing) {
                Text("Tutup")
            }
        },
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        containerColor = palette.cardBg
    )
}
