package com.example.xiyu.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.xiyu.data.model.*
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.navigation.Screen
import com.example.xiyu.ui.theme.*
import com.example.xiyu.util.PublicDownloadsHelper
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowReleaseScreen(
    appViewModel: AppStateViewModel,
    currentUser: UserProfile?,
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val toastController = LocalToastController.current
    val repository = appViewModel.repository

    val state by appViewModel.workflowsState.collectAsState()
    val downloads by appViewModel.downloads.collectAsState()
    val isRefreshingRepos by appViewModel.isRefreshingRepos.collectAsState()

    val repos = state.repos
    val selectedRepo = state.selectedRepo
    val selectedTab = state.selectedTab
    val releases = state.releases
    val workflowRuns = state.workflowRuns
    val branches = state.branches
    val secrets = state.secrets
    val isLoading = state.isLoading

    // Hoisted Search & Filter states (preserved during single-scroll LazyColumn scrolling)
    var releaseSearch by remember { mutableStateOf("") }
    var releaseFilter by remember { mutableStateOf("ALL") }

    var selectedWorkflowName by remember { mutableStateOf("ALL") }
    var actionSearch by remember { mutableStateOf("") }
    var actionStatusFilter by remember { mutableStateOf("ALL") }

    var branchSearch by remember { mutableStateOf("") }
    var branchFilter by remember { mutableStateOf("ALL") }

    var secretSearch by remember { mutableStateOf("") }
    var isScanningRepos by remember { mutableStateOf(false) }

    // Modals
    var showCreateReleaseDialog by remember { mutableStateOf(false) }
    var showCreateBranchDialog by remember { mutableStateOf(false) }
    var createBranchInitialSource by remember { mutableStateOf<String?>(null) }
    var branchToDelete by remember { mutableStateOf<String?>(null) }
    var selectedRunForDetail by remember { mutableStateOf<WorkflowRun?>(null) }

    // Secrets Modals
    var showUpsertSecretDialog by remember { mutableStateOf(false) }
    var editingSecretName by remember { mutableStateOf<String?>(null) }
    var secretToDelete by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        appViewModel.ensureWorkflowsInitialized()
    }

    val filteredReleases = remember(releases, releaseSearch, releaseFilter) {
        val q = releaseSearch.trim()
        releases.filter { rel ->
            val matchesFilter = when (releaseFilter) {
                "STABLE" -> !rel.prerelease
                "PRE" -> rel.prerelease
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                rel.tagName.contains(q, ignoreCase = true) ||
                (rel.name?.contains(q, ignoreCase = true) == true) ||
                (rel.body?.contains(q, ignoreCase = true) == true)
            matchesFilter && matchesQuery
        }
    }

    val workflowNames = remember(workflowRuns) {
        listOf("ALL") + workflowRuns.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.distinct().sorted()
    }

    val filteredRuns = remember(workflowRuns, selectedWorkflowName, actionSearch, actionStatusFilter) {
        val q = actionSearch.trim()
        workflowRuns.filter { run ->
            val matchesWorkflow = selectedWorkflowName == "ALL" || run.name == selectedWorkflowName
            val isSuccess = run.conclusion == "success"
            val isFailure = run.conclusion == "failure"
            val isActive = run.status == "queued" || run.status == "in_progress"
            val matchesStatus = when (actionStatusFilter) {
                "SUCCESS" -> isSuccess
                "FAILURE" -> isFailure
                "ACTIVE" -> isActive
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                (run.name?.contains(q, ignoreCase = true) == true) ||
                (run.headBranch?.contains(q, ignoreCase = true) == true) ||
                run.id.toString().contains(q)
            matchesWorkflow && matchesStatus && matchesQuery
        }
    }

    val defaultBranch = selectedRepo?.defaultBranch ?: "main"
    val filteredBranches = remember(branches, branchSearch, branchFilter, defaultBranch, state.selectedBranch) {
        val q = branchSearch.trim()
        branches.filter { b ->
            val matchesFilter = when (branchFilter) {
                "DEFAULT" -> b.name == defaultBranch
                "ACTIVE" -> b.name == state.selectedBranch
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                b.name.contains(q, ignoreCase = true) ||
                b.commit.sha.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val filteredSecrets = remember(secrets, secretSearch) {
        val q = secretSearch.trim()
        if (q.isEmpty()) secrets
        else secrets.filter { it.name.contains(q, ignoreCase = true) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (tokens.isGlass) Color.Transparent else palette.cream,
        floatingActionButton = {
            if (selectedRepo != null) {
                when (selectedTab) {
                    0 -> {
                        ExtendedFloatingActionButton(
                            onClick = { showCreateReleaseDialog = true },
                            icon = { Icon(Icons.Default.Sell, contentDescription = null) },
                            text = { Text("New Release", maxLines = 1, softWrap = false) },
                            containerColor = palette.dark,
                            contentColor = palette.cream,
                            modifier = Modifier.testTag("fab_create_release")
                        )
                    }
                    2 -> {
                        ExtendedFloatingActionButton(
                            onClick = {
                                createBranchInitialSource = state.selectedBranch
                                showCreateBranchDialog = true
                            },
                            icon = { Icon(Icons.Default.AltRoute, contentDescription = null) },
                            text = { Text("New Branch", maxLines = 1, softWrap = false) },
                            containerColor = palette.dark,
                            contentColor = palette.cream,
                            modifier = Modifier.testTag("fab_create_branch")
                        )
                    }
                    3 -> {
                        ExtendedFloatingActionButton(
                            onClick = {
                                editingSecretName = null
                                showUpsertSecretDialog = true
                            },
                            icon = { Icon(Icons.Default.VpnKey, contentDescription = null) },
                            text = { Text("New Secret", maxLines = 1, softWrap = false) },
                            containerColor = palette.dark,
                            contentColor = palette.cream,
                            modifier = Modifier.testTag("fab_create_secret")
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("workflows_main_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 150.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.itemSpacing)
        ) {
            if (state.operationProgress.isActive) {
                item(key = "workflows_operation_progress") {
                    OperationProgressCard(
                        progress = state.operationProgress,
                        testTagName = "workflows_operation_progress_card"
                    )
                }
            }
            // Header with Scan Ulang Repo & Refresh
            item(key = "workflows_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Workflows & Releases",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.dark
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ThinHighlightText("CI/CD, Release APK, Branch & Actions Secrets")
                            if (state.isAutoPolling) {
                                ThinHighlightBadge("Polling 5s", badgeColor = Color(0xFFF59E0B))
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                isScanningRepos = true
                                toastController.showProgress("Memindai ulang repositori...", 15)
                                appViewModel.rescanAllRepositoriesWithSummary(
                                    onProgress = { s, p -> toastController.showProgress(s, p) }
                                ) { summary, err ->
                                    isScanningRepos = false
                                    if (err == null) {
                                        appViewModel.refreshActiveWorkflowTab()
                                        toastController.showSuccess(
                                            summary?.buildToastMessage("Daftar repositori berhasil dipindai ulang")
                                                ?: "Daftar repositori berhasil dipindai ulang!"
                                        )
                                    } else {
                                        toastController.showError(err)
                                    }
                                }
                            },
                            enabled = !isScanningRepos && !isRefreshingRepos,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("workflows_rescan_repos_btn")
                        ) {
                            Icon(
                                imageVector = if (isScanningRepos || isRefreshingRepos) Icons.Default.HourglassBottom else Icons.Default.Sync,
                                contentDescription = "Scan Ulang Repo",
                                tint = palette.rose
                            )
                        }

                        RefreshIconButton(
                            isRefreshing = isLoading,
                            contentDescription = "Refresh Tab Aktif",
                            onClick = {
                                appViewModel.refreshActiveWorkflowTab(
                                    onError = { toastController.showError(it) },
                                    onSuccess = { toastController.showSuccess("Data diperbarui") }
                                )
                            },
                            modifier = Modifier.testTag("refresh_workflows_btn")
                        )
                    }
                }
            }

            // Searchable Repo Selector
            item(key = "workflows_repo_selector") {
                SearchableDropdownField(
                    title = "Pilih Repositori Workflows & Releases",
                    items = repos,
                    selectedItem = selectedRepo,
                    selectedDisplayText = selectedRepo?.fullName ?: "Pilih Repositori...",
                    itemLabel = { it.fullName },
                    itemSubtitle = { it.description ?: "Default branch: ${it.defaultBranch}" },
                    itemBadge = { if (it.isPrivate) "Private" else "Public" },
                    leadingIcon = Icons.Default.Folder,
                    searchPlaceholder = "🔍 Cari repositori...",
                    onSelect = { repo ->
                        appViewModel.selectWorkflowRepo(repo)
                    },
                    onRefresh = {
                        appViewModel.rescanAllRepositoriesWithSummary { summary, err ->
                            if (err == null) {
                                appViewModel.refreshActiveWorkflowTab()
                                toastController.showSuccess(
                                    summary?.buildToastMessage("Daftar repositori diperbarui")
                                        ?: "Daftar repositori diperbarui"
                                )
                            } else {
                                toastController.showError(err)
                            }
                        }
                    },
                    isRefreshing = isRefreshingRepos || isScanningRepos,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "workflows_repo_searchable_dropdown"
                )
            }

            // Sub-Tabs: Releases / Actions / Branches / Secrets
            item(key = "workflows_tabs") {
                TabRow(
                    selectedTabIndex = selectedTab.coerceIn(0, 3),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { appViewModel.selectWorkflowTab(0) },
                        text = { Text("Releases", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        icon = { Icon(Icons.Default.Sell, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("workflow_tab_releases")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { appViewModel.selectWorkflowTab(1) },
                        text = { Text("Actions", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        icon = { Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("workflow_tab_actions")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { appViewModel.selectWorkflowTab(2) },
                        text = { Text("Branches", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        icon = { Icon(Icons.Default.AltRoute, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("workflow_tab_branches")
                    )
                    Tab(
                        selected = selectedTab == 3,
                        onClick = { appViewModel.selectWorkflowTab(3) },
                        text = { Text("Secrets", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        icon = { Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("workflow_tab_secrets")
                    )
                }
            }

            // Sub-tab Dedicated Manual Refresh Strip
            item(key = "workflows_section_strip") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val sectionLabel = when (selectedTab) {
                        0 -> "Daftar Releases (${releases.size})"
                        1 -> "Riwayat Actions CI/CD (${workflowRuns.size})"
                        2 -> "Daftar Branch (${branches.size})"
                        else -> "Actions Secrets (${secrets.size})"
                    }
                    ThinHighlightText(sectionLabel)
                    RefreshIconButton(
                        isRefreshing = isLoading,
                        iconSize = 16.dp,
                        contentDescription = "Muat Ulang Bagian Ini",
                        onClick = {
                            appViewModel.refreshActiveWorkflowTab(
                                onError = { toastController.showError(it) },
                                onSuccess = { toastController.showSuccess("$sectionLabel diperbarui") }
                            )
                        },
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            // Shortcut Banner to full CI/CD Monitor when on Actions tab
            if (selectedTab == 1) {
                item(key = "shortcut_cicd_banner") {
                    Surface(
                        onClick = { onNavigate(Screen.CiCdMonitor) },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.palePink.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, palette.rose.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shortcut_open_cicd_monitor")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.MonitorHeart, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text("Buka CI/CD Monitor Lengkap", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                                    ThinHighlightText("Job/Step detail, error highlight Gradle, ekstrak APK otomatis & Generator YML")
                                }
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.dark)
                        }
                    }
                }
            }

            val isActiveTabEmptyAndLoading = isLoading && when (selectedTab) {
                0 -> releases.isEmpty()
                1 -> workflowRuns.isEmpty()
                2 -> branches.isEmpty()
                3 -> secrets.isEmpty()
                else -> false
            }

            if (isActiveTabEmptyAndLoading) {
                item(key = "workflows_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        InlineLinearProgressBar(
                            stageLabel = state.operationProgress.stageLabel.ifBlank { "Memuat data workflow..." },
                            percent = state.operationProgress.percent.takeIf { it > 0 } ?: 35,
                            detailText = state.operationProgress.detailText
                        )
                    }
                }
            } else {
                when (selectedTab) {
                    0 -> releasesListItems(
                        repoFullName = selectedRepo?.fullName ?: "",
                        releases = releases,
                        filteredReleases = filteredReleases,
                        releaseSearch = releaseSearch,
                        onReleaseSearchChange = { releaseSearch = it },
                        releaseFilter = releaseFilter,
                        onReleaseFilterChange = { releaseFilter = it },
                        palette = palette,
                        tokens = tokens
                    )
                    1 -> actionsListItems(
                        repoFullName = selectedRepo?.fullName ?: "",
                        runs = workflowRuns,
                        filteredRuns = filteredRuns,
                        workflowNames = workflowNames,
                        selectedWorkflowName = selectedWorkflowName,
                        onSelectedWorkflowNameChange = { selectedWorkflowName = it },
                        actionSearch = actionSearch,
                        onActionSearchChange = { actionSearch = it },
                        actionStatusFilter = actionStatusFilter,
                        onActionStatusFilterChange = { actionStatusFilter = it },
                        palette = palette,
                        tokens = tokens,
                        onOpenDetail = { selectedRunForDetail = it },
                        onRerun = { runId ->
                            coroutineScope.launch {
                                toastController.showProgress("Memicu re-run workflow #$runId...", 35)
                                selectedRepo?.let { r ->
                                    val owner = r.fullName.substringBefore('/')
                                    repository.rerunWorkflow(owner, r.name, runId).fold(
                                        onSuccess = {
                                            toastController.showProgress("Menyegarkan riwayat workflow...", 85)
                                            appViewModel.refreshActiveWorkflowTab()
                                            toastController.showSuccess("Workflow re-run berhasil dipicu!")
                                        },
                                        onFailure = { err ->
                                            toastController.showError("Gagal re-run: ${err.localizedMessage}")
                                        }
                                    )
                                }
                            }
                        }
                    )
                    2 -> branchesListItems(
                        repoFullName = selectedRepo?.fullName ?: "",
                        branches = branches,
                        filteredBranches = filteredBranches,
                        defaultBranch = defaultBranch,
                        activeBranch = state.selectedBranch,
                        branchSearch = branchSearch,
                        onBranchSearchChange = { branchSearch = it },
                        branchFilter = branchFilter,
                        onBranchFilterChange = { branchFilter = it },
                        palette = palette,
                        tokens = tokens,
                        onSelectActive = { branchName ->
                            appViewModel.syncWorkflowBranchSelection(branchName)
                            toastController.showSuccess("Active branch: $branchName (tersinkron ke Files)")
                        },
                        onSetDefault = { branchName ->
                            toastController.showProgress("Mengatur $branchName sebagai default...", 35)
                            appViewModel.setWorkflowDefaultBranch(
                                branchName = branchName,
                                onError = { toastController.showError(it) },
                                onSuccess = { toastController.showSuccess("$branchName sekarang menjadi Default Branch!") }
                            )
                        },
                        onCreateFromBranch = { branchName ->
                            createBranchInitialSource = branchName
                            showCreateBranchDialog = true
                        },
                        onRequestDelete = { branchName ->
                            branchToDelete = branchName
                        }
                    )
                    3 -> secretsListItems(
                        secrets = secrets,
                        filteredSecrets = filteredSecrets,
                        secretSearch = secretSearch,
                        onSecretSearchChange = { secretSearch = it },
                        palette = palette,
                        tokens = tokens,
                        onCreateNew = {
                            editingSecretName = null
                            showUpsertSecretDialog = true
                        },
                        onEditSecret = { secretName ->
                            editingSecretName = secretName
                            showUpsertSecretDialog = true
                        },
                        onDeleteSecret = { secretName ->
                            secretToDelete = secretName
                        }
                    )
                }
            }

            item(key = "workflows_footer") {
                Spacer(modifier = Modifier.height(6.dp))
                AttributionFooter()
            }
        }
    }

    // Modal: Run Detail (Logs + Artifacts Download to Internal Storage)
    if (selectedRunForDetail != null && selectedRepo != null) {
        val targetRun = selectedRunForDetail!!
        val repoOwner = selectedRepo.fullName.substringBefore('/')
        val repoName = selectedRepo.name

        WorkflowRunDetailDialog(
            appViewModel = appViewModel,
            owner = repoOwner,
            repoName = repoName,
            run = targetRun,
            onDismiss = { selectedRunForDetail = null },
            onOpenDownloadsTab = {
                selectedRunForDetail = null
                onNavigate(Screen.Downloads)
            }
        )
    }

    // Modal: Upsert Actions Secret (Encrypted locally via Libsodium SealedBox X25519 + XSalsa20-Poly1305)
    if (showUpsertSecretDialog && selectedRepo != null) {
        UpsertSecretDialog(
            repoFullName = selectedRepo.fullName,
            existingSecretName = editingSecretName,
            onDismiss = { showUpsertSecretDialog = false },
            onSave = { cleanName, rawValue, onDone ->
                appViewModel.upsertWorkflowSecret(
                    secretName = cleanName,
                    secretValue = rawValue,
                    onError = { err ->
                        onDone(false)
                        toastController.showError(err)
                    },
                    onSuccess = {
                        onDone(true)
                        showUpsertSecretDialog = false
                        toastController.showSuccess("Secret $cleanName berhasil dienkripsi & disimpan!")
                    }
                )
            }
        )
    }

    // Modal: Confirm Delete Secret
    if (secretToDelete != null && selectedRepo != null) {
        val targetSecret = secretToDelete!!
        UniversalConfirmDialog(
            title = "Hapus Actions Secret?",
            message = "Secret \"$targetSecret\" pada ${selectedRepo.fullName} akan dihapus permanen. Workflow CI/CD yang bergantung pada secret ini tidak akan bisa membacanya lagi.",
            confirmText = "Hapus Secret",
            isDestructive = true,
            onConfirm = {
                toastController.showProgress("Menghapus secret $targetSecret...", 40)
                appViewModel.deleteWorkflowSecret(
                    secretName = targetSecret,
                    onError = { toastController.showError(it) },
                    onSuccess = { toastController.showSuccess("Secret $targetSecret dihapus!") }
                )
            },
            onDismiss = { secretToDelete = null }
        )
    }

    // Modal: Create Release with Binary Asset Attachments (Device SAF or Internal Downloads)
    if (showCreateReleaseDialog && selectedRepo != null) {
        var tagName by remember { mutableStateOf("v1.0.0") }
        var releaseTitle by remember { mutableStateOf("") }
        var releaseBody by remember { mutableStateOf("") }
        var isPrerelease by remember { mutableStateOf(false) }
        val attachments = remember { mutableStateListOf<ReleaseAssetAttachment>() }
        var showInternalPicker by remember { mutableStateOf(false) }
        var isPublishing by remember { mutableStateOf(false) }
        var publishStage by remember { mutableStateOf("") }
        var publishPercent by remember { mutableIntStateOf(0) }

        val deviceAssetLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments()
        ) { uris: List<Uri> ->
            uris.forEach { uri ->
                var name = uri.lastPathSegment?.substringAfterLast('/') ?: "asset.bin"
                var size = 0L
                try {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                        }
                    }
                } catch (_: Exception) {}
                if (attachments.none { it.displayName == name && it.contentUriString == uri.toString() }) {
                    attachments.add(
                        ReleaseAssetAttachment(
                            displayName = name,
                            contentUriString = uri.toString(),
                            sizeBytes = size
                        )
                    )
                }
            }
        }

        AlertDialog(
            onDismissRequest = { if (!isPublishing) showCreateReleaseDialog = false },
            title = { Text("Buat GitHub Release Baru") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = tagName,
                        onValueChange = { tagName = it },
                        label = { Text("Tag Name (e.g., v2.0.0)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = releaseTitle,
                        onValueChange = { releaseTitle = it },
                        label = { Text("Judul Release") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = releaseBody,
                        onValueChange = { releaseBody = it },
                        label = { Text("Deskripsi / Changelog Release") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(90.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isPrerelease, onCheckedChange = { isPrerelease = it })
                        Text("Tandai sebagai Pre-release (Beta / RC)", fontSize = 12.sp)
                    }

                    HorizontalDivider(color = palette.border)
                    Text("Lampiran Asset Release (${attachments.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { deviceAssetLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AttachFile, null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Dari Perangkat", fontSize = 10.sp)
                        }
                        OutlinedButton(
                            onClick = { showInternalPicker = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Dari Downloads (${downloads.size})", fontSize = 10.sp)
                        }
                    }

                    attachments.forEachIndexed { idx, att ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.palePink.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${att.displayName} (${ZipExtractor.formatSize(att.sizeBytes)})",
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                IconButton(
                                    onClick = { attachments.removeAt(idx) },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Hapus Lampiran", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    ThinHighlightText("Asset APK/ZIP akan diunggah langsung ke upload_url Release GitHub.")

                    if (isPublishing) {
                        InlineLinearProgressBar(
                            stageLabel = publishStage.ifBlank { "Mempublikasikan release $tagName..." },
                            percent = publishPercent
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isPublishing = true
                        publishStage = "Mempublikasikan release $tagName..."
                        publishPercent = 8
                        val owner = selectedRepo.fullName.substringBefore('/')
                        coroutineScope.launch {
                            toastController.showProgress("Mempublikasikan release $tagName...", 8)
                            repository.createReleaseWithAssets(
                                owner = owner,
                                repo = selectedRepo.name,
                                tagName = tagName.trim(),
                                name = releaseTitle.trim().ifEmpty { tagName.trim() },
                                body = releaseBody.trim(),
                                prerelease = isPrerelease,
                                assets = attachments.toList(),
                                onProgress = { msg -> publishStage = msg },
                                onProgressPercent = { msg, pct ->
                                    coroutineScope.launch {
                                        publishStage = msg
                                        publishPercent = pct
                                        toastController.showProgress(msg, pct)
                                    }
                                }
                            ).fold(
                                onSuccess = {
                                    isPublishing = false
                                    showCreateReleaseDialog = false
                                    toastController.showSuccess("Release $tagName & ${attachments.size} asset berhasil dibuat!")
                                    appViewModel.refreshActiveWorkflowTab()
                                },
                                onFailure = { err ->
                                    isPublishing = false
                                    toastController.showError("Gagal membuat release: ${err.localizedMessage}")
                                }
                            )
                        }
                    },
                    enabled = !isPublishing && tagName.isNotBlank()
                ) {
                    Text(if (isPublishing) "Publikasi ($publishPercent%)" else "Publikasikan")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { if (!isPublishing) showCreateReleaseDialog = false }, enabled = !isPublishing) {
                    Text("Batal")
                }
            }
        )

        // Nested Picker: Choose asset from Internal App Downloads
        if (showInternalPicker) {
            AlertDialog(
                onDismissRequest = { showInternalPicker = false },
                title = { Text("Pilih dari Unduhan Aplikasi", fontSize = 16.sp) },
                text = {
                    if (downloads.isEmpty()) {
                        ThinHighlightText("Belum ada berkas APK/ZIP tersimpan di tab Downloads.")
                    } else {
                        Column(
                            modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            downloads.forEach { dl ->
                                Surface(
                                    onClick = {
                                        if (attachments.none { it.localFilePath == dl.localPath }) {
                                            attachments.add(
                                                ReleaseAssetAttachment(
                                                    displayName = dl.fileName,
                                                    localFilePath = dl.localPath,
                                                    sizeBytes = dl.sizeBytes
                                                )
                                            )
                                        }
                                        showInternalPicker = false
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = palette.cream,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.InsertDriveFile, null, tint = palette.rose, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(dl.fileName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                            ThinHighlightText("${dl.repoFullName} · ${ZipExtractor.formatSize(dl.sizeBytes)}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showInternalPicker = false }) { Text("Tutup") }
                }
            )
        }
    }

    // Modal: Create Branch (Real Git Refs API)
    if (showCreateBranchDialog && selectedRepo != null) {
        var newBranchName by remember { mutableStateOf("") }
        var sourceBranch by remember(branches, selectedRepo, createBranchInitialSource) {
            val preferred = createBranchInitialSource ?: selectedRepo.defaultBranch
            mutableStateOf(
                branches.firstOrNull { it.name == preferred }
                    ?: branches.firstOrNull { it.name == selectedRepo.defaultBranch }
                    ?: branches.firstOrNull()
            )
        }

        AlertDialog(
            onDismissRequest = { showCreateBranchDialog = false },
            title = { Text("Buat Cabang Branch Baru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newBranchName,
                        onValueChange = { newBranchName = it },
                        label = { Text("Nama Branch Baru (e.g., feature-auth)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (branches.isNotEmpty()) {
                        SearchableDropdownField(
                            title = "Pilih Source Branch",
                            items = branches,
                            selectedItem = sourceBranch,
                            selectedDisplayText = "Dari branch: ${sourceBranch?.name ?: selectedRepo.defaultBranch}",
                            itemLabel = { it.name },
                            itemSubtitle = { "SHA: ${it.commit.sha.take(7)}" },
                            itemBadge = { if (it.name == selectedRepo.defaultBranch) "default" else null },
                            leadingIcon = Icons.Default.AltRoute,
                            searchPlaceholder = "🔍 Cari branch sumber...",
                            onSelect = { b -> sourceBranch = b },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ThinHighlightText("Branch akan dibuat via GitHub POST /git/refs dari commit SHA terpilih.")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val bName = newBranchName.trim().replace("\\s+".toRegex(), "-")
                        val sha = sourceBranch?.commit?.sha ?: "HEAD"
                        val owner = selectedRepo.fullName.substringBefore('/')
                        showCreateBranchDialog = false
                        coroutineScope.launch {
                            toastController.showProgress("Membuat branch $bName...", 35)
                            repository.createBranch(owner, selectedRepo.name, bName, sha).fold(
                                onSuccess = {
                                    toastController.showProgress("Branch dibuat! Menyegarkan daftar...", 85)
                                    appViewModel.refreshActiveWorkflowTab()
                                    toastController.showSuccess("Branch $bName berhasil dibuat di GitHub!")
                                },
                                onFailure = { err ->
                                    toastController.showError("Gagal membuat branch: ${err.localizedMessage}")
                                }
                            )
                        }
                    },
                    enabled = newBranchName.isNotBlank()
                ) {
                    Text("Buat Branch")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateBranchDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }

    // Modal: Confirm Delete Non-Default Branch
    if (branchToDelete != null && selectedRepo != null) {
        val targetBranch = branchToDelete!!
        UniversalConfirmDialog(
            title = "Hapus Branch GitHub?",
            message = "Cabang \"$targetBranch\" pada ${selectedRepo.fullName} akan dihapus permanen via DELETE /git/refs/heads/$targetBranch.",
            confirmText = "Hapus Branch",
            isDestructive = true,
            onConfirm = {
                toastController.showProgress("Menghapus branch $targetBranch...", 40)
                appViewModel.deleteWorkflowBranch(
                    branchName = targetBranch,
                    onError = { toastController.showError(it) },
                    onSuccess = { toastController.showSuccess("Branch $targetBranch berhasil dihapus!") }
                )
            },
            onDismiss = { branchToDelete = null }
        )
    }
}

@Composable
private fun UpsertSecretDialog(
    repoFullName: String,
    existingSecretName: String?,
    onDismiss: () -> Unit,
    onSave: (cleanName: String, rawValue: String, onDone: (Boolean) -> Unit) -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val toastController = LocalToastController.current
    val scope = rememberCoroutineScope()

    val isEditing = !existingSecretName.isNullOrBlank()
    var secretName by remember(existingSecretName) { mutableStateOf(existingSecretName ?: "") }
    var secretValue by remember { mutableStateOf("") }
    var showSecretValue by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val base64FileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("Gagal membaca file")
                        if (bytes.size > 48 * 1024) {
                            throw IllegalStateException("Ukuran file melebihi batas 48 KB secret GitHub Actions")
                        }
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                }
                res.fold(
                    onSuccess = { b64 ->
                        secretValue = b64
                        toastController.showSuccess("File dikonversi ke Base64 (${b64.length} karakter)")
                    },
                    onFailure = { err ->
                        toastController.showError(err.localizedMessage ?: "Gagal membaca file")
                    }
                )
            }
        }
    }

    val cleanSecretName = secretName.trim().uppercase().replace(Regex("[^A-Z0-9_]"), "_")

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = {
            Text(
                text = if (isEditing) "Perbarui Secret: $existingSecretName" else "Tambah Actions Secret Baru",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = palette.dark
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.palePink.copy(alpha = 0.55f),
                    border = BorderStroke(0.5.dp, palette.rose.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = palette.rose, modifier = Modifier.size(16.dp))
                        ThinHighlightText(
                            text = "Enkripsi lokal aktif: nilai secret akan disegel dengan X25519 + XSalsa20-Poly1305 (Libsodium SealedBox) sebelum dikirim ke $repoFullName.",
                            color = palette.dark
                        )
                    }
                }

                OutlinedTextField(
                    value = secretName,
                    onValueChange = { if (!isEditing) secretName = it },
                    enabled = !isEditing && !isSaving,
                    label = { Text("Nama Secret (e.g., KEYSTORE_BASE64)") },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("secret_name_input")
                )

                if (!isEditing && secretName.isNotBlank() && cleanSecretName != secretName.trim()) {
                    ThinHighlightText("Akan disimpan sebagai: $cleanSecretName", color = palette.rose)
                }

                OutlinedTextField(
                    value = secretValue,
                    onValueChange = { secretValue = it },
                    enabled = !isSaving,
                    label = { Text(if (isEditing) "Nilai Secret Baru" else "Nilai Secret") },
                    placeholder = { Text("Tempel token, password, atau Base64 keystore...") },
                    visualTransformation = if (showSecretValue) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showSecretValue = !showSecretValue }) {
                            Icon(
                                imageVector = if (showSecretValue) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showSecretValue) "Sembunyikan Nilai" else "Tampilkan Nilai"
                            )
                        }
                    },
                    maxLines = 5,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("secret_value_input")
                )

                OutlinedButton(
                    onClick = { base64FileLauncher.launch(arrayOf("*/*")) },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Muat File -> Base64 (maks 48 KB)", fontSize = 11.sp)
                }

                if (isSaving) {
                    InlineLinearProgressBar(
                        stageLabel = "Mengenkripsi SealedBox & menyimpan secret...",
                        percent = 65
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = if (isEditing) existingSecretName!! else cleanSecretName
                    isSaving = true
                    onSave(finalName, secretValue) {
                        isSaving = false
                    }
                },
                enabled = !isSaving && cleanSecretName.isNotBlank() && secretValue.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                modifier = Modifier.testTag("save_secret_confirm_btn")
            ) {
                Text(if (isSaving) "Menyimpan (65%)..." else "Enkripsi & Simpan")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = { if (!isSaving) onDismiss() }, enabled = !isSaving) {
                Text("Batal")
            }
        },
        shape = RoundedCornerShape(20.dp),
        containerColor = palette.cardBg
    )
}

@Composable
private fun WorkflowRunDetailDialog(
    appViewModel: AppStateViewModel,
    owner: String,
    repoName: String,
    run: WorkflowRun,
    onDismiss: () -> Unit,
    onOpenDownloadsTab: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toastController = LocalToastController.current
    val repository = appViewModel.repository

    var logsText by remember { mutableStateOf("") }
    var isLoadingLogs by remember { mutableStateOf(true) }
    var logLoadPercent by remember { mutableIntStateOf(15) }
    var artifacts by remember { mutableStateOf<List<WorkflowArtifact>>(emptyList()) }
    var logSearch by remember { mutableStateOf("") }
    var downloadingArtifactId by remember { mutableStateOf<Long?>(null) }
    var extractingArtifactId by remember { mutableStateOf<Long?>(null) }
    var artifactProgress by remember { mutableStateOf(OperationProgressState()) }

    LaunchedEffect(run.id) {
        isLoadingLogs = true
        logLoadPercent = 20
        repository.getWorkflowLogs(owner, repoName, run.id).fold(
            onSuccess = { logsText = it },
            onFailure = { logsText = "Gagal mengambil log build: ${it.localizedMessage}" }
        )
        logLoadPercent = 70
        repository.getWorkflowArtifacts(owner, repoName, run.id).onSuccess {
            artifacts = it
        }
        logLoadPercent = 100
        isLoadingLogs = false
    }

    val filteredLogText = remember(logsText, logSearch) {
        if (logSearch.isBlank()) logsText
        else logsText.lines().filter { it.contains(logSearch, ignoreCase = true) }.joinToString("\n")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .testTag("workflow_run_detail_dialog"),
            shape = RoundedCornerShape(tokens.cardCornerRadius + 4.dp),
            color = palette.cream,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(run.name ?: "Workflow Run #${run.id}", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = palette.dark)
                        ThinHighlightText("Branch: ${run.headBranch ?: "main"} · Status: ${run.status} (${run.conclusion ?: "running"})", color = palette.textMuted)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup", tint = palette.dark)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Dual-Mode Artifacts section (Unzip & Raw ZIP)
                if (artifacts.isNotEmpty()) {
                    Text("Artifak Build (${artifacts.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.dark)
                    Spacer(modifier = Modifier.height(4.dp))
                    OperationProgressCard(
                        progress = artifactProgress,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    artifacts.forEach { art ->
                        val anyBusy = downloadingArtifactId != null || extractingArtifactId != null
                        Surface(
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            color = palette.cardBg,
                            border = BorderStroke(0.5.dp, palette.border),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.FolderZip, null, tint = palette.rose, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(art.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                                        ThinHighlightText("${ZipExtractor.formatSize(art.sizeInBytes)} · ${if (art.expired) "Kadaluarsa" else "Tersedia"}", color = palette.textMuted)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            extractingArtifactId = art.id
                                            artifactProgress = OperationProgressState(true, "Mengunduh ${art.name}...", 4)
                                            toastController.showProgress("Mengunduh ${art.name}...", 4)
                                            scope.launch {
                                                repository.downloadAndExtractArtifactToCache(
                                                    owner = owner,
                                                    repo = repoName,
                                                    artifact = art,
                                                    onProgress = { s, p, d ->
                                                        val mapped = (p * 0.85).toInt().coerceIn(4, 85)
                                                        scope.launch {
                                                            artifactProgress = OperationProgressState(true, s, mapped, d)
                                                            toastController.showProgress(s, mapped, d)
                                                        }
                                                    }
                                                ).fold(
                                                    onSuccess = { files ->
                                                        var pubCount = 0
                                                        withContext(Dispatchers.IO) {
                                                            val totalFiles = files.size.coerceAtLeast(1)
                                                            files.forEachIndexed { idx, ef ->
                                                                val pct = ProgressMath.fractionPercent(idx + 1, totalFiles, 86, 99)
                                                                scope.launch {
                                                                    artifactProgress = OperationProgressState(true, "Menyimpan ${ef.name}...", pct, ef.relativePath)
                                                                    toastController.showProgress("Menyimpan ${ef.name}...", pct, ef.relativePath)
                                                                }
                                                                val f = File(ef.localCachePath)
                                                                if (f.exists()) {
                                                                    repository.saveFileBytesToInternalDownloads(
                                                                        repoFullName = "$owner/$repoName",
                                                                        fileName = ef.name,
                                                                        bytes = f.readBytes(),
                                                                        sourceRunId = run.id
                                                                    )
                                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                                        if (PublicDownloadsHelper.saveFileToPublicDownloads(context, f, ef.name).isSuccess) {
                                                                            pubCount++
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        extractingArtifactId = null
                                                        artifactProgress = OperationProgressState()
                                                        val msg = if (pubCount > 0) {
                                                            "${art.name} diekstrak (${files.size} berkas) ke Download/ HP & Downloads!"
                                                        } else {
                                                            "${art.name} diekstrak (${files.size} berkas) ke Downloads!"
                                                        }
                                                        toastController.showSuccess(msg)
                                                        onOpenDownloadsTab()
                                                    },
                                                    onFailure = { err ->
                                                        extractingArtifactId = null
                                                        artifactProgress = OperationProgressState()
                                                        toastController.showError("Gagal ekstrak artifak: ${err.localizedMessage}")
                                                    }
                                                )
                                            }
                                        },
                                        enabled = !art.expired && !anyBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        if (extractingArtifactId == art.id) {
                                            Text("Ekstrak ${artifactProgress.percent}%", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        } else {
                                            Text("Unduh & Ekstrak (Unzip)", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            downloadingArtifactId = art.id
                                            artifactProgress = OperationProgressState(true, "Mengunduh ${art.name}.zip...", 4)
                                            toastController.showProgress("Mengunduh ${art.name}.zip...", 4)
                                            scope.launch {
                                                repository.downloadArtifactToInternalStorage(
                                                    owner = owner,
                                                    repo = repoName,
                                                    artifact = art,
                                                    runId = run.id,
                                                    onProgress = { s, p, d ->
                                                        scope.launch {
                                                            artifactProgress = OperationProgressState(true, s, p, d)
                                                            toastController.showProgress(s, p, d)
                                                        }
                                                    }
                                                ).fold(
                                                    onSuccess = { rec ->
                                                        var savedPub = false
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                            savedPub = PublicDownloadsHelper.saveFileToPublicDownloads(
                                                                context = context,
                                                                sourceFile = File(rec.localPath),
                                                                fileName = rec.fileName,
                                                                mimeType = "application/zip"
                                                            ).isSuccess
                                                        }
                                                        downloadingArtifactId = null
                                                        artifactProgress = OperationProgressState()
                                                        toastController.showSuccess(
                                                            if (savedPub) "${rec.fileName} (utuh) tersimpan di Download/ HP & Downloads!"
                                                            else "${rec.fileName} tersimpan di Downloads!"
                                                        )
                                                        onOpenDownloadsTab()
                                                    },
                                                    onFailure = { err ->
                                                        downloadingArtifactId = null
                                                        artifactProgress = OperationProgressState()
                                                        toastController.showError("Gagal unduh artifak: ${err.localizedMessage}")
                                                    }
                                                )
                                            }
                                        },
                                        enabled = !art.expired && !anyBusy,
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        if (downloadingArtifactId == art.id) {
                                            Text("Unduh ${artifactProgress.percent}%", fontSize = 10.sp, color = palette.rose, maxLines = 1, softWrap = false)
                                        } else {
                                            Text("Unduh ZIP (Utuh)", fontSize = 10.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // Log Search + Save/Copy actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = logSearch,
                        onValueChange = { logSearch = it },
                        placeholder = { Text("Filter baris log...", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Build Logs", filteredLogText))
                        toastController.showSuccess("Log build disalin!")
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Salin Log", tint = palette.dark)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            repository.saveLogToDownloads(owner, repoName, run.id, logsText).onSuccess {
                                toastController.showSuccess("Log disimpan ke tab Downloads!")
                            }
                        }
                    }) {
                        Icon(Icons.Default.SaveAlt, contentDescription = "Simpan Log", tint = palette.rose)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(palette.dark, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    if (isLoadingLogs) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            InlineLinearProgressBar(
                                stageLabel = "Mengunduh log build...",
                                percent = logLoadPercent
                            )
                        }
                    } else {
                        Text(
                            text = filteredLogText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = palette.cream,
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.releasesListItems(
    repoFullName: String,
    releases: List<GitHubRelease>,
    filteredReleases: List<GitHubRelease>,
    releaseSearch: String,
    onReleaseSearchChange: (String) -> Unit,
    releaseFilter: String,
    onReleaseFilterChange: (String) -> Unit,
    palette: KruzenPalette,
    tokens: KruzenUiTokens
) {
    if (releases.isEmpty()) {
        item(key = "releases_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Sell, contentDescription = null, tint = palette.rose, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Belum ada GitHub Release yang dibuat.", color = palette.dark)
                    ThinHighlightText("Gunakan tombol New Release untuk merilis versi & unggah APK/ZIP asset.", color = palette.textMuted)
                }
            }
        }
    } else {
        item(key = "releases_filter_bar") {
            ListSearchAndFilterBar(
                searchQuery = releaseSearch,
                onSearchQueryChange = onReleaseSearchChange,
                searchPlaceholder = "🔍 Cari tag, judul release, atau changelog...",
                filterOptions = listOf(
                    "ALL" to "Semua (${releases.size})",
                    "STABLE" to "Rilis Stabil",
                    "PRE" to "Pre-release"
                ),
                selectedFilterKey = releaseFilter,
                onSelectFilterKey = onReleaseFilterChange,
                searchTestTag = "workflows_releases_search_input"
            )
        }

        if (filteredReleases.isEmpty()) {
            item(key = "releases_no_match") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ThinHighlightText("Tidak ada release yang cocok dengan filter.", color = palette.textMuted)
                }
            }
        } else {
            items(filteredReleases, key = { "rel_${it.id}" }) { rel ->
                Surface(
                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                    color = palette.cardBg,
                    border = BorderStroke(0.75.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(tokens.cardPadding)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = rel.name ?: rel.tagName,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.dark,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            ThinHighlightBadge(rel.tagName)
                        }
                        if (rel.prerelease) {
                            Spacer(modifier = Modifier.height(4.dp))
                            ThinHighlightBadge("Pre-release", badgeColor = MaterialTheme.colorScheme.error)
                        }
                        if (!rel.body.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = rel.body, fontSize = 12.sp, color = palette.textMuted)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        ThinHighlightText("Dibuat: ${rel.createdAt ?: "Baru saja"}", color = palette.textMuted)

                        if (repoFullName.isNotBlank() || !rel.htmlUrl.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            CopyAndOpenUrlButtons(
                                url = GitHubLinkBuilder.releaseUrl(repoFullName, rel.tagName, rel.htmlUrl),
                                label = "URL Release ${rel.tagName}",
                                copyText = "Salin Link Release",
                                openText = "Buka Browser",
                                copyTestTag = "release_copy_url_${rel.id}",
                                openTestTag = "release_open_url_${rel.id}"
                            )
                        }

                        if (!rel.assets.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = palette.border)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Assets Unduhan (${rel.assets.size}):", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                            Spacer(modifier = Modifier.height(4.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rel.assets.forEach { asset ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = palette.cream.copy(alpha = 0.6f),
                                        border = BorderStroke(0.5.dp, palette.border),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "${asset.name} (${ZipExtractor.formatSize(asset.size)})",
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.dark
                                            )
                                            CopyAndOpenUrlButtons(
                                                url = asset.browserDownloadUrl,
                                                label = "URL Unduh ${asset.name}",
                                                copyText = "Salin Link Unduh",
                                                openText = "Unduh di Browser",
                                                copyTestTag = "asset_copy_url_${asset.id}",
                                                openTestTag = "asset_open_url_${asset.id}"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.actionsListItems(
    repoFullName: String,
    runs: List<WorkflowRun>,
    filteredRuns: List<WorkflowRun>,
    workflowNames: List<String>,
    selectedWorkflowName: String,
    onSelectedWorkflowNameChange: (String) -> Unit,
    actionSearch: String,
    onActionSearchChange: (String) -> Unit,
    actionStatusFilter: String,
    onActionStatusFilterChange: (String) -> Unit,
    palette: KruzenPalette,
    tokens: KruzenUiTokens,
    onOpenDetail: (WorkflowRun) -> Unit,
    onRerun: (Long) -> Unit
) {
    if (runs.isEmpty()) {
        item(key = "actions_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.PlayCircle, contentDescription = null, tint = palette.rose, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Tidak ada riwayat GitHub Actions.", color = palette.dark)
                    ThinHighlightText("Tambahkan file workflow di .github/workflows untuk mengaktifkan.", color = palette.textMuted)
                }
            }
        }
    } else {
        item(key = "actions_filter_dropdown") {
            SearchableDropdownField(
                title = "Filter Workflow Actions",
                items = workflowNames,
                selectedItem = selectedWorkflowName,
                selectedDisplayText = if (selectedWorkflowName == "ALL") "Semua Workflow (${runs.size})" else "Workflow: $selectedWorkflowName",
                itemLabel = { if (it == "ALL") "Semua Workflow (${runs.size})" else it },
                leadingIcon = Icons.Default.AccountTree,
                searchPlaceholder = "🔍 Cari workflow...",
                onSelect = onSelectedWorkflowNameChange,
                modifier = Modifier.fillMaxWidth(),
                testTagName = "workflows_actions_filter_dropdown"
            )
        }

        item(key = "actions_filter_bar") {
            ListSearchAndFilterBar(
                searchQuery = actionSearch,
                onSearchQueryChange = onActionSearchChange,
                searchPlaceholder = "🔍 Cari workflow, branch, atau #run ID...",
                filterOptions = listOf(
                    "ALL" to "Semua (${runs.size})",
                    "SUCCESS" to "Sukses",
                    "FAILURE" to "Gagal",
                    "ACTIVE" to "Berjalan"
                ),
                selectedFilterKey = actionStatusFilter,
                onSelectFilterKey = onActionStatusFilterChange,
                searchTestTag = "workflows_actions_search_input"
            )
        }

        if (filteredRuns.isEmpty()) {
            item(key = "actions_no_match") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ThinHighlightText("Tidak ada workflow run yang cocok dengan filter.", color = palette.textMuted)
                }
            }
        } else {
            items(filteredRuns, key = { "run_${it.id}" }) { run ->
                val isSuccess = run.conclusion == "success"
                val isFailure = run.conclusion == "failure"

                Surface(
                    onClick = { onOpenDetail(run) },
                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                    color = palette.cardBg,
                    border = BorderStroke(0.75.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(tokens.cardPadding)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isSuccess) Icons.Default.CheckCircle
                                else if (isFailure) Icons.Default.Cancel
                                else Icons.Default.HourglassEmpty,
                                contentDescription = null,
                                tint = if (isSuccess) Color(0xFF22C55E)
                                else if (isFailure) Color(0xFFEF4444)
                                else Color(0xFFF59E0B),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = run.name ?: "CI Build Workflow", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                                ThinHighlightText("Branch: ${run.headBranch ?: "main"} · Status: ${run.status} (${run.conclusion ?: "running"}) · Tap untuk Log & APK", color = palette.textMuted)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = { onRerun(run.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                shape = RoundedCornerShape(tokens.smallCornerRadius),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Re-run", fontSize = 10.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        CopyAndOpenUrlButtons(
                            url = GitHubLinkBuilder.workflowRunUrl(repoFullName, run.id, run.htmlUrl),
                            label = "URL Workflow Run #${run.id}",
                            copyText = "Salin Link Run",
                            openText = "Buka Browser"
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.branchesListItems(
    repoFullName: String,
    branches: List<GitHubBranch>,
    filteredBranches: List<GitHubBranch>,
    defaultBranch: String,
    activeBranch: String,
    branchSearch: String,
    onBranchSearchChange: (String) -> Unit,
    branchFilter: String,
    onBranchFilterChange: (String) -> Unit,
    palette: KruzenPalette,
    tokens: KruzenUiTokens,
    onSelectActive: (String) -> Unit,
    onSetDefault: (String) -> Unit,
    onCreateFromBranch: (String) -> Unit,
    onRequestDelete: (String) -> Unit
) {
    if (branches.isEmpty()) {
        item(key = "branches_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AltRoute, contentDescription = null, tint = palette.rose, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Belum ada branch terdeteksi.", color = palette.dark)
                    ThinHighlightText("Tap Refresh atau buat branch baru dengan tombol di bawah.", color = palette.textMuted)
                }
            }
        }
    } else {
        item(key = "branches_filter_bar") {
            ListSearchAndFilterBar(
                searchQuery = branchSearch,
                onSearchQueryChange = onBranchSearchChange,
                searchPlaceholder = "🔍 Cari nama branch atau SHA...",
                filterOptions = listOf(
                    "ALL" to "Semua (${branches.size})",
                    "DEFAULT" to "Default",
                    "ACTIVE" to "Active"
                ),
                selectedFilterKey = branchFilter,
                onSelectFilterKey = onBranchFilterChange,
                searchTestTag = "workflows_branches_search_input"
            )
        }

        if (filteredBranches.isEmpty()) {
            item(key = "branches_no_match") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ThinHighlightText("Tidak ada branch yang cocok dengan filter.", color = palette.textMuted)
                }
            }
        } else {
            items(filteredBranches, key = { "br_${it.name}" }) { b ->
                val isDefault = b.name == defaultBranch
                val isActive = b.name == activeBranch
                var menuExpanded by remember { mutableStateOf(false) }

                Surface(
                    onClick = { onSelectActive(b.name) },
                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                    color = if (isActive) palette.palePink.copy(alpha = 0.55f) else palette.cardBg,
                    border = BorderStroke(
                        if (isActive || isDefault) 1.dp else 0.5.dp,
                        if (isActive) palette.dark else if (isDefault) palette.rose else palette.border
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Default.AltRoute,
                                contentDescription = null,
                                tint = if (isActive) palette.dark else palette.rose,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = b.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                                ThinHighlightText("Commit SHA: ${b.commit.sha.take(7)} · Tap untuk jadikan aktif", color = palette.textMuted)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isDefault) {
                                ThinHighlightBadge("Default", badgeColor = palette.rose)
                            }
                            if (isActive) {
                                ThinHighlightBadge("Active", badgeColor = palette.dark)
                            }
                            val branchContext = androidx.compose.ui.platform.LocalContext.current
                            val branchToast = LocalToastController.current
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Aksi Branch", tint = palette.dark, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Salin Link Branch") },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                        onClick = {
                                            menuExpanded = false
                                            copyUrlToClipboard(
                                                branchContext,
                                                "URL Branch ${b.name}",
                                                GitHubLinkBuilder.treeUrl(repoFullName, b.name),
                                                branchToast
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Buka Branch di Browser") },
                                        leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                                        onClick = {
                                            menuExpanded = false
                                            openUrlInBrowser(
                                                branchContext,
                                                GitHubLinkBuilder.treeUrl(repoFullName, b.name),
                                                branchToast
                                            )
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Pilih sebagai Active Branch") },
                                        leadingIcon = { Icon(Icons.Default.CheckCircleOutline, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onSelectActive(b.name)
                                        }
                                    )
                                    if (!isDefault) {
                                        DropdownMenuItem(
                                            text = { Text("Jadikan Default Branch") },
                                            leadingIcon = { Icon(Icons.Default.StarOutline, null) },
                                            onClick = {
                                                menuExpanded = false
                                                onSetDefault(b.name)
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Buat Branch Baru dari Sini") },
                                        leadingIcon = { Icon(Icons.Default.CallSplit, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onCreateFromBranch(b.name)
                                        }
                                    )
                                    if (!isDefault) {
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("Hapus Branch", color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuExpanded = false
                                                onRequestDelete(b.name)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.secretsListItems(
    secrets: List<RepoSecretItem>,
    filteredSecrets: List<RepoSecretItem>,
    secretSearch: String,
    onSecretSearchChange: (String) -> Unit,
    palette: KruzenPalette,
    tokens: KruzenUiTokens,
    onCreateNew: () -> Unit,
    onEditSecret: (String) -> Unit,
    onDeleteSecret: (String) -> Unit
) {
    item(key = "secrets_security_note") {
        Surface(
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            color = palette.palePink.copy(alpha = 0.55f),
            border = BorderStroke(0.75.dp, palette.rose.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.VpnKey, contentDescription = null, tint = palette.rose, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GitHub Actions Secrets (SealedBox X25519)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.dark
                    )
                    ThinHighlightText(
                        text = "Untuk keamanan GitHub, nilai secret lama tidak dapat dilihat kembali—hanya bisa ditambah, diperbarui, atau dihapus.",
                        color = palette.textMuted
                    )
                }
            }
        }
    }

    if (secrets.isEmpty()) {
        item(key = "secrets_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = palette.rose, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Belum ada Actions Secret di repositori ini.", color = palette.dark, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    ThinHighlightText("Cocok untuk KEYSTORE_BASE64, SIGNING_PASSWORD, atau API token CI/CD.", color = palette.textMuted)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onCreateNew,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier.testTag("empty_add_secret_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tambah Secret Pertama", fontSize = 12.sp)
                    }
                }
            }
        }
    } else {
        item(key = "secrets_search_bar") {
            OutlinedTextField(
                value = secretSearch,
                onValueChange = onSecretSearchChange,
                placeholder = { Text("🔍 Cari nama secret...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(tokens.smallCornerRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workflows_secrets_search_input")
            )
        }

        if (filteredSecrets.isEmpty()) {
            item(key = "secrets_no_match") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ThinHighlightText("Tidak ada secret yang cocok dengan pencarian.", color = palette.textMuted)
                }
            }
        } else {
            items(filteredSecrets, key = { "sec_${it.name}" }) { sec ->
                Surface(
                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                    color = palette.cardBg,
                    border = BorderStroke(0.75.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(tokens.cardPadding),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VpnKey,
                            contentDescription = null,
                            tint = palette.rose,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sec.name,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.dark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            ThinHighlightText(
                                text = "Diperbarui: ${(sec.updatedAt ?: sec.createdAt ?: "Baru saja").take(10)}",
                                color = palette.textMuted
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        OutlinedButton(
                            onClick = { onEditSecret(sec.name) },
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("edit_secret_${sec.name}")
                        ) {
                            Text("Update", fontSize = 10.sp, color = palette.dark, maxLines = 1, softWrap = false)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = { onDeleteSecret(sec.name) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("delete_secret_${sec.name}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus Secret ${sec.name}",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
