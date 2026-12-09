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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.xiyu.data.model.*
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.theme.*
import com.example.xiyu.util.PublicDownloadsHelper
import com.example.xiyu.util.WorkflowTemplateGenerator
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.time.Duration
import java.time.Instant

@Composable
fun CiCdMonitorScreen(
    appViewModel: AppStateViewModel,
    onNavigateToSecrets: (GitHubRepo) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current
    val state by appViewModel.cicdState.collectAsState()
    val isRefreshingRepos by appViewModel.isRefreshingRepos.collectAsState()

    var selectedWorkflowFilter by remember { mutableStateOf("ALL") }
    var runSearchQuery by remember { mutableStateOf("") }
    var runStatusFilter by remember { mutableStateOf("ALL") }

    var showGenerateWorkflowDialog by remember { mutableStateOf(false) }
    var showRunWorkflowDialog by remember { mutableStateOf(false) }
    var releaseSourceRun by remember { mutableStateOf<WorkflowRun?>(null) }
    var isScanningRepos by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        appViewModel.ensureCiCdInitialized()
    }

    // Automatic cacheDir cleanup whenever user exits CI/CD Monitor
    DisposableEffect(Unit) {
        onDispose {
            appViewModel.clearCiCdCache()
        }
    }

    val selectedRepo = state.selectedRepo
    val workflowNames = remember(state.runs) {
        listOf("ALL") + state.runs.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.distinct().sorted()
    }
    val successCount = state.runs.count { it.conclusion == "success" }
    val failCount = state.runs.count { it.conclusion == "failure" }
    val activeCount = state.runs.count {
        it.status == "queued" || it.status == "in_progress" || it.status == "waiting" || it.status == "pending"
    }

    val filteredRuns = remember(state.runs, selectedWorkflowFilter, runSearchQuery, runStatusFilter) {
        val q = runSearchQuery.trim()
        state.runs.filter { run ->
            val matchesWorkflow = selectedWorkflowFilter == "ALL" || run.name == selectedWorkflowFilter
            val isSuccess = run.conclusion == "success"
            val isFailure = run.conclusion == "failure"
            val isActive = run.status == "queued" || run.status == "in_progress" || run.status == "waiting" || run.status == "pending"
            val matchesStatus = when (runStatusFilter) {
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

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(if (tokens.isGlass) Color.Transparent else palette.cream)
            .testTag("cicd_monitor_screen"),
        contentPadding = PaddingValues(
            start = if (tokens.isCompact) 12.dp else 16.dp,
            end = if (tokens.isCompact) 12.dp else 16.dp,
            top = if (tokens.isCompact) 8.dp else 10.dp,
            bottom = 48.dp
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.itemSpacing)
    ) {
        // Header
        item(key = "cicd_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "KRUZENLAB CI/CD MONITOR ⚡",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.rose,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = "Actions & Artifact Monitor",
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = palette.dark
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThinHighlightText("Error highlight Gradle · Ekstrak APK & Release")
                        if (state.isAutoPolling) {
                            ThinHighlightBadge("Polling 5s", badgeColor = Color(0xFFF59E0B))
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            isScanningRepos = true
                            toastController.showProgress("Memindai ulang repositori...", 15)
                            appViewModel.rescanAllRepositoriesWithSummary(
                                onProgress = { s, p -> toastController.showProgress(s, p) }
                            ) { summary, err ->
                                isScanningRepos = false
                                if (err == null) {
                                    toastController.showSuccess(
                                        summary?.buildToastMessage("Daftar repositori dipindai ulang")
                                            ?: "Daftar repositori dipindai ulang!"
                                    )
                                } else {
                                    toastController.showError(err)
                                }
                            }
                        },
                        enabled = !isScanningRepos && !isRefreshingRepos,
                        modifier = Modifier.testTag("cicd_rescan_repos_btn")
                    ) {
                        Icon(
                            imageVector = if (isScanningRepos || isRefreshingRepos) Icons.Default.HourglassBottom else Icons.Default.ManageSearch,
                            contentDescription = "Scan Ulang Repo",
                            tint = palette.rose
                        )
                    }

                    RefreshIconButton(
                        isRefreshing = state.isLoadingRuns || isRefreshingRepos,
                        contentDescription = "Refresh Repo & Runs CI/CD",
                        onClick = {
                            toastController.showProgress("Menyegarkan repositori & runs CI/CD...", 15)
                            appViewModel.refreshCiCdAll(
                                onProgress = { s, p -> toastController.showProgress(s, p) }
                            ) { summary, err ->
                                if (err == null) {
                                    val msg = if (summary != null && summary.newRepoNames.isNotEmpty()) {
                                        "${summary.buildToastMessage()} · Riwayat CI/CD diperbarui"
                                    } else {
                                        "Daftar repo (${summary?.totalCount ?: state.repos.size}) & riwayat CI/CD diperbarui"
                                    }
                                    toastController.showSuccess(msg)
                                } else {
                                    toastController.showError(err)
                                }
                            }
                        },
                        modifier = Modifier.testTag("refresh_cicd_runs_btn")
                    )
                }
            }
        }

        if (state.operationProgress.isActive) {
            item(key = "cicd_operation_progress") {
                OperationProgressCard(
                    progress = state.operationProgress,
                    testTagName = "cicd_operation_progress_card"
                )
            }
        }

        // Repo Selector + Gen Workflow + Secrets Shortcut
        item(key = "cicd_repo_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchableDropdownField(
                    title = "Pilih Repositori CI/CD",
                    items = state.repos,
                    selectedItem = selectedRepo,
                    selectedDisplayText = selectedRepo?.fullName ?: "Pilih Repositori...",
                    itemLabel = { it.fullName },
                    itemSubtitle = { it.description ?: "Branch: ${it.defaultBranch}" },
                    itemBadge = { if (it.isPrivate) "Private" else "Public" },
                    leadingIcon = Icons.Default.Folder,
                    searchPlaceholder = "🔍 Cari repositori CI/CD...",
                    onSelect = { repo ->
                        selectedWorkflowFilter = "ALL"
                        runSearchQuery = ""
                        appViewModel.selectCiCdRepo(repo)
                    },
                    onRefresh = {
                        appViewModel.refreshCiCdAll { summary, err ->
                            if (err == null) {
                                toastController.showSuccess(
                                    summary?.buildToastMessage("Daftar repositori CI/CD diperbarui")
                                        ?: "Daftar repositori diperbarui"
                                )
                            } else {
                                toastController.showError(err)
                            }
                        }
                    },
                    isRefreshing = isRefreshingRepos,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "cicd_repo_searchable_dropdown"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { showRunWorkflowDialog = true },
                        enabled = selectedRepo != null,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1.15f)
                            .height(42.dp)
                            .testTag("cicd_run_workflow_btn")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Run Workflow", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }

                    OutlinedButton(
                        onClick = { showGenerateWorkflowDialog = true },
                        enabled = selectedRepo != null,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("generate_workflow_btn")
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = palette.rose, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gen YAML", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
                    }

                    OutlinedButton(
                        onClick = {
                            if (selectedRepo != null) {
                                onNavigateToSecrets(selectedRepo)
                            }
                        },
                        enabled = selectedRepo != null,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .height(42.dp)
                            .testTag("cicd_secrets_shortcut_btn")
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = palette.rose, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Secrets", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
                    }
                }

                if (selectedRepo != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CopyAndOpenUrlButtons(
                            url = GitHubLinkBuilder.actionsHubUrl(selectedRepo.fullName),
                            label = "URL GitHub Actions",
                            copyText = "Salin Link Actions",
                            openText = "Buka Actions",
                            copyTestTag = "cicd_copy_actions_url_btn",
                            openTestTag = "cicd_open_actions_url_btn"
                        )
                        CopyAndOpenUrlButtons(
                            url = GitHubLinkBuilder.repoUrl(selectedRepo.fullName, selectedRepo.htmlUrl),
                            label = "URL Repo",
                            copyText = "Salin Link Repo",
                            openText = "Buka Repo",
                            copyTestTag = "cicd_copy_repo_url_btn",
                            openTestTag = "cicd_open_repo_url_btn"
                        )
                    }
                }
            }
        }

        // Workflow Filter & Search Bar
        item(key = "cicd_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchableDropdownField(
                    title = "Filter Workflow",
                    items = workflowNames,
                    selectedItem = selectedWorkflowFilter,
                    selectedDisplayText = if (selectedWorkflowFilter == "ALL") "Semua Workflow (${state.runs.size} runs)" else "Workflow: $selectedWorkflowFilter",
                    itemLabel = { wf -> if (wf == "ALL") "Semua Workflow (${state.runs.size})" else wf },
                    leadingIcon = Icons.Default.AccountTree,
                    searchPlaceholder = "🔍 Cari nama workflow...",
                    onSelect = { selectedWorkflowFilter = it },
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "cicd_workflow_searchable_dropdown"
                )

                ListSearchAndFilterBar(
                    searchQuery = runSearchQuery,
                    onSearchQueryChange = { runSearchQuery = it },
                    searchPlaceholder = "🔍 Cari workflow, branch, atau #run ID...",
                    filterOptions = listOf(
                        "ALL" to "Semua (${state.runs.size})",
                        "SUCCESS" to "Sukses ($successCount)",
                        "FAILURE" to "Gagal ($failCount)",
                        "ACTIVE" to "Berjalan ($activeCount)"
                    ),
                    selectedFilterKey = runStatusFilter,
                    onSelectFilterKey = { runStatusFilter = it },
                    searchTestTag = "cicd_runs_search_input"
                )
            }
        }

        if (state.isLoadingRuns && state.runs.isEmpty()) {
            item(key = "cicd_loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    InlineLinearProgressBar(
                        stageLabel = state.operationProgress.stageLabel.ifBlank { "Memuat riwayat GitHub Actions..." },
                        percent = state.operationProgress.percent.takeIf { it > 0 } ?: 35,
                        detailText = state.operationProgress.detailText
                    )
                }
            }
        } else if (filteredRuns.isEmpty()) {
            item(key = "cicd_empty") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.MonitorHeart, contentDescription = null, tint = palette.rose, modifier = Modifier.size(46.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (state.runs.isEmpty()) "Belum ada riwayat workflow run." else "Tidak ada workflow run yang cocok.",
                            fontWeight = FontWeight.SemiBold,
                            color = palette.dark
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        ThinHighlightText(
                            text = if (state.runs.isEmpty()) "Gunakan tombol \"Gen Workflow\" di atas untuk membuat .github/workflows/build.yml otomatis."
                            else "Coba ubah filter workflow, status, atau kata kunci.",
                            color = palette.textMuted
                        )
                    }
                }
            }
        } else {
            items(filteredRuns, key = { it.id }) { run ->
                val isActiveRun = run.status == "queued" || run.status == "in_progress" || run.status == "waiting" || run.status == "pending"
                CiCdRunCard(
                    run = run,
                    repoFullName = selectedRepo?.fullName ?: "",
                    isCancelling = state.cancellingRunId == run.id,
                    isRerunning = state.rerunningRunId == run.id,
                    onClick = { appViewModel.openCiCdRunDetail(run) },
                    onCancel = if (isActiveRun) {
                        {
                            appViewModel.cancelCiCdRun(
                                runId = run.id,
                                onError = { toastController.showError(it) },
                                onSuccess = { toastController.showSuccess("Workflow run #${run.id} dibatalkan!") }
                            )
                        }
                    } else null,
                    onRerun = if (!isActiveRun) {
                        {
                            appViewModel.rerunCiCdRun(
                                runId = run.id,
                                onError = { toastController.showError(it) },
                                onSuccess = { toastController.showSuccess("Re-run workflow #${run.id} dimulai!") }
                            )
                        }
                    } else null,
                    onMakeRelease = if (run.conclusion == "success") {
                        { releaseSourceRun = run }
                    } else null
                )
            }
        }

        item(key = "cicd_footer") {
            AttributionFooter()
        }
    }

    // Run Detail Modal (Jobs + Steps + Gradle Error Logs + Dual-Mode Artifacts)
    if (state.selectedRun != null && selectedRepo != null) {
        CiCdRunDetailDialog(
            appViewModel = appViewModel,
            owner = selectedRepo.fullName.substringBefore('/'),
            repoName = selectedRepo.name,
            run = state.selectedRun!!,
            onOpenRunLatest = {
                appViewModel.closeCiCdRunDetail()
                showRunWorkflowDialog = true
            },
            onDismiss = { appViewModel.closeCiCdRunDetail() }
        )
    }

    // Quick "Jadikan Release" Dialog from successful build run
    if (releaseSourceRun != null && selectedRepo != null) {
        QuickReleaseFromRunDialog(
            appViewModel = appViewModel,
            repo = selectedRepo,
            run = releaseSourceRun!!,
            onDismiss = { releaseSourceRun = null }
        )
    }

    // Interactive Editable Workflow Generator & Direct Dispatch Modal
    if (showGenerateWorkflowDialog && selectedRepo != null) {
        InteractiveWorkflowGeneratorDialog(
            appViewModel = appViewModel,
            repo = selectedRepo,
            onDismiss = { showGenerateWorkflowDialog = false }
        )
    }

    // Run Existing / Custom Workflow Dialog (workflow_dispatch on latest branch commit)
    if (showRunWorkflowDialog && selectedRepo != null) {
        RunWorkflowDialog(
            appViewModel = appViewModel,
            repo = selectedRepo,
            initialBranch = selectedRepo.defaultBranch.ifBlank { "main" },
            onDismiss = { showRunWorkflowDialog = false }
        )
    }
}

