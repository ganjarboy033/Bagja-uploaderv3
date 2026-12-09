package com.example.xiyu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.xiyu.data.model.GitHubRepo
import com.example.xiyu.data.model.UserProfile
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.navigation.Screen
import com.example.xiyu.ui.theme.*
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(
    appViewModel: AppStateViewModel,
    currentUser: UserProfile?,
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier
) {
    val repository = appViewModel.repository
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val toastController = LocalToastController.current

    val dashState by appViewModel.dashboardState.collectAsState()
    val repoUpstreams by appViewModel.repoUpstreams.collectAsState()
    val repos = dashState.repos
    val isLoadingRepos = dashState.isLoading
    val rateLimit by repository.rateLimit.collectAsState()
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    var repoToDelete by remember { mutableStateOf<GitHubRepo?>(null) }
    var showDuplicateDialog by remember { mutableStateOf(false) }
    var duplicateInitialSource by remember { mutableStateOf<GitHubRepo?>(null) }
    var upstreamSyncTarget by remember { mutableStateOf<GitHubRepo?>(null) }
    var repoSearchQuery by remember { mutableStateOf("") }
    var repoPrivacyFilter by remember { mutableStateOf("ALL") }

    fun manualRefreshRepos() {
        appViewModel.rescanAllRepositoriesWithSummary { summary, err ->
            if (err == null) {
                toastController.showSuccess(
                    summary?.buildToastMessage("Dashboard diperbarui")
                        ?: "Dashboard diperbarui!"
                )
            } else {
                toastController.showError("Gagal memuat repositori: $err")
            }
        }
    }

    LaunchedEffect(Unit) {
        appViewModel.ensureDashboardInitialized()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (tokens.isGlass) androidx.compose.ui.graphics.Color.Transparent else palette.cream)
            .verticalScroll(scrollState)
            .padding(
                start = if (tokens.isCompact) 14.dp else 20.dp,
                end = if (tokens.isCompact) 14.dp else 20.dp,
                top = if (tokens.isCompact) 12.dp else 16.dp,
                bottom = 48.dp
            )
            .testTag("dashboard_screen")
    ) {
        // Workspace greeting with Manual Refresh Control
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "KRUZENLAB WORKSPACE ⚡",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.rose,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Welcome back, ${currentUser?.name ?: currentUser?.login ?: "Developer"}.",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    color = palette.dark
                )
            }
            RefreshIconButton(
                isRefreshing = isLoadingRepos,
                contentDescription = "Refresh Dashboard",
                onClick = { manualRefreshRepos() },
                modifier = Modifier.testTag("refresh_dashboard_header_btn")
            )
        }
        ThinHighlightText("kruzenlab-uploader · Cloud Git Engine siap digunakan.")

        Spacer(modifier = Modifier.height(10.dp))

        OperationProgressCard(
            progress = dashState.operationProgress,
            modifier = Modifier.padding(bottom = 10.dp),
            testTagName = "dashboard_operation_progress_card"
        )

        // Account status card with live rate limit
        Surface(
            shape = RoundedCornerShape(20.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
            color = palette.cardBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!currentUser?.avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = currentUser?.avatarUrl,
                        contentDescription = "Avatar",
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(palette.dark),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⚡",
                            fontSize = 20.sp,
                            color = palette.cream
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "@${currentUser?.login ?: "guest"}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.dark
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ThinHighlightText(
                            text = if (rateLimit != null) "Quota: ${rateLimit?.remaining}/${rateLimit?.limit} reqs"
                            else "Connected via GitHub API"
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onNavigate(Screen.Login) },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(
                        text = "Switch",
                        fontSize = 11.sp,
                        color = palette.rose
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 3 Metric Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricCard(
                icon = Icons.Default.Folder,
                label = "Repositories",
                value = "${repos.size}",
                sub = "Siap dikelola",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Default.CloudUpload,
                label = "Batch Uploader",
                value = "Ready",
                sub = "ZIP · Atomic Tree",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Default.Bolt,
                label = "Rate Limit",
                value = "${rateLimit?.remaining ?: 5000}",
                sub = "Permintaan tersisa",
                palette = palette,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Quick Hub Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = { onNavigate(Screen.RepoExplorer) },
                shape = RoundedCornerShape(18.dp),
                color = palette.cardBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = palette.rose, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("File Manager", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.dark)
                    ThinHighlightText("CRUD file & folder cloud")
                }
            }

            Surface(
                onClick = { onNavigate(Screen.WorkflowRelease) },
                shape = RoundedCornerShape(18.dp),
                color = palette.cardBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Icon(Icons.Default.PlayCircle, contentDescription = null, tint = palette.dark, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Workflows & CI", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.dark)
                    ThinHighlightText("Actions run & Releases")
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Main CTA Card: Start Atomic Upload
        Surface(
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
            color = palette.cardBg,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "ATOMIC BATCH UPLOADER",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.rose,
                            letterSpacing = 1.6.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Unggah Proyek ke GitHub.",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = palette.dark
                        )
                    }
                    Text(
                        text = "⚡",
                        fontSize = 26.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Ekstrak file .zip otomatis, periksa struktur direktori, dan commit sekaligus dalam satu transaksi atomic tree Git v3.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = palette.textMuted
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { onNavigate(Screen.Upload) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.dark,
                        contentColor = palette.cream
                    ),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("open_uploader_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Buka Batch Uploader",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Repositories List with Gandakan Repo, Scan Ulang, Upstream Sync & Safe Deletion
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Repositori Anda (${repos.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = palette.dark,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        duplicateInitialSource = repos.firstOrNull()
                        showDuplicateDialog = true
                    },
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("dashboard_duplicate_repo_btn")
                ) {
                    Icon(Icons.Default.FileCopy, contentDescription = null, tint = palette.rose, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Gandakan Repo", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.dark, maxLines = 1, softWrap = false)
                }

                IconButton(
                    onClick = {
                        toastController.showProgress("Memindai ulang repositori...", 15)
                        appViewModel.rescanAllRepositoriesWithSummary(
                            onProgress = { s, p -> toastController.showProgress(s, p) }
                        ) { summary, err ->
                            if (err == null) {
                                toastController.showSuccess(
                                    summary?.buildToastMessage("Scan ulang semua tab selesai")
                                        ?: "Scan ulang semua tab selesai!"
                                )
                            } else {
                                toastController.showError(err)
                            }
                        }
                    },
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("dashboard_rescan_all_btn")
                ) {
                    Icon(Icons.Default.ManageSearch, contentDescription = "Scan Ulang Repo", tint = palette.rose, modifier = Modifier.size(19.dp))
                }

                RefreshIconButton(
                    isRefreshing = isLoadingRepos,
                    iconSize = 18.dp,
                    contentDescription = "Refresh Daftar Repositori",
                    onClick = { manualRefreshRepos() },
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val publicCount = remember(repos) { repos.count { !it.isPrivate } }
        val privateCount = remember(repos) { repos.count { it.isPrivate } }

        ListSearchAndFilterBar(
            searchQuery = repoSearchQuery,
            onSearchQueryChange = { repoSearchQuery = it },
            searchPlaceholder = "🔍 Cari nama atau deskripsi repositori...",
            filterOptions = listOf(
                "ALL" to "Semua (${repos.size})",
                "PUBLIC" to "Publik ($publicCount)",
                "PRIVATE" to "Privat ($privateCount)"
            ),
            selectedFilterKey = repoPrivacyFilter,
            onSelectFilterKey = { repoPrivacyFilter = it },
            searchTestTag = "dashboard_repo_search_input"
        )

        Spacer(modifier = Modifier.height(10.dp))

        val filteredRepos = remember(repos, repoSearchQuery, repoPrivacyFilter) {
            val q = repoSearchQuery.trim()
            repos.filter { repo ->
                val matchesPrivacy = when (repoPrivacyFilter) {
                    "PUBLIC" -> !repo.isPrivate
                    "PRIVATE" -> repo.isPrivate
                    else -> true
                }
                val matchesQuery = q.isEmpty() ||
                    repo.name.contains(q, ignoreCase = true) ||
                    repo.fullName.contains(q, ignoreCase = true) ||
                    (repo.description?.contains(q, ignoreCase = true) == true)
                matchesPrivacy && matchesQuery
            }
        }

        if (isLoadingRepos) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                InlineLinearProgressBar(
                    stageLabel = dashState.operationProgress.stageLabel.ifBlank { "Memuat daftar repositori GitHub..." },
                    percent = dashState.operationProgress.percent.takeIf { it > 0 } ?: 35,
                    detailText = dashState.operationProgress.detailText
                )
            }
        } else if (filteredRepos.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(tokens.cardCornerRadius),
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                color = palette.cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (repos.isEmpty()) "Belum ada repositori." else "Tidak ada repositori yang cocok.",
                        fontWeight = FontWeight.SemiBold,
                        color = palette.dark,
                        fontSize = 13.sp
                    )
                    ThinHighlightText(
                        text = if (repos.isEmpty()) "Buat atau unggah proyek pertama Anda melalui Batch Uploader." else "Ubah kata kunci pencarian atau chip filter di atas.",
                        color = palette.textMuted
                    )
                }
            }
        } else {
            filteredRepos.forEach { repo ->
                val upstreamInfo = repoUpstreams.firstOrNull { it.repoFullName.equals(repo.fullName, ignoreCase = true) }
                Surface(
                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                    color = palette.cardBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = tokens.itemSpacing)
                ) {
                    Column(modifier = Modifier.padding(tokens.cardPadding)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = palette.rose,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = repo.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = palette.dark
                                    )
                                    ThinHighlightBadge(if (repo.isPrivate) "Private" else "Public")
                                }
                                ThinHighlightText(
                                    text = repo.description ?: "Default branch: ${repo.defaultBranch}",
                                    maxLines = 1
                                )
                                if (upstreamInfo != null) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    ThinHighlightText(
                                        text = "Upstream: ${upstreamInfo.upstreamFullName}",
                                        color = palette.rose
                                    )
                                }
                            }

                            // Quick Duplicate
                            IconButton(
                                onClick = {
                                    duplicateInitialSource = repo
                                    showDuplicateDialog = true
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileCopy,
                                    contentDescription = "Gandakan ${repo.name}",
                                    tint = palette.dark,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            // Quick Upstream Sync
                            IconButton(
                                onClick = { upstreamSyncTarget = repo },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Sync,
                                    contentDescription = "Upstream Sync ${repo.name}",
                                    tint = palette.rose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Delete repo icon with confirmation dialog
                            IconButton(
                                onClick = { repoToDelete = repo },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete Repo",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        val repoHtml = GitHubLinkBuilder.repoUrl(repo.fullName, repo.htmlUrl)
                        val cloneHttps = GitHubLinkBuilder.cloneHttpsUrl(repo.fullName)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CopyAndOpenUrlButtons(
                                url = repoHtml,
                                label = "URL Repo ${repo.name}",
                                copyText = "Salin Link Repo",
                                openText = "Buka Browser",
                                copyTestTag = "dashboard_copy_repo_url_${repo.id}",
                                openTestTag = "dashboard_open_repo_url_${repo.id}"
                            )
                            OutlinedButton(
                                onClick = { copyUrlToClipboard(context, "URL Clone HTTPS", cloneHttps, toastController) },
                                shape = RoundedCornerShape(tokens.smallCornerRadius),
                                border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(30.dp)
                                    .testTag("dashboard_copy_clone_url_${repo.id}")
                            ) {
                                Icon(Icons.Default.Terminal, contentDescription = null, tint = palette.dark, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Salin Clone .git", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Attribution Footer
        AttributionFooter()
    }

    // Modal: Safe Delete Repo Confirm Dialog (Requires typing repo name)
    if (repoToDelete != null) {
        val target = repoToDelete!!
        DeleteRepoConfirmDialog(
            repoName = target.name,
            onConfirmDelete = {
                val owner = target.fullName.substringBefore('/')
                coroutineScope.launch {
                    toastController.showProgress("Menghapus repositori ${target.name}...", 40)
                    repository.deleteRepository(owner, target.name).fold(
                        onSuccess = {
                            toastController.showProgress("Menyegarkan daftar repositori...", 85)
                            appViewModel.rescanAllRepositories()
                            toastController.showSuccess("Repositori ${target.name} berhasil dihapus!")
                        },
                        onFailure = { err ->
                            toastController.showError("Gagal menghapus repositori: ${err.localizedMessage}")
                        }
                    )
                }
            },
            onDismiss = { repoToDelete = null }
        )
    }

    // Modal: Gandakan Repo Otomatis
    if (showDuplicateDialog) {
        DuplicateRepoDialog(
            appViewModel = appViewModel,
            ownRepos = repos,
            initialSourceRepo = duplicateInitialSource,
            ownerLogin = currentUser?.login ?: "user",
            onDismiss = { showDuplicateDialog = false },
            onDuplicated = { created ->
                showDuplicateDialog = false
                toastController.showSuccess("Repo ${created.fullName} berhasil digandakan!")
                appViewModel.rescanAllRepositories()
            }
        )
    }

    // Modal: Upstream Sync
    if (upstreamSyncTarget != null) {
        val target = upstreamSyncTarget!!
        val saved = repoUpstreams.firstOrNull { it.repoFullName.equals(target.fullName, ignoreCase = true) }
        UpstreamSyncDialog(
            appViewModel = appViewModel,
            targetRepo = target,
            savedUpstream = saved,
            onDismiss = { upstreamSyncTarget = null },
            onSynced = { msg ->
                upstreamSyncTarget = null
                toastController.showSuccess(msg)
                appViewModel.rescanAllRepositories()
            }
        )
    }
}

@Composable
private fun MetricCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    palette: KruzenPalette = LocalKruzenPalette.current
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
        color = palette.cardBg,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.rose,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                fontSize = 10.sp,
                color = palette.textMuted
            )
            Text(
                text = value,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = palette.dark,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            ThinHighlightText(
                text = sub,
                fontSize = 10.sp
            )
        }
    }
}