@Composable
private fun InteractiveWorkflowGeneratorDialog(
    appViewModel: AppStateViewModel,
    repo: GitHubRepo,
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toastController = LocalToastController.current
    val owner = remember(repo.fullName) { repo.fullName.substringBefore('/') }

    var workflowFileName by remember(repo.fullName) { mutableStateOf(".github/workflows/build.yml") }
    var targetBranch by remember(repo.fullName) { mutableStateOf(repo.defaultBranch.ifBlank { "main" }) }
    var options by remember(repo.fullName) {
        mutableStateOf(WorkflowTemplateOptions(branchName = repo.defaultBranch.ifBlank { "main" }))
    }
    var yamlText by remember(repo.fullName) {
        mutableStateOf(WorkflowTemplateGenerator.generateAndroidBuildWorkflow(options))
    }

    var availableBranches by remember(repo.fullName) { mutableStateOf<List<GitHubBranch>>(emptyList()) }
    var showBranchPickerDialog by remember { mutableStateOf(false) }

    var isLoadingFromRepo by remember { mutableStateOf(false) }
    var showRepoExplorerDialog by remember { mutableStateOf(false) }

    var isCommitting by remember { mutableStateOf(false) }
    var isCommittingAndRunning by remember { mutableStateOf(false) }
    var commitStage by remember { mutableStateOf("") }
    var commitPercent by remember { mutableIntStateOf(0) }
    var pendingConfirmAction by remember { mutableStateOf<String?>(null) } // "COMMIT_ONLY" or "COMMIT_AND_RUN"

    val localYamlPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val loadRes = withContext(Dispatchers.IO) {
                    runCatching {
                        val displayName = resolveDocumentDisplayName(context, uri)
                            ?.takeIf { it.isNotBlank() }
                            ?: "custom-workflow.yml"
                        val text = context.contentResolver.openInputStream(uri)?.use { inp ->
                            inp.bufferedReader(Charsets.UTF_8).readText()
                        } ?: error("Tidak dapat membaca isi berkas lokal.")
                        displayName to text
                    }
                }
                loadRes.fold(
                    onSuccess = { (fileName, text) ->
                        if (text.isBlank()) {
                            toastController.showError("Berkas $fileName kosong.")
                        } else {
                            val normalizedName = if (fileName.endsWith(".yml", true) || fileName.endsWith(".yaml", true)) {
                                fileName
                            } else {
                                "$fileName.yml"
                            }
                            workflowFileName = ".github/workflows/$normalizedName"
                            yamlText = text
                            options = WorkflowTemplateGenerator.parseOptionsFromYaml(
                                yaml = text,
                                fallbackBranch = targetBranch.ifBlank { repo.defaultBranch }
                            )
                            toastController.showSuccess("$normalizedName berhasil dimuat dari penyimpanan HP!")
                        }
                    },
                    onFailure = { err ->
                        toastController.showError("Gagal memuat file YAML lokal: ${err.localizedMessage}")
                    }
                )
            }
        }
    }

    LaunchedEffect(repo.fullName) {
        appViewModel.repository.getBranches(owner, repo.name).onSuccess { list ->
            availableBranches = list
        }
    }

    fun applyQuickOptions(nextOptions: WorkflowTemplateOptions) {
        val patched = WorkflowTemplateGenerator.smartPatchYaml(yamlText, options, nextOptions)
        options = nextOptions
        yamlText = patched
    }

    fun loadSpecificWorkflowFile(item: RepoContentItem) {
        scope.launch {
            isLoadingFromRepo = true
            appViewModel.repository.getSingleFileContent(
                owner = owner,
                repo = repo.name,
                path = item.path,
                branch = targetBranch.ifBlank { repo.defaultBranch }
            ).fold(
                onSuccess = { fileContent ->
                    val decoded = runCatching {
                        val cleaned = (fileContent.content ?: "").replace("\n", "").replace("\r", "")
                        String(Base64.decode(cleaned, Base64.DEFAULT), Charsets.UTF_8)
                    }.getOrDefault("")
                    if (decoded.isBlank()) {
                        toastController.showError("Isi file ${item.name} kosong atau gagal didekode.")
                    } else {
                        workflowFileName = item.path
                        yamlText = decoded
                        options = WorkflowTemplateGenerator.parseOptionsFromYaml(
                            yaml = decoded,
                            fallbackBranch = targetBranch.ifBlank { repo.defaultBranch }
                        )
                        toastController.showSuccess("Workflow ${item.name} dimuat ke editor!")
                    }
                    isLoadingFromRepo = false
                },
                onFailure = { err ->
                    isLoadingFromRepo = false
                    toastController.showError("Gagal membaca ${item.name}: ${err.localizedMessage}")
                }
            )
        }
    }

    val isBusy = isCommitting || isCommittingAndRunning || isLoadingFromRepo
    val lineCount = remember(yamlText) { if (yamlText.isEmpty()) 0 else yamlText.split("\n").size }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .testTag("workflow_generator_dialog"),
            shape = RoundedCornerShape(tokens.cardCornerRadius + 4.dp),
            color = palette.cream,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                // Header + Muat dari Repo button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "EDITOR WORKFLOW CI/CD ⚡",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.rose,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = repo.fullName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = palette.dark,
                            maxLines = 1
                        )
                    }

                    IconButton(
                        onClick = { if (!isBusy) onDismiss() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup Editor Workflow", tint = palette.dark)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Dual Source Load Row: "Muat dari Repo" Explorer + "Muat dari Lokal HP" (SAF)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showRepoExplorerDialog = true },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("workflow_load_from_repo_btn")
                    ) {
                        if (isLoadingFromRepo) {
                            Text("Memuat (50%)...", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.rose, maxLines = 1, softWrap = false)
                        } else {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.dark)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Muat dari Repo", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            localYamlPickerLauncher.launch(arrayOf("application/x-yaml", "text/yaml", "text/plain", "*/*"))
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("workflow_load_from_local_btn")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.rose)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Muat dari Lokal HP", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = palette.rose, maxLines = 1, softWrap = false)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Editable Workflow Filename & Target Branch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = workflowFileName,
                        onValueChange = { workflowFileName = it },
                        label = { Text("Nama File Workflow", fontSize = 10.sp) },
                        placeholder = { Text(".github/workflows/build.yml", fontSize = 11.sp) },
                        singleLine = true,
                        enabled = !isBusy,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.dark),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier
                            .weight(1.45f)
                            .testTag("workflow_filename_input")
                    )

                    OutlinedTextField(
                        value = targetBranch,
                        onValueChange = { nextBranch ->
                            targetBranch = nextBranch
                            applyQuickOptions(options.copy(branchName = nextBranch.ifBlank { repo.defaultBranch }))
                        },
                        label = { Text("Target Branch", fontSize = 10.sp) },
                        singleLine = true,
                        enabled = !isBusy,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.dark),
                        trailingIcon = {
                            if (availableBranches.isNotEmpty()) {
                                IconButton(
                                    onClick = { showBranchPickerDialog = true },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = "Pilih Branch", tint = palette.rose)
                                }
                            }
                        },
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("workflow_target_branch_input")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Quick-Settings Controls (Smart Patch without wiping custom manual YAML)
                Surface(
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    color = palette.cardBg,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Pengaturan Cepat (Smart Patch Blok YAML)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.rose
                            )
                            ThinHighlightBadge("$lineCount baris", badgeColor = palette.dark)
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Row 1: on: Triggers
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("on:", fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                            WorkflowQuickChip(
                                label = "push",
                                selected = options.enablePush,
                                testTagName = "wf_toggle_push",
                                onClick = { applyQuickOptions(options.copy(enablePush = !options.enablePush)) }
                            )
                            WorkflowQuickChip(
                                label = "pull_request",
                                selected = options.enablePullRequest,
                                testTagName = "wf_toggle_pr",
                                onClick = { applyQuickOptions(options.copy(enablePullRequest = !options.enablePullRequest)) }
                            )
                            WorkflowQuickChip(
                                label = "workflow_dispatch",
                                selected = options.enableWorkflowDispatch,
                                testTagName = "wf_toggle_dispatch",
                                onClick = { applyQuickOptions(options.copy(enableWorkflowDispatch = !options.enableWorkflowDispatch)) }
                            )
                            WorkflowQuickChip(
                                label = "schedule",
                                selected = options.enableSchedule,
                                testTagName = "wf_toggle_schedule",
                                onClick = { applyQuickOptions(options.copy(enableSchedule = !options.enableSchedule)) }
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Row 2: Build Variant & JDK Version
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Build:", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.textMuted)
                            WorkflowQuickChip(
                                label = "assembleDebug",
                                selected = options.buildTask == "assembleDebug",
                                testTagName = "wf_build_debug",
                                onClick = { applyQuickOptions(options.copy(buildTask = "assembleDebug")) }
                            )
                            WorkflowQuickChip(
                                label = "assembleRelease",
                                selected = options.buildTask == "assembleRelease",
                                testTagName = "wf_build_release",
                                onClick = { applyQuickOptions(options.copy(buildTask = "assembleRelease")) }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("JDK:", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.textMuted)
                            WorkflowQuickChip(
                                label = "Java 17",
                                selected = options.javaVersion == "17",
                                testTagName = "wf_jdk_17",
                                onClick = { applyQuickOptions(options.copy(javaVersion = "17")) }
                            )
                            WorkflowQuickChip(
                                label = "Java 21",
                                selected = options.javaVersion == "21",
                                testTagName = "wf_jdk_21",
                                onClick = { applyQuickOptions(options.copy(javaVersion = "21")) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Interactive Monospace YAML Editor (spellcheck=false equivalent)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color(0xFF14181F), RoundedCornerShape(tokens.smallCornerRadius))
                        .border(1.dp, palette.border, RoundedCornerShape(tokens.smallCornerRadius))
                        .padding(10.dp)
                ) {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    BasicTextField(
                        value = yamlText,
                        onValueChange = { yamlText = it },
                        enabled = !isBusy,
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFFF3F4F6)
                        ),
                        cursorBrush = SolidColor(Color(0xFFC8A86B)),
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .horizontalScroll(hScroll)
                            .testTag("workflow_yaml_editor")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Utility Row: Salin YAML & Reset Template
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("GitHub Workflow YAML", yamlText))
                            toastController.showSuccess("Kode YAML disalin ke clipboard!")
                        },
                        enabled = !isBusy && yamlText.isNotBlank(),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("workflow_copy_yaml_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.dark)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Salin YAML", fontSize = 11.sp, color = palette.dark, maxLines = 1, softWrap = false)
                    }

                    OutlinedButton(
                        onClick = {
                            val defaultOpts = WorkflowTemplateOptions(branchName = targetBranch.ifBlank { repo.defaultBranch })
                            options = defaultOpts
                            yamlText = WorkflowTemplateGenerator.generateAndroidBuildWorkflow(defaultOpts)
                            toastController.showInfo("Template workflow direset ke bawaan.")
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("workflow_reset_template_btn")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.rose)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Reset Template", fontSize = 11.sp, color = palette.rose, maxLines = 1, softWrap = false)
                    }
                }

                if (isCommitting || isCommittingAndRunning) {
                    Spacer(modifier = Modifier.height(6.dp))
                    InlineLinearProgressBar(
                        stageLabel = commitStage.ifBlank { "Menyimpan workflow..." },
                        percent = commitPercent
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Primary Actions Row: Commit ke Repo & Commit & Langsung Run
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { pendingConfirmAction = "COMMIT_ONLY" },
                        enabled = !isBusy && yamlText.isNotBlank(),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("workflow_commit_only_btn")
                    ) {
                        if (isCommitting) {
                            Text("Commit $commitPercent%", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.dark, maxLines = 1, softWrap = false)
                        } else {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp), tint = palette.dark)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Commit ke Repo", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1, softWrap = false)
                        }
                    }

                    Button(
                        onClick = { pendingConfirmAction = "COMMIT_AND_RUN" },
                        enabled = !isBusy && yamlText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .height(44.dp)
                            .testTag("workflow_commit_and_run_btn")
                    ) {
                        if (isCommittingAndRunning) {
                            Text("Run $commitPercent%", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Commit & Langsung Run", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }

    // Branch quick picker dialog (searchable)
    if (showBranchPickerDialog) {
        val branchNames = remember(availableBranches, targetBranch) {
            (availableBranches.map { it.name } + listOf(repo.defaultBranch)).distinct().filter { it.isNotBlank() }
        }
        var branchSearch by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBranchPickerDialog = false },
            title = { Text("Pilih Target Branch", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = palette.dark) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = branchSearch,
                        onValueChange = { branchSearch = it },
                        placeholder = { Text("🔍 Cari branch...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val filtered = branchNames.filter { branchSearch.isBlank() || it.contains(branchSearch, true) }
                    Column(modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        filtered.forEach { br ->
                            Surface(
                                onClick = {
                                    targetBranch = br
                                    applyQuickOptions(options.copy(branchName = br))
                                    showBranchPickerDialog = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (br == targetBranch) palette.palePink else Color.Transparent,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.AccountTree, null, tint = palette.rose, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(br, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { showBranchPickerDialog = false }) { Text("Tutup") }
            },
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            containerColor = palette.cardBg
        )
    }

    // Interactive Repository File & Folder Explorer Dialog for Muat dari Repo
    if (showRepoExplorerDialog) {
        RepoWorkflowExplorerDialog(
            appViewModel = appViewModel,
            owner = owner,
            repoName = repo.name,
            branch = targetBranch.ifBlank { repo.defaultBranch },
            onSelectYamlFile = { item ->
                showRepoExplorerDialog = false
                loadSpecificWorkflowFile(item)
            },
            onDismiss = { showRepoExplorerDialog = false }
        )
    }

    // Confirmation Dialog for Commit ke Repo / Commit & Langsung Run
    if (pendingConfirmAction != null) {
        val isRunMode = pendingConfirmAction == "COMMIT_AND_RUN"
        val normalizedPath = WorkflowTemplateGenerator.normalizeWorkflowPath(workflowFileName)
        val cleanBranch = targetBranch.trim().ifBlank { repo.defaultBranch }
        UniversalConfirmDialog(
            title = if (isRunMode) "Commit & Jalankan Workflow?" else "Commit Workflow ke Repo?",
            message = if (isRunMode) {
                "Berkas $normalizedPath akan disimpan ke ${repo.fullName} (branch $cleanBranch), otomatis menyisipkan workflow_dispatch bila belum ada, lalu langsung dijalankan via GitHub Actions."
            } else {
                "Berkas $normalizedPath akan di-commit ke ${repo.fullName} pada branch $cleanBranch."
            },
            confirmText = if (isRunMode) "Commit & Run" else "Commit",
            onConfirm = {
                pendingConfirmAction = null
                scope.launch {
                    if (isRunMode) isCommittingAndRunning = true else isCommitting = true
                    commitPercent = 15
                    commitStage = "Menyiapkan YAML $normalizedPath..."
                    var finalYaml = yamlText
                    var injectedDispatch = false
                    if (isRunMode) {
                        val (patched, wasInjected) = WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(yamlText)
                        finalYaml = patched
                        injectedDispatch = wasInjected
                        if (wasInjected) {
                            yamlText = patched
                            options = options.copy(enableWorkflowDispatch = true)
                        }
                    }

                    val step1Msg = if (isRunMode) "Menyimpan $normalizedPath & menyiapkan dispatch..." else "Menyimpan $normalizedPath..."
                    commitStage = step1Msg
                    commitPercent = 35
                    toastController.showProgress(step1Msg, 35, cleanBranch)

                    val existingSha = appViewModel.repository
                        .getSingleFileContent(owner, repo.name, normalizedPath, cleanBranch)
                        .getOrNull()?.sha
                    val encoded = Base64.encodeToString(finalYaml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

                    commitPercent = 65
                    commitStage = "Melakukan commit ke $cleanBranch..."
                    toastController.showProgress(commitStage, 65, normalizedPath)

                    appViewModel.repository.createOrUpdateFile(
                        owner = owner,
                        repo = repo.name,
                        path = normalizedPath,
                        contentBase64 = encoded,
                        commitMessage = if (isRunMode) {
                            "ci: update $normalizedPath and trigger workflow_dispatch"
                        } else {
                            "ci: update $normalizedPath via kruzenlab-uploader"
                        },
                        sha = existingSha,
                        branch = cleanBranch
                    ).fold(
                        onSuccess = {
                            if (!isRunMode) {
                                commitPercent = 100
                                isCommitting = false
                                onDismiss()
                                toastController.showSuccess("Workflow $normalizedPath berhasil di-commit!")
                                appViewModel.refreshCiCdRuns()
                            } else {
                                commitPercent = 85
                                commitStage = "Memicu workflow_dispatch..."
                                toastController.showProgress(commitStage, 85, cleanBranch)
                                val fileId = normalizedPath.substringAfterLast('/')
                                appViewModel.repository.triggerWorkflowDispatch(
                                    owner = owner,
                                    repo = repo.name,
                                    workflowIdOrFileName = fileId,
                                    ref = cleanBranch
                                ).fold(
                                    onSuccess = {
                                        commitPercent = 100
                                        isCommittingAndRunning = false
                                        onDismiss()
                                        val note = if (injectedDispatch) " (workflow_dispatch disisipkan otomatis)" else ""
                                        toastController.showSuccess("Workflow di-commit & langsung dijalankan di $cleanBranch!$note")
                                        appViewModel.refreshCiCdRuns()
                                    },
                                    onFailure = { err ->
                                        isCommittingAndRunning = false
                                        toastController.showError("Commit berhasil, namun gagal dispatch: ${err.localizedMessage}")
                                        appViewModel.refreshCiCdRuns()
                                    }
                                )
                            }
                        },
                        onFailure = { err ->
                            isCommitting = false
                            isCommittingAndRunning = false
                            toastController.showError("Gagal commit workflow: ${err.localizedMessage}")
                        }
                    )
                }
            },
            onDismiss = { pendingConfirmAction = null }
        )
    }
}

@Composable
private fun RepoWorkflowExplorerDialog(
    appViewModel: AppStateViewModel,
    owner: String,
    repoName: String,
    branch: String,
    onSelectYamlFile: (RepoContentItem) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current
    val scope = rememberCoroutineScope()

    var currentPath by remember(owner, repoName, branch) { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<RepoContentItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun loadDir(path: String) {
        scope.launch {
            isLoading = true
            errorText = null
            appViewModel.repository.getContents(owner, repoName, path, branch).fold(
                onSuccess = { fetched ->
                    items = fetched.sortedWith(compareBy({ it.type != "dir" }, { it.name.lowercase() }))
                    currentPath = path
                    isLoading = false
                },
                onFailure = { err ->
                    isLoading = false
                    errorText = "Folder \"$path\" tidak ditemukan di branch $branch (${err.localizedMessage ?: "404"})."
                    if (path.isNotBlank() && items.isEmpty()) {
                        toastController.showInfo("Folder $path belum ada di $branch")
                    }
                }
            )
        }
    }

    LaunchedEffect(owner, repoName, branch) {
        loadDir("")
    }

    val filteredItems = remember(items, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) items
        else items.filter { it.name.contains(q, ignoreCase = true) || it.path.contains(q, ignoreCase = true) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.80f)
                .testTag("repo_workflow_explorer_dialog"),
            shape = RoundedCornerShape(tokens.cardCornerRadius + 4.dp),
            color = palette.cream,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("JELAJAHI FILE WORKFLOW", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.rose, letterSpacing = 1.2.sp)
                        Text("$owner/$repoName ($branch)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup Explorer Workflow", tint = palette.dark)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Shortcut row + Breadcrumb + Up button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = { loadDir("") },
                        label = { Text("root /", fontSize = 10.sp) },
                        leadingIcon = { Icon(Icons.Default.Home, null, modifier = Modifier.size(14.dp)) }
                    )
                    AssistChip(
                        onClick = { loadDir(".github/workflows") },
                        label = { Text(".github/workflows", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, null, modifier = Modifier.size(14.dp), tint = palette.rose) }
                    )
                    if (currentPath.isNotBlank()) {
                        AssistChip(
                            onClick = {
                                val parent = currentPath.substringBeforeLast('/', "")
                                loadDir(parent)
                            },
                            label = { Text("⬅️ Kembali (..)", fontSize = 10.sp) }
                        )
                    }
                }

                if (currentPath.isNotBlank()) {
                    Text(
                        text = "Path: /$currentPath",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.rose,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("🔍 Cari file .yml atau folder...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Hapus Pencarian", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("repo_workflow_explorer_search")
                )

                Spacer(modifier = Modifier.height(6.dp))
                ThinHighlightText("Ketuk folder untuk masuk. Hanya file .yml / .yaml yang dapat dipilih.", color = palette.textMuted)
                Spacer(modifier = Modifier.height(6.dp))

                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        InlineLinearProgressBar(
                            stageLabel = "Memuat direktori /${currentPath}...",
                            percent = 45
                        )
                    }
                } else if (errorText != null && filteredItems.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.FolderOff, contentDescription = null, tint = palette.rose, modifier = Modifier.size(36.dp))
                            Text(errorText ?: "Folder kosong", fontSize = 12.sp, color = palette.textMuted)
                            OutlinedButton(onClick = { loadDir("") }) {
                                Text("Kembali ke Root")
                            }
                        }
                    }
                } else if (filteredItems.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        ThinHighlightText("Tidak ada berkas/folder yang cocok.", color = palette.textMuted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(filteredItems, key = { it.path }) { item ->
                            val isDir = item.type == "dir"
                            val isYaml = !isDir && (item.name.endsWith(".yml", true) || item.name.endsWith(".yaml", true))
                            val canTap = isDir || isYaml

                            Surface(
                                onClick = {
                                    if (isDir) {
                                        searchQuery = ""
                                        loadDir(item.path)
                                    } else if (isYaml) {
                                        onSelectYamlFile(item)
                                    }
                                },
                                enabled = canTap,
                                shape = RoundedCornerShape(tokens.smallCornerRadius),
                                color = when {
                                    isDir -> palette.cardBg
                                    isYaml -> palette.palePink.copy(alpha = 0.55f)
                                    else -> palette.cardBg.copy(alpha = 0.4f)
                                },
                                border = BorderStroke(1.dp, if (isYaml) palette.rose else palette.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (canTap) 1f else 0.42f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isDir -> Icons.Default.Folder
                                            isYaml -> Icons.Default.Description
                                            else -> Icons.Default.InsertDriveFile
                                        },
                                        contentDescription = if (isDir) "Folder" else "File",
                                        tint = when {
                                            isDir -> Color(0xFFD97706)
                                            isYaml -> palette.rose
                                            else -> palette.textMuted
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.name,
                                            fontWeight = if (isDir || isYaml) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 13.sp,
                                            color = palette.dark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        ThinHighlightText(
                                            text = when {
                                                isDir -> "Folder · Ketuk untuk membuka"
                                                isYaml -> "${item.path} · Ketuk untuk muat ke editor"
                                                else -> "Bukan file YAML"
                                            },
                                            color = palette.textMuted
                                        )
                                    }
                                    if (isDir || isYaml) {
                                        Icon(
                                            imageVector = if (isDir) Icons.Default.ChevronRight else Icons.Default.DownloadDone,
                                            contentDescription = null,
                                            tint = if (isYaml) palette.rose else palette.dark,
                                            modifier = Modifier.size(18.dp)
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

private fun resolveDocumentDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}

@Composable
private fun WorkflowQuickChip(
    label: String,
    selected: Boolean,
    testTagName: String,
    onClick: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(13.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = palette.dark,
            selectedLabelColor = palette.cream,
            selectedLeadingIconColor = palette.cream
        ),
        modifier = Modifier
            .height(30.dp)
            .testTag(testTagName)
    )
}

@Composable
private fun CiCdRunCard(
    run: WorkflowRun,
    repoFullName: String = "",
    isCancelling: Boolean = false,
    isRerunning: Boolean = false,
    onClick: () -> Unit,
    onCancel: (() -> Unit)? = null,
    onRerun: (() -> Unit)? = null,
    onMakeRelease: (() -> Unit)? = null
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val isSuccess = run.conclusion == "success"
    val isFailure = run.conclusion == "failure"
    val isCancelled = run.conclusion == "cancelled"
    val isActive = run.status == "queued" || run.status == "in_progress" || run.status == "waiting" || run.status == "pending"

    val statusLabel = when {
        isSuccess -> "Success"
        isFailure -> "Failed"
        isCancelled -> "Cancelled"
        isActive -> if (run.status == "queued") "Queued" else "In Progress"
        else -> (run.conclusion ?: run.status ?: "Completed").replaceFirstChar { it.uppercase() }
    }
    val statusColor = when {
        isSuccess -> Color(0xFF16A34A)
        isFailure -> Color(0xFFDC2626)
        isCancelled -> Color(0xFF6B7280)
        else -> Color(0xFFD97706)
    }
    val durationText = remember(run.createdAt, run.updatedAt, run.status) {
        computeIsoDuration(run.createdAt, run.updatedAt, isActive)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cicd_run_card_${run.id}")
    ) {
        Column(modifier = Modifier.padding(tokens.cardPadding)) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = when {
                        isSuccess -> Icons.Default.CheckCircle
                        isFailure -> Icons.Default.Cancel
                        isCancelled -> Icons.Default.DoNotDisturbOn
                        else -> Icons.Default.HourglassBottom
                    },
                    contentDescription = statusLabel,
                    tint = statusColor,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = run.name ?: "Workflow Run #${run.id}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.dark,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThinHighlightBadge(statusLabel, badgeColor = statusColor)
                        ThinHighlightBadge(durationText)
                        ThinHighlightText("Branch: ${run.headBranch ?: "main"}", color = palette.textMuted)
                    }
                }
                Icon(Icons.Default.ChevronRight, contentDescription = "Buka Detail", tint = palette.rose)
            }

            if (onCancel != null || onRerun != null || onMakeRelease != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onCancel != null) {
                        OutlinedButton(
                            onClick = onCancel,
                            enabled = !isCancelling,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("cancel_run_btn_${run.id}")
                        ) {
                            if (isCancelling) {
                                Icon(Icons.Default.HourglassBottom, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Membatalkan...", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            } else {
                                Icon(Icons.Default.StopCircle, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Cancel Workflow", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    if (onRerun != null) {
                        OutlinedButton(
                            onClick = onRerun,
                            enabled = !isRerunning,
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("rerun_run_btn_${run.id}")
                        ) {
                            if (isRerunning) {
                                Icon(Icons.Default.HourglassBottom, contentDescription = null, tint = palette.rose, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Memicu...", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                            } else {
                                Icon(Icons.Default.Replay, contentDescription = null, tint = palette.rose, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Re-run", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                            }
                        }
                    }

                    if (onMakeRelease != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        OutlinedButton(
                            onClick = onMakeRelease,
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("make_release_from_run_${run.id}")
                        ) {
                            Icon(Icons.Default.NewReleases, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Jadikan Release (Auto-APK)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                        }
                    }
                }
            }

            val runWebUrl = GitHubLinkBuilder.workflowRunUrl(repoFullName, run.id, run.htmlUrl)
            if (runWebUrl.startsWith("http")) {
                Spacer(modifier = Modifier.height(8.dp))
                CopyAndOpenUrlButtons(
                    url = runWebUrl,
                    label = "URL Build #${run.id}",
                    copyText = "Salin Link Run",
                    openText = "Buka Browser",
                    copyTestTag = "cicd_copy_run_url_${run.id}",
                    openTestTag = "cicd_open_run_url_${run.id}"
                )
            }
        }
    }
}

@Composable
private fun QuickReleaseFromRunDialog(
    appViewModel: AppStateViewModel,
    repo: GitHubRepo,
    run: WorkflowRun,
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current

    var tagName by remember(run.id) { mutableStateOf("v1.0.${(run.id % 1000).coerceAtLeast(1)}") }
    var releaseTitle by remember(run.id) { mutableStateOf("${run.name ?: "Android Build"} #${run.id}") }
    var releaseNotes by remember(run.id) {
        mutableStateOf(
            "Build otomatis dari GitHub Actions Run #${run.id}\n" +
                "Branch: ${run.headBranch ?: repo.defaultBranch}\n" +
                "Lampiran APK diekstrak otomatis dari artifak build."
        )
    }
    var isPrerelease by remember { mutableStateOf(false) }
    var isPublishing by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf("") }
    var progressPercent by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.NewReleases, contentDescription = null, tint = Color(0xFF16A34A))
                Text("Jadikan GitHub Release", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.dark)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ThinHighlightText(
                    text = "Artifak ZIP dari Run #${run.id} pada ${repo.fullName} akan otomatis diperiksa, diekstrak .apk-nya di memori sementara, lalu diunggah ke GitHub Releases.",
                    color = palette.textMuted
                )

                OutlinedTextField(
                    value = tagName,
                    onValueChange = { tagName = it },
                    label = { Text("Tag Version (misal v1.0.5)") },
                    singleLine = true,
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth().testTag("quick_release_tag_input")
                )

                OutlinedTextField(
                    value = releaseTitle,
                    onValueChange = { releaseTitle = it },
                    label = { Text("Judul Release") },
                    singleLine = true,
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth().testTag("quick_release_title_input")
                )

                OutlinedTextField(
                    value = releaseNotes,
                    onValueChange = { releaseNotes = it },
                    label = { Text("Catatan Rilis / Changelog") },
                    minLines = 3,
                    maxLines = 5,
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Tandai sebagai Pre-release", fontSize = 12.sp, color = palette.dark)
                    Switch(checked = isPrerelease, onCheckedChange = { isPrerelease = it }, enabled = !isPublishing)
                }

                if (isPublishing) {
                    InlineLinearProgressBar(
                        stageLabel = progressLabel.ifBlank { "Memproses release..." },
                        percent = progressPercent
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (tagName.isBlank()) {
                        toastController.showError("Tag version tidak boleh kosong!")
                        return@Button
                    }
                    isPublishing = true
                    progressLabel = "Memulai proses release..."
                    progressPercent = 4
                    appViewModel.publishRunAsRelease(
                        run = run,
                        tagName = tagName,
                        releaseTitle = releaseTitle,
                        releaseNotes = releaseNotes,
                        prerelease = isPrerelease,
                        onProgress = { progressLabel = it },
                        onProgressPercent = { msg, pct ->
                            progressLabel = msg
                            progressPercent = pct
                        },
                        onError = { err ->
                            isPublishing = false
                            toastController.showError(err)
                        },
                        onSuccess = { rel, apkCount ->
                            isPublishing = false
                            onDismiss()
                            val apkNote = if (apkCount > 0) " + $apkCount file .apk dilampirkan!" else " (tanpa lampiran APK)."
                            toastController.showSuccess("Release ${rel.tagName} berhasil dipublikasikan$apkNote")
                        }
                    )
                },
                enabled = !isPublishing && tagName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                modifier = Modifier.testTag("publish_quick_release_btn")
            ) {
                Text(if (isPublishing) "Publikasi ($progressPercent%)..." else "Publikasikan Release")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = { if (!isPublishing) onDismiss() }, enabled = !isPublishing) {
                Text("Batal")
            }
        },
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        containerColor = palette.cardBg
    )
}

@Composable
private fun CiCdRunDetailDialog(
    appViewModel: AppStateViewModel,
    owner: String,
    repoName: String,
    run: WorkflowRun,
    onOpenRunLatest: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toastController = LocalToastController.current
    val state by appViewModel.cicdState.collectAsState()

    var detailTab by remember { mutableIntStateOf(0) } // 0: Jobs & Steps, 1: Error Logs, 2: Artifacts & Files
    var onlyErrorsFilter by remember { mutableStateOf(false) }
    var logSearchQuery by remember { mutableStateOf("") }
    var previewTextFile by remember { mutableStateOf<Pair<ExtractedArtifactFile, String>?>(null) }
    var pendingSafFile by remember { mutableStateOf<Pair<String, File>?>(null) } // (displayName, localFile)
    var pendingSafExtractedMeta by remember { mutableStateOf<ExtractedArtifactFile?>(null) }

    val safDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val filePair = pendingSafFile
        val extractedMeta = pendingSafExtractedMeta
        pendingSafFile = null
        pendingSafExtractedMeta = null
        if (uri != null && filePair != null) {
            val (displayName, srcFile) = filePair
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            FileInputStream(srcFile).use { inp -> inp.copyTo(out) }
                        }
                    }
                    if (extractedMeta != null) {
                        appViewModel.registerExtractedArtifactInDownloads(
                            repoFullName = "$owner/$repoName",
                            file = extractedMeta,
                            runId = run.id
                        )
                    }
                    toastController.showSuccess("$displayName berhasil disimpan ke penyimpanan HP!")
                } catch (e: Exception) {
                    toastController.showError("Gagal menyimpan berkas: ${e.localizedMessage}")
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.90f)
                .testTag("cicd_run_detail_dialog"),
            shape = RoundedCornerShape(tokens.cardCornerRadius + 4.dp),
            color = palette.cream,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = run.name ?: "Build Run #${run.id}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = palette.dark,
                            maxLines = 1
                        )
                        val dur = computeIsoDuration(run.createdAt, run.updatedAt, run.status != "completed")
                        ThinHighlightText(
                            text = "Run #${run.id} · ${run.headBranch ?: "main"} · Durasi: $dur · Jobs: ${state.jobs.size}",
                            color = palette.textMuted
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup", tint = palette.dark)
                    }
                }

                // Quick Run Control Bar (Cancel / Re-run / Run Latest Commit)
                val isRunActive = run.status == "queued" || run.status == "in_progress" || run.status == "waiting" || run.status == "pending"
                val isCancellingThis = state.cancellingRunId == run.id
                val isRerunningThis = state.rerunningRunId == run.id
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRunActive) {
                        OutlinedButton(
                            onClick = {
                                appViewModel.cancelCiCdRun(
                                    runId = run.id,
                                    onError = { toastController.showError(it) },
                                    onSuccess = { toastController.showSuccess("Workflow run #${run.id} dibatalkan!") }
                                )
                            },
                            enabled = !isCancellingThis,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp).testTag("detail_cancel_run_btn")
                        ) {
                            Icon(
                                imageVector = if (isCancellingThis) Icons.Default.HourglassBottom else Icons.Default.StopCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isCancellingThis) "Membatalkan..." else "Cancel Workflow",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                appViewModel.rerunCiCdRun(
                                    runId = run.id,
                                    onError = { toastController.showError(it) },
                                    onSuccess = { toastController.showSuccess("Re-run run #${run.id} dimulai!") }
                                )
                            },
                            enabled = !isRerunningThis,
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp).testTag("detail_rerun_run_btn")
                        ) {
                            Icon(
                                imageVector = if (isRerunningThis) Icons.Default.HourglassBottom else Icons.Default.Replay,
                                contentDescription = null,
                                tint = palette.rose,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isRerunningThis) "Memicu..." else "Re-run (Commit Sama)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.dark
                            )
                        }
                    }

                    Button(
                        onClick = onOpenRunLatest,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp).testTag("detail_run_latest_btn")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Run Commit Terbaru", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    CopyAndOpenUrlButtons(
                        url = GitHubLinkBuilder.workflowRunUrl("$owner/$repoName", run.id, run.htmlUrl),
                        label = "URL Workflow Run #${run.id}",
                        copyText = "Salin Link Run",
                        openText = "Buka Browser",
                        copyTestTag = "detail_copy_run_url_btn",
                        openTestTag = "detail_open_run_url_btn"
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Tabs inside Run Detail
                TabRow(
                    selectedTabIndex = detailTab,
                    containerColor = palette.cardBg,
                    contentColor = palette.dark
                ) {
                    Tab(
                        selected = detailTab == 0,
                        onClick = { detailTab = 0 },
                        text = { Text("Jobs (${state.jobs.size})", fontSize = 11.sp) }
                    )
                    Tab(
                        selected = detailTab == 1,
                        onClick = { detailTab = 1 },
                        text = { Text("Error Logs", fontSize = 11.sp) }
                    )
                    Tab(
                        selected = detailTab == 2,
                        onClick = { detailTab = 2 },
                        text = { Text("Artifacts (${state.artifacts.size})", fontSize = 11.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OperationProgressCard(
                    progress = state.operationProgress,
                    modifier = Modifier.padding(bottom = 8.dp),
                    testTagName = "cicd_detail_operation_progress_card"
                )

                when (detailTab) {
                    0 -> {
                        if (state.isLoadingJobs) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                InlineLinearProgressBar(
                                    stageLabel = state.operationProgress.stageLabel.ifBlank { "Mengambil daftar jobs & steps..." },
                                    percent = state.operationProgress.percent.takeIf { it > 0 } ?: 45,
                                    detailText = state.operationProgress.detailText
                                )
                            }
                        } else if (state.jobs.isEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                ThinHighlightText("Tidak ada rincian job ditemukan untuk run #${run.id}.", color = palette.textMuted)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(state.jobs, key = { it.id }) { job ->
                                    Surface(
                                        shape = RoundedCornerShape(tokens.cardCornerRadius),
                                        color = palette.cardBg,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(job.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.dark)
                                                    val jDur = computeIsoDuration(job.startedAt, job.completedAt, job.status != "completed")
                                                    ThinHighlightText(
                                                        text = "${job.conclusion ?: job.status ?: "running"} · $jDur · ${job.steps.size} steps",
                                                        color = palette.textMuted
                                                    )
                                                }
                                                Button(
                                                    onClick = {
                                                        appViewModel.loadCiCdJobLog(job.id) { toastController.showError(it) }
                                                        detailTab = 1
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.height(34.dp)
                                                ) {
                                                    Text("Lihat Log", fontSize = 10.sp)
                                                }
                                            }
                                            if (job.steps.isNotEmpty()) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                HorizontalDivider(color = palette.border)
                                                Spacer(modifier = Modifier.height(6.dp))
                                                job.steps.forEach { step ->
                                                    val stepFail = step.conclusion == "failure"
                                                    val stepOk = step.conclusion == "success"
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = when {
                                                                stepOk -> Icons.Default.CheckCircle
                                                                stepFail -> Icons.Default.Error
                                                                else -> Icons.Default.Schedule
                                                            },
                                                            contentDescription = null,
                                                            tint = when {
                                                                stepOk -> Color(0xFF16A34A)
                                                                stepFail -> Color(0xFFDC2626)
                                                                else -> Color(0xFFD97706)
                                                            },
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = "${step.number}. ${step.name}",
                                                            fontSize = 11.sp,
                                                            color = if (stepFail) Color(0xFFDC2626) else palette.dark,
                                                            fontWeight = if (stepFail) FontWeight.Bold else FontWeight.Normal,
                                                            modifier = Modifier.weight(1f)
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

                    1 -> {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = logSearchQuery,
                                    onValueChange = { logSearchQuery = it },
                                    placeholder = { Text("Cari di log job...", fontSize = 11.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = onlyErrorsFilter,
                                    onClick = { onlyErrorsFilter = !onlyErrorsFilter },
                                    label = { Text("Error Saja", fontSize = 10.sp) }
                                )
                                IconButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Gradle Job Logs", state.rawJobLog))
                                    toastController.showSuccess("Log job disalin ke clipboard!")
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Salin Log", tint = palette.dark)
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            val displayText = remember(state.rawJobLog, onlyErrorsFilter, logSearchQuery) {
                                var lines = state.rawJobLog.lines()
                                if (onlyErrorsFilter) {
                                    lines = lines.filter { isGradleErrorLine(it) }
                                }
                                if (logSearchQuery.isNotBlank()) {
                                    lines = lines.filter { it.contains(logSearchQuery, ignoreCase = true) }
                                }
                                lines.joinToString("\n").ifBlank {
                                    if (onlyErrorsFilter) "Tidak ditemukan baris error Gradle pada log ini."
                                    else "Belum ada log yang dimuat."
                                }
                            }

                            val highlighted = remember(displayText) { highlightGradleLogLines(displayText) }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .background(Color(0xFF14181F), RoundedCornerShape(tokens.smallCornerRadius))
                                    .padding(12.dp)
                            ) {
                                if (state.isLoadingJobLog) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        InlineLinearProgressBar(
                                            stageLabel = state.operationProgress.stageLabel.ifBlank { "Mengunduh log job..." },
                                            percent = state.operationProgress.percent.takeIf { it > 0 } ?: 50,
                                            detailText = state.operationProgress.detailText
                                        )
                                    }
                                } else {
                                    Text(
                                        text = highlighted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .horizontalScroll(rememberScrollState())
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        // Dual-Mode Artifacts: "Unduh & Ekstrak (Unzip)" vs "Unduh ZIP (Utuh)"
                        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text("Daftar Artifacts (${state.artifacts.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.dark)
                            ThinHighlightText(
                                text = "Pilih ekstrak langsung ke folder Download/ HP atau simpan arsip .zip utuh tanpa diekstrak.",
                                color = palette.textMuted
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            if (state.artifacts.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(tokens.cardCornerRadius),
                                    color = palette.cardBg,
                                    border = BorderStroke(1.dp, palette.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Tidak ada artifact pada run #${run.id} ($owner/$repoName).",
                                        fontSize = 12.sp,
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            } else {
                                state.artifacts.forEach { art ->
                                    val isExtracting = state.activeArtifactId == art.id
                                    val isDownloadingRaw = state.activeRawZipArtifactId == art.id
                                    val anyBusy = state.activeArtifactId != null || state.activeRawZipArtifactId != null
                                    Surface(
                                        shape = RoundedCornerShape(tokens.cardCornerRadius),
                                        color = palette.cardBg,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp)
                                            .testTag("cicd_artifact_card_${art.id}")
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.FolderZip, null, tint = palette.rose, modifier = Modifier.size(22.dp))
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(art.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.dark)
                                                    ThinHighlightText(
                                                        text = "${ZipExtractor.formatSize(art.sizeInBytes)} · " +
                                                            if (art.expired) "Kadaluarsa" else "Siap diunduh",
                                                        color = palette.textMuted
                                                    )
                                                }
                                                ThinHighlightBadge(
                                                    text = if (art.expired) "Expired" else "ZIP",
                                                    badgeColor = if (art.expired) Color(0xFFDC2626) else palette.rose
                                                )
                                            }

                                            Spacer(modifier = Modifier.height(10.dp))

                                            // Side-by-side Dual-Mode Action Buttons
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Button(
                                                    onClick = {
                                                        toastController.showProgress("Mengunduh & mengekstrak ${art.name}...", 4)
                                                        appViewModel.extractCiCdArtifactToCache(
                                                            artifact = art,
                                                            saveExtractedToPublicDownloads = true,
                                                            onProgress = { s, p, d ->
                                                                toastController.showProgress(s, p, d)
                                                            },
                                                            onError = { toastController.showError(it) },
                                                            onSuccess = { files, savedPubCount ->
                                                                val msg = if (savedPubCount > 0) {
                                                                    "${art.name} diekstrak (${files.size} berkas) & disimpan ke Download/ HP!"
                                                                } else {
                                                                    "${art.name} diekstrak (${files.size} berkas) & masuk tab Downloads!"
                                                                }
                                                                toastController.showSuccess(msg)
                                                            }
                                                        )
                                                    },
                                                    enabled = !art.expired && !anyBusy,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = palette.dark,
                                                        contentColor = palette.cream
                                                    ),
                                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(38.dp)
                                                        .testTag("artifact_unzip_btn_${art.id}")
                                                ) {
                                                    if (isExtracting) {
                                                        Text("Ekstrak ${state.operationProgress.percent}%", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                                    } else {
                                                        Icon(Icons.Default.Unarchive, contentDescription = null, modifier = Modifier.size(14.dp))
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text("Unduh & Ekstrak (Unzip)", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                                    }
                                                }

                                                OutlinedButton(
                                                    onClick = {
                                                        toastController.showProgress("Mengunduh ${art.name}.zip utuh...", 4)
                                                        appViewModel.downloadRawCiCdArtifactZip(
                                                            artifact = art,
                                                            onProgress = { s, p, d ->
                                                                toastController.showProgress(s, p, d)
                                                            },
                                                            onError = { toastController.showError(it) },
                                                            onSuccess = { rec, savedPublic ->
                                                                if (savedPublic) {
                                                                    toastController.showSuccess("${rec.fileName} (utuh) tersimpan di Download/ HP & tab Downloads!")
                                                                } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                                                                    pendingSafExtractedMeta = null
                                                                    pendingSafFile = rec.fileName to File(rec.localPath)
                                                                    safDocumentLauncher.launch(rec.fileName)
                                                                } else {
                                                                    toastController.showSuccess("${rec.fileName} tersimpan di tab Downloads!")
                                                                }
                                                            }
                                                        )
                                                    },
                                                    enabled = !art.expired && !anyBusy,
                                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(38.dp)
                                                        .testTag("artifact_raw_zip_btn_${art.id}")
                                                ) {
                                                    if (isDownloadingRaw) {
                                                        Text("Unduh ${state.operationProgress.percent}%", fontSize = 10.sp, color = palette.rose, maxLines = 1, softWrap = false)
                                                    } else {
                                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.dark)
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text("Unduh ZIP (Utuh)", fontSize = 10.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))
                                            val artBrowserUrl = GitHubLinkBuilder.artifactBrowserUrl("$owner/$repoName", run.id, art.id)
                                            CopyAndOpenUrlButtons(
                                                url = artBrowserUrl,
                                                label = "URL Unduh Artifact ${art.name}",
                                                copyText = "Salin Link Artifact",
                                                openText = "Unduh di Browser",
                                                copyTestTag = "artifact_copy_url_btn_${art.id}",
                                                openTestTag = "artifact_open_url_btn_${art.id}"
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.extractedArtifactFiles.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = palette.border)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Hasil Ekstraksi: ${state.extractedFromArtifactName ?: "Artifact"} (${state.extractedArtifactFiles.size} file)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = palette.dark
                                )
                                ThinHighlightText(
                                    text = "Klik .apk untuk simpan ke folder Download/ HP; klik .log/.txt untuk baca isi.",
                                    color = palette.textMuted
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                state.extractedArtifactFiles.forEach { fileItem ->
                                    Surface(
                                        onClick = {
                                            when {
                                                fileItem.isApk -> {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                        scope.launch {
                                                            PublicDownloadsHelper.saveFileToPublicDownloads(
                                                                context = context,
                                                                sourceFile = File(fileItem.localCachePath),
                                                                fileName = fileItem.name,
                                                                mimeType = "application/vnd.android.package-archive"
                                                            ).fold(
                                                                onSuccess = {
                                                                    appViewModel.registerExtractedArtifactInDownloads(
                                                                        repoFullName = "$owner/$repoName",
                                                                        file = fileItem,
                                                                        runId = run.id
                                                                    )
                                                                    toastController.showSuccess("APK ${fileItem.name} disimpan ke Download/ HP & tab Downloads!")
                                                                },
                                                                onFailure = { err ->
                                                                    toastController.showError("Gagal simpan APK: ${err.localizedMessage}")
                                                                }
                                                            )
                                                        }
                                                    } else {
                                                        pendingSafExtractedMeta = fileItem
                                                        pendingSafFile = fileItem.name to File(fileItem.localCachePath)
                                                        safDocumentLauncher.launch(fileItem.name)
                                                    }
                                                }
                                                fileItem.isTextLike -> {
                                                    scope.launch {
                                                        val txt = withContext(Dispatchers.IO) {
                                                            val f = File(fileItem.localCachePath)
                                                            if (f.exists()) f.readText() else ""
                                                        }
                                                        previewTextFile = fileItem to txt
                                                    }
                                                }
                                                else -> {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                        scope.launch {
                                                            PublicDownloadsHelper.saveFileToPublicDownloads(
                                                                context = context,
                                                                sourceFile = File(fileItem.localCachePath),
                                                                fileName = fileItem.name
                                                            ).fold(
                                                                onSuccess = { path ->
                                                                    toastController.showSuccess("Disimpan ke $path")
                                                                },
                                                                onFailure = { err ->
                                                                    toastController.showError(err.localizedMessage ?: "Gagal menyimpan berkas")
                                                                }
                                                            )
                                                        }
                                                    } else {
                                                        pendingSafExtractedMeta = fileItem
                                                        pendingSafFile = fileItem.name to File(fileItem.localCachePath)
                                                        safDocumentLauncher.launch(fileItem.name)
                                                    }
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        color = palette.palePink.copy(alpha = 0.45f),
                                        border = BorderStroke(0.5.dp, palette.border),
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = when {
                                                    fileItem.isApk -> Icons.Default.Android
                                                    fileItem.isTextLike -> Icons.Default.Description
                                                    else -> Icons.Default.InsertDriveFile
                                                },
                                                contentDescription = null,
                                                tint = if (fileItem.isApk) Color(0xFF16A34A) else palette.dark,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(fileItem.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                                                ThinHighlightText("${fileItem.relativePath} · ${ZipExtractor.formatSize(fileItem.sizeBytes)}", color = palette.textMuted)
                                            }
                                            ThinHighlightBadge(
                                                text = when {
                                                    fileItem.isApk -> "Simpan APK"
                                                    fileItem.isTextLike -> "Baca Log"
                                                    else -> "Simpan"
                                                },
                                                badgeColor = if (fileItem.isApk) Color(0xFF16A34A) else palette.rose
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

    // Extracted Log / Text Reader Dialog with Gradle Error Highlights + Copy
    if (previewTextFile != null) {
        val (fileMeta, contentText) = previewTextFile!!
        AlertDialog(
            onDismissRequest = { previewTextFile = null },
            title = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(fileMeta.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = palette.dark, modifier = Modifier.weight(1f), maxLines = 1)
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText(fileMeta.name, contentText))
                        toastController.showSuccess("Isi ${fileMeta.name} disalin!")
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Salin Teks", tint = palette.dark)
                    }
                }
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 380.dp)
                        .background(Color(0xFF14181F), RoundedCornerShape(tokens.smallCornerRadius))
                        .padding(10.dp)
                ) {
                    Text(
                        text = remember(contentText) { highlightGradleLogLines(contentText) },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { previewTextFile = null },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream)
                ) {
                    Text("Tutup")
                }
            },
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            containerColor = palette.cardBg
        )
    }
}

private fun isGradleErrorLine(line: String): Boolean {
    return line.contains("FAILURE:", ignoreCase = true) ||
        line.contains("Execution failed", ignoreCase = true) ||
        line.contains("Exception", ignoreCase = false) ||
        line.contains("e: ", ignoreCase = false) ||
        line.contains("ERROR:", ignoreCase = true) ||
        line.contains("* What went wrong:", ignoreCase = true)
}

private fun highlightGradleLogLines(raw: String): AnnotatedString {
    return buildAnnotatedString {
        val lines = raw.split("\n")
        lines.forEachIndexed { idx, line ->
            when {
                line.contains("FAILURE:", true) || line.contains("Execution failed", true) || line.contains("* What went wrong:", true) -> {
                    withStyle(SpanStyle(color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)) {
                        append(line)
                    }
                }
                line.contains("e: ") || line.contains("Exception") || line.contains("ERROR:", true) -> {
                    withStyle(SpanStyle(color = Color(0xFFFBBF24), fontWeight = FontWeight.SemiBold)) {
                        append(line)
                    }
                }
                line.contains("BUILD SUCCESSFUL", true) -> {
                    withStyle(SpanStyle(color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold)) {
                        append(line)
                    }
                }
                else -> {
                    withStyle(SpanStyle(color = Color(0xFFF3F4F6))) {
                        append(line)
                    }
                }
            }
            if (idx < lines.size - 1) append("\n")
        }
    }
}

private fun computeIsoDuration(startIso: String?, endIso: String?, isActive: Boolean): String {
    if (isActive) return "Berjalan..."
    if (startIso.isNullOrBlank() || endIso.isNullOrBlank()) return "-"
    return try {
        val s = Instant.parse(startIso)
        val e = Instant.parse(endIso)
        val secs = Duration.between(s, e).seconds.coerceAtLeast(0)
        val mins = secs / 60
        val rem = secs % 60
        if (mins > 0) "${mins}m ${rem}s" else "${rem}s"
    } catch (_: Exception) {
        "-"
    }
}
