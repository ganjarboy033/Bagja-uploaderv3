package com.example.xiyu.viewmodel

import android.app.Application
import android.os.Build
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.*
import com.example.xiyu.data.model.*
import com.example.xiyu.data.repository.GitHubRepository
import com.example.xiyu.ui.components.OperationProgressState
import com.example.xiyu.ui.components.ProgressMath
import com.example.xiyu.util.FolderSizeSummary
import com.example.xiyu.util.PublicDownloadsHelper
import com.example.xiyu.util.RepoTreeUtils
import com.example.xiyu.util.UploadGarbageFilter
import com.example.xiyu.worker.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class ExplorerUiState(
    val repos: List<GitHubRepo> = emptyList(),
    val selectedRepo: GitHubRepo? = null,
    val selectedBranch: String = "main",
    val branches: List<GitHubBranch> = emptyList(),
    val currentPath: String = "",
    val folderCache: Map<String, List<RepoContentItem>> = emptyMap(),
    val branchTreeCache: Map<String, List<GitTreeNode>> = emptyMap(),
    val folderSizesCache: Map<String, Map<String, FolderSizeSummary>> = emptyMap(),
    val isLoading: Boolean = false,
    val isLoadingTreeIndex: Boolean = false,
    val operationProgress: OperationProgressState = OperationProgressState(),
    val hasLoadedRepos: Boolean = false
) {
    val activeCacheKey: String
        get() {
            val repoName = selectedRepo?.fullName ?: return ""
            return "$repoName@$selectedBranch:$currentPath"
        }

    val activeBranchKey: String
        get() {
            val repoName = selectedRepo?.fullName ?: return ""
            return "$repoName@$selectedBranch"
        }

    val currentContents: List<RepoContentItem>
        get() = folderCache[activeCacheKey] ?: emptyList()

    val currentTreeNodes: List<GitTreeNode>
        get() = branchTreeCache[activeBranchKey] ?: emptyList()

    val currentFolderSizes: Map<String, FolderSizeSummary>
        get() = folderSizesCache[activeBranchKey] ?: emptyMap()
}

data class UploaderUiState(
    val sourceModeName: String = "ARCHIVE",
    val archiveMode: UploadArchiveMode = UploadArchiveMode.ATOMIC_EXTRACT,
    val entries: List<FileEntry> = emptyList(),
    val archiveName: String? = null,
    val selectedFolderName: String? = null,
    val includeParentFolderInPath: Boolean = false,
    val totalStagedBytes: Long = 0L,
    val searchFilter: String = "",
    val isFilesExpanded: Boolean = true,
    val repoMode: String = "new",
    val repoName: String = "",
    val repoDescription: String = "",
    val isPrivate: Boolean = true,
    val branchName: String = "main",
    val commitMessage: String = "Initial commit via kruzenlab-uploader ⚡",
    val selectedExistingRepo: GitHubRepo? = null,
    val existingRepos: List<GitHubRepo> = emptyList(),
    val readmeChoice: String = "starter",
    val licenseChoice: String = "MIT",
    val gitignoreChoice: String = "Node",
    val removeGitFolders: Boolean = false,
    val splitParts: List<SplitBatchPart> = emptyList(),
    val assignedPartByPath: Map<String, Int> = emptyMap(),
    val isUploading: Boolean = false,
    val stageText: String = "",
    val progressPercent: Int = 0,
    val activeBatchWorkId: String? = null,
    val lastSuccessResult: CommitResult? = null
)

data class WorkflowsUiState(
    val repos: List<GitHubRepo> = emptyList(),
    val selectedRepo: GitHubRepo? = null,
    val selectedBranch: String = "main",
    val selectedTab: Int = 0, // 0: Releases, 1: Actions CI/CD, 2: Branches, 3: Secrets
    val releases: List<GitHubRelease> = emptyList(),
    val workflowRuns: List<WorkflowRun> = emptyList(),
    val branches: List<GitHubBranch> = emptyList(),
    val secrets: List<RepoSecretItem> = emptyList(),
    val isLoading: Boolean = false,
    val isAutoPolling: Boolean = false,
    val operationProgress: OperationProgressState = OperationProgressState(),
    val hasInitialized: Boolean = false
)

data class CiCdMonitorUiState(
    val repos: List<GitHubRepo> = emptyList(),
    val selectedRepo: GitHubRepo? = null,
    val runs: List<WorkflowRun> = emptyList(),
    val isLoadingRuns: Boolean = false,
    val isAutoPolling: Boolean = false,
    val hasInitialized: Boolean = false,
    val selectedRun: WorkflowRun? = null,
    val jobs: List<WorkflowJob> = emptyList(),
    val selectedJobId: Long? = null,
    val rawJobLog: String = "",
    val isLoadingJobs: Boolean = false,
    val isLoadingJobLog: Boolean = false,
    val artifacts: List<WorkflowArtifact> = emptyList(),
    val activeArtifactId: Long? = null,
    val activeRawZipArtifactId: Long? = null,
    val extractedArtifactFiles: List<ExtractedArtifactFile> = emptyList(),
    val extractedFromArtifactName: String? = null,
    val cancellingRunId: Long? = null,
    val rerunningRunId: Long? = null,
    val operationProgress: OperationProgressState = OperationProgressState()
)

data class DashboardUiState(
    val repos: List<GitHubRepo> = emptyList(),
    val isLoading: Boolean = false,
    val operationProgress: OperationProgressState = OperationProgressState(),
    val hasInitialized: Boolean = false
)

data class RepoSyncSummary(
    val totalCount: Int = 0,
    val newRepoNames: List<String> = emptyList(),
    val previousCount: Int = 0
) {
    fun buildToastMessage(defaultPrefix: String = "Daftar repositori diperbarui"): String {
        return if (newRepoNames.isNotEmpty()) {
            val preview = newRepoNames.take(3).joinToString(", ")
            val extra = if (newRepoNames.size > 3) " +${newRepoNames.size - 3} lainnya" else ""
            "✨ ${newRepoNames.size} repo baru terdeteksi: $preview$extra"
        } else {
            "$defaultPrefix ($totalCount repo, belum ada repo baru)"
        }
    }
}

class AppStateViewModel(application: Application) : AndroidViewModel(application) {

    val repository = GitHubRepository(application.applicationContext)
    private val workManager = WorkManager.getInstance(application.applicationContext)

    private val _dashboardState = MutableStateFlow(DashboardUiState())
    val dashboardState: StateFlow<DashboardUiState> = _dashboardState.asStateFlow()

    private val _explorerState = MutableStateFlow(ExplorerUiState())
    val explorerState: StateFlow<ExplorerUiState> = _explorerState.asStateFlow()

    private val _uploaderState = MutableStateFlow(UploaderUiState())
    val uploaderState: StateFlow<UploaderUiState> = _uploaderState.asStateFlow()

    private val _workflowsState = MutableStateFlow(WorkflowsUiState())
    val workflowsState: StateFlow<WorkflowsUiState> = _workflowsState.asStateFlow()

    private val _cicdState = MutableStateFlow(CiCdMonitorUiState())
    val cicdState: StateFlow<CiCdMonitorUiState> = _cicdState.asStateFlow()

    private val _isRefreshingRepos = MutableStateFlow(false)
    val isRefreshingRepos: StateFlow<Boolean> = _isRefreshingRepos.asStateFlow()

    val downloads: StateFlow<List<DownloadRecord>> = repository.dbHelper.downloads
    val repoUpstreams: StateFlow<List<RepoUpstreamEntity>> = repository.dbHelper.repoUpstreams

    private var pollingJob: Job? = null
    private var cicdPollingJob: Job? = null

    init {
        // Sync staged files from shared SQLite Single Source of Truth
        viewModelScope.launch {
            repository.dbHelper.stagedFiles.collect { dbEntries ->
                _uploaderState.update { st ->
                    if (st.entries == dbEntries) {
                        st
                    } else {
                        val validPaths = dbEntries.associateBy { it.path }
                        val nextMap = st.assignedPartByPath.filterKeys { validPaths[it]?.isSelected == true }
                        st.copy(
                            entries = dbEntries,
                            totalStagedBytes = dbEntries.sumOf { it.size },
                            assignedPartByPath = nextMap
                        )
                    }
                }
            }
        }

        // Automatically clear explorer cache & reload workspace whenever account/login/logout/demo switches
        viewModelScope.launch {
            repository.authRevision.drop(1).collect {
                _explorerState.value = ExplorerUiState()
                _dashboardState.value = DashboardUiState()
                _workflowsState.value = WorkflowsUiState()
                _cicdState.value = CiCdMonitorUiState()
                _uploaderState.update { it.copy(existingRepos = emptyList(), selectedExistingRepo = null) }
                refreshExplorerRepos(resetPath = true)
            }
        }
    }

    fun reloadStagedFilesFromDb() {
        repository.dbHelper.refreshStagedFilesSynchronously()
    }

    // Dashboard Manual Refresh (Zero auto-reset on tab revisit)
    fun ensureDashboardInitialized() {
        if (!_dashboardState.value.hasInitialized) {
            refreshDashboard()
        }
    }

    fun refreshDashboard(onError: (String) -> Unit = {}, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _dashboardState.update {
                it.copy(
                    isLoading = true,
                    operationProgress = OperationProgressState(true, "Memuat repositori GitHub...", 25)
                )
            }
            repository.getRepositories().fold(
                onSuccess = { list ->
                    _dashboardState.update {
                        it.copy(
                            operationProgress = OperationProgressState(true, "Menghitung metrik & rate limit...", 78)
                        )
                    }
                    repository.fetchRateLimit()
                    _dashboardState.update {
                        it.copy(
                            repos = list,
                            isLoading = false,
                            operationProgress = OperationProgressState(),
                            hasInitialized = true
                        )
                    }
                    onSuccess()
                },
                onFailure = { err ->
                    _dashboardState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal memuat repositori")
                }
            )
        }
    }

    private fun collectKnownRepoFullNames(): Set<String> {
        val known = LinkedHashSet<String>()
        _dashboardState.value.repos.forEach { known.add(it.fullName) }
        _explorerState.value.repos.forEach { known.add(it.fullName) }
        _uploaderState.value.existingRepos.forEach { known.add(it.fullName) }
        _workflowsState.value.repos.forEach { known.add(it.fullName) }
        _cicdState.value.repos.forEach { known.add(it.fullName) }
        return known
    }

    fun rescanAllRepositories(
        onProgress: (String, Int) -> Unit = { _, _ -> },
        onDone: (String?) -> Unit = {}
    ) {
        rescanAllRepositoriesWithSummary(onProgress = onProgress) { _, err ->
            onDone(err)
        }
    }

    fun rescanAllRepositoriesWithSummary(
        onProgress: (String, Int) -> Unit = { _, _ -> },
        onDone: (RepoSyncSummary?, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val previousFullNames = collectKnownRepoFullNames()
            val initMsg = "Memindai ulang repositori GitHub..."
            _isRefreshingRepos.value = true
            _dashboardState.update {
                it.copy(isLoading = true, operationProgress = OperationProgressState(true, initMsg, 20))
            }
            onProgress(initMsg, 20)
            repository.getRepositories().fold(
                onSuccess = { list ->
                    val newRepos = if (previousFullNames.isNotEmpty()) {
                        list.filter { it.fullName !in previousFullNames }.map { it.fullName }
                    } else {
                        emptyList()
                    }
                    val summary = RepoSyncSummary(
                        totalCount = list.size,
                        newRepoNames = newRepos,
                        previousCount = previousFullNames.size
                    )
                    val syncMsg = "Menyinkronkan ${list.size} repositori ke seluruh tab..."
                    _dashboardState.update {
                        it.copy(
                            repos = list,
                            operationProgress = OperationProgressState(true, syncMsg, 68, "${list.size} repositori"),
                            hasInitialized = true
                        )
                    }
                    onProgress(syncMsg, 68)
                    _explorerState.update { st ->
                        val kept = st.selectedRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        st.copy(
                            repos = list,
                            selectedRepo = kept,
                            selectedBranch = kept?.defaultBranch ?: st.selectedBranch,
                            hasLoadedRepos = true
                        )
                    }
                    _uploaderState.update { st ->
                        val kept = st.selectedExistingRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        val updatedParts = st.splitParts.map { part ->
                            val keptPartRepo = part.selectedExistingRepo?.let { s -> list.find { it.fullName == s.fullName } } ?: kept
                            part.copy(selectedExistingRepo = keptPartRepo)
                        }
                        st.copy(existingRepos = list, selectedExistingRepo = kept, splitParts = updatedParts)
                    }
                    _workflowsState.update { st ->
                        val kept = st.selectedRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        st.copy(
                            repos = list,
                            selectedRepo = kept,
                            selectedBranch = kept?.defaultBranch ?: st.selectedBranch,
                            hasInitialized = true
                        )
                    }
                    _cicdState.update { st ->
                        val kept = st.selectedRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        st.copy(repos = list, selectedRepo = kept, hasInitialized = true)
                    }
                    onProgress("Memeriksa rate limit API...", 88)
                    repository.fetchRateLimit()
                    onProgress("Sinkronisasi selesai!", 100)
                    _dashboardState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    _isRefreshingRepos.value = false
                    onDone(summary, null)
                },
                onFailure = { err ->
                    _dashboardState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    _isRefreshingRepos.value = false
                    onDone(null, err.localizedMessage ?: "Gagal memindai ulang repositori")
                }
            )
        }
    }

    // Explorer State & Cache (Zero-Reset Directory Path)
    fun ensureExplorerInitialized() {
        if (!_explorerState.value.hasLoadedRepos) {
            refreshExplorerRepos(resetPath = false)
        }
    }

    fun updateExplorerOperationProgress(state: OperationProgressState) {
        _explorerState.update { it.copy(operationProgress = state) }
    }

    fun refreshExplorerRepos(resetPath: Boolean = false, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch {
            _explorerState.update {
                it.copy(
                    isLoading = true,
                    operationProgress = OperationProgressState(true, "Memuat repositori Explorer...", 22)
                )
            }
            repository.getRepositories().fold(
                onSuccess = { list ->
                    val currentSelected = _explorerState.value.selectedRepo
                    val targetRepo = if (currentSelected != null && list.any { it.fullName == currentSelected.fullName }) {
                        list.first { it.fullName == currentSelected.fullName }
                    } else {
                        list.firstOrNull()
                    }
                    val targetBranch = if (currentSelected?.fullName == targetRepo?.fullName && !resetPath) {
                        _explorerState.value.selectedBranch
                    } else {
                        targetRepo?.defaultBranch ?: "main"
                    }
                    val targetPath = if (resetPath || currentSelected?.fullName != targetRepo?.fullName) "" else _explorerState.value.currentPath

                    _explorerState.update {
                        it.copy(
                            repos = list,
                            selectedRepo = targetRepo,
                            selectedBranch = targetBranch,
                            currentPath = targetPath,
                            hasLoadedRepos = true,
                            isLoading = false,
                            operationProgress = if (targetRepo != null) {
                                OperationProgressState(true, "Membuka ${targetRepo.name}...", 55)
                            } else {
                                OperationProgressState()
                            }
                        )
                    }
                    if (targetRepo != null) {
                        loadExplorerBranches(targetRepo)
                        fetchExplorerDirectory(targetRepo, targetBranch, targetPath, forceNetwork = true, onDone = onDone)
                    } else {
                        onDone(null)
                    }
                },
                onFailure = { err ->
                    _explorerState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    onDone(err.localizedMessage)
                }
            )
        }
    }

    fun resetExplorerWorkspace(onDone: (String?) -> Unit = {}) {
        _explorerState.value = ExplorerUiState(isLoading = true)
        refreshExplorerRepos(resetPath = true, onDone = onDone)
    }

    fun selectExplorerRepo(repo: GitHubRepo) {
        _explorerState.update {
            it.copy(
                selectedRepo = repo,
                selectedBranch = repo.defaultBranch,
                branches = emptyList(),
                currentPath = ""
            )
        }
        loadExplorerBranches(repo)
        openExplorerPath("")
    }

    fun selectExplorerBranch(branch: String, onDone: (String?) -> Unit = {}) {
        val repo = _explorerState.value.selectedRepo ?: return
        _explorerState.update {
            it.copy(selectedBranch = branch, currentPath = "")
        }
        if (_workflowsState.value.selectedRepo?.fullName == repo.fullName) {
            _workflowsState.update { it.copy(selectedBranch = branch) }
        }
        fetchExplorerDirectory(repo, branch, "", forceNetwork = true, onDone = onDone)
    }

    private fun loadExplorerBranches(repo: GitHubRepo) {
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            repository.getBranches(owner, repo.name).onSuccess { list ->
                _explorerState.update { st ->
                    if (st.selectedRepo?.fullName == repo.fullName) {
                        st.copy(branches = list)
                    } else {
                        st
                    }
                }
            }
        }
    }

    fun loadExplorerTreeIndex(repo: GitHubRepo, branch: String, forceRefresh: Boolean = false) {
        val branchKey = "${repo.fullName}@$branch"
        if (!forceRefresh && _explorerState.value.branchTreeCache.containsKey(branchKey)) return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _explorerState.update { it.copy(isLoadingTreeIndex = true) }
            repository.getBranchGitTreeRecursive(owner, repo.name, branch).fold(
                onSuccess = { nodes ->
                    val folderSizes = withContext(Dispatchers.Default) {
                        RepoTreeUtils.computeFolderSizes(nodes)
                    }
                    _explorerState.update { st ->
                        val nextTrees = st.branchTreeCache.toMutableMap()
                        val nextSizes = st.folderSizesCache.toMutableMap()
                        nextTrees[branchKey] = nodes
                        nextSizes[branchKey] = folderSizes
                        st.copy(
                            branchTreeCache = nextTrees,
                            folderSizesCache = nextSizes,
                            isLoadingTreeIndex = false
                        )
                    }
                },
                onFailure = {
                    _explorerState.update { it.copy(isLoadingTreeIndex = false) }
                }
            )
        }
    }

    fun downloadExplorerSourceZip(
        onProgress: (String, Int, String?) -> Unit = { _, _, _ -> },
        onError: (String) -> Unit,
        onSuccess: (DownloadRecord, Boolean) -> Unit
    ) {
        val st = _explorerState.value
        val repo = st.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        val branch = st.selectedBranch.ifBlank { repo.defaultBranch }
        val ctx = getApplication<Application>().applicationContext
        viewModelScope.launch {
            _explorerState.update {
                it.copy(operationProgress = OperationProgressState(true, "Menyiapkan Source ZIP...", 5))
            }
            repository.downloadSourceZipToDownloads(
                owner = owner,
                repo = repo.name,
                branch = branch,
                onProgress = { stage, pct, detail ->
                    _explorerState.update {
                        it.copy(operationProgress = OperationProgressState(true, stage, pct, detail))
                    }
                    onProgress(stage, pct, detail)
                }
            ).fold(
                onSuccess = { rec ->
                    var savedPublic = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        savedPublic = PublicDownloadsHelper.saveFileToPublicDownloads(
                            context = ctx,
                            sourceFile = File(rec.localPath),
                            fileName = rec.fileName,
                            mimeType = "application/zip"
                        ).isSuccess
                    }
                    _explorerState.update { it.copy(operationProgress = OperationProgressState()) }
                    onSuccess(rec, savedPublic)
                },
                onFailure = { err ->
                    _explorerState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(err.localizedMessage ?: "Gagal mengunduh Source ZIP")
                }
            )
        }
    }

    fun downloadExplorerFolderAsZip(
        folderPath: String,
        onProgress: (String, Int, String?) -> Unit = { _, _, _ -> },
        onError: (String) -> Unit,
        onSuccess: (DownloadRecord, Boolean) -> Unit
    ) {
        val st = _explorerState.value
        val repo = st.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        val branch = st.selectedBranch.ifBlank { repo.defaultBranch }
        val cachedTree = st.currentTreeNodes.takeIf { it.isNotEmpty() }
        val ctx = getApplication<Application>().applicationContext

        viewModelScope.launch {
            _explorerState.update {
                it.copy(
                    operationProgress = OperationProgressState(
                        isActive = true,
                        stageLabel = "Mengemas folder $folderPath...",
                        percent = 4
                    )
                )
            }
            repository.downloadFolderAsZipToDownloads(
                owner = owner,
                repo = repo.name,
                branch = branch,
                folderPath = folderPath,
                cachedTreeNodes = cachedTree,
                onProgress = { stage, pct, detail ->
                    _explorerState.update {
                        it.copy(operationProgress = OperationProgressState(true, stage, pct, detail))
                    }
                    onProgress(stage, pct, detail)
                }
            ).fold(
                onSuccess = { rec ->
                    var savedPublic = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        savedPublic = PublicDownloadsHelper.saveFileToPublicDownloads(
                            context = ctx,
                            sourceFile = File(rec.localPath),
                            fileName = rec.fileName,
                            mimeType = "application/zip"
                        ).isSuccess
                    }
                    _explorerState.update { it.copy(operationProgress = OperationProgressState()) }
                    onSuccess(rec, savedPublic)
                },
                onFailure = { err ->
                    _explorerState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(err.localizedMessage ?: "Gagal mengunduh folder sebagai ZIP")
                }
            )
        }
    }

    fun saveExplorerFileToDownloads(
        fileName: String,
        bytes: ByteArray,
        onError: (String) -> Unit,
        onSuccess: (DownloadRecord) -> Unit
    ) {
        val repoFullName = _explorerState.value.selectedRepo?.fullName ?: "local/repo"
        viewModelScope.launch {
            _explorerState.update {
                it.copy(operationProgress = OperationProgressState(true, "Menyimpan $fileName...", 55))
            }
            repository.saveFileBytesToInternalDownloads(repoFullName, fileName, bytes).fold(
                onSuccess = {
                    _explorerState.update { st -> st.copy(operationProgress = OperationProgressState()) }
                    onSuccess(it)
                },
                onFailure = {
                    _explorerState.update { st -> st.copy(operationProgress = OperationProgressState()) }
                    onError(it.localizedMessage ?: "Gagal menyimpan berkas")
                }
            )
        }
    }

    fun openExplorerPath(path: String, forceNetwork: Boolean = false, onDone: (String?) -> Unit = {}) {
        val st = _explorerState.value
        val repo = st.selectedRepo ?: return
        val cacheKey = "${repo.fullName}@${st.selectedBranch}:$path"
        _explorerState.update { it.copy(currentPath = path) }

        if (!forceNetwork && st.folderCache.containsKey(cacheKey)) {
            loadExplorerTreeIndex(repo, st.selectedBranch, forceRefresh = false)
            onDone(null)
            return
        }
        fetchExplorerDirectory(repo, st.selectedBranch, path, forceNetwork = true, onDone = onDone)
    }

    fun refreshCurrentExplorerFolder(forceTreeRefresh: Boolean = true, onDone: (String?) -> Unit = {}) {
        val st = _explorerState.value
        val repo = st.selectedRepo ?: return
        loadExplorerBranches(repo)
        fetchExplorerDirectory(repo, st.selectedBranch, st.currentPath, forceNetwork = true, forceTreeRefresh = forceTreeRefresh, onDone = onDone)
    }

    private fun fetchExplorerDirectory(
        repo: GitHubRepo,
        branch: String,
        path: String,
        forceNetwork: Boolean,
        forceTreeRefresh: Boolean = forceNetwork,
        onDone: (String?) -> Unit
    ) {
        val cacheKey = "${repo.fullName}@$branch:$path"
        if (!forceNetwork && _explorerState.value.folderCache.containsKey(cacheKey)) {
            loadExplorerTreeIndex(repo, branch, forceRefresh = false)
            onDone(null)
            return
        }
        viewModelScope.launch {
            _explorerState.update {
                it.copy(
                    isLoading = true,
                    operationProgress = OperationProgressState(true, "Memuat isi ${path.ifBlank { "root" }}...", 35)
                )
            }
            val owner = repo.fullName.substringBefore('/')
            loadExplorerTreeIndex(repo, branch, forceRefresh = forceTreeRefresh)
            repository.getContents(owner, repo.name, path, branch).fold(
                onSuccess = { items ->
                    val sorted = items.sortedWith(compareBy({ it.type != "dir" }, { it.name.lowercase() }))
                    _explorerState.update { state ->
                        val updatedCache = state.folderCache.toMutableMap()
                        updatedCache[cacheKey] = sorted
                        state.copy(
                            folderCache = updatedCache,
                            isLoading = false,
                            operationProgress = OperationProgressState()
                        )
                    }
                    onDone(null)
                },
                onFailure = { err ->
                    _explorerState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    onDone(err.localizedMessage ?: "Gagal memuat folder")
                }
            )
        }
    }

    // Uploader Persistent Staging & WorkManager Execution
    fun updateUploader(transform: (UploaderUiState) -> UploaderUiState) {
        var entriesChanged = false
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { prev ->
            val next = transform(prev)
            if (next.entries != prev.entries) {
                entriesChanged = true
                latestEntries = next.entries
                next.copy(totalStagedBytes = next.entries.sumOf { it.size })
            } else {
                next
            }
        }
        if (entriesChanged) {
            repository.dbHelper.replaceAllStagedFiles(latestEntries)
        }
    }

    fun updateStagedFileBytes(path: String, updatedBytes: ByteArray) {
        repository.dbHelper.updateStagedFileContent(path, updatedBytes)
    }

    fun setAllStagedSelected(selected: Boolean) {
        val updated = _uploaderState.value.entries.map { it.copy(isSelected = selected) }
        repository.dbHelper.replaceAllStagedFiles(updated)
    }

    fun deleteStagedPath(path: String) {
        val current = _uploaderState.value.entries
        val target = current.firstOrNull { it.path == path }
        if (target?.localStagingPath != null && current.count { it.localStagingPath == target.localStagingPath } == 1) {
            runCatching { File(target.localStagingPath).delete() }
        }
        val nextList = current.filterNot { it.path == path }
        repository.dbHelper.replaceAllStagedFiles(nextList)
    }

    fun renameStagedPath(oldPath: String, nextPath: String) {
        val current = _uploaderState.value.entries
        val nextList = current.map {
            if (it.path == oldPath) it.copy(path = nextPath, rawRelativePath = nextPath) else it
        }
        val nextModified = repository.dbHelper.modifiedStagedPaths.value.map {
            if (it == oldPath) nextPath else it
        }.toSet() + nextPath
        repository.dbHelper.replaceAllStagedFiles(nextList, nextModified)
    }

    fun copyOrMoveStagedPath(source: FileEntry, destFolder: String, isCopy: Boolean): String {
        val folder = destFolder.trim().trim('/')
        val fileName = source.path.substringAfterLast('/')
        val nextPath = if (folder.isBlank()) fileName else "$folder/$fileName"
        val current = _uploaderState.value.entries
        val newItem = if (isCopy && !source.localStagingPath.isNullOrBlank() && File(source.localStagingPath).exists()) {
            // Give copied file an independent local file so edits don't mutate the original
            val copyDir = File(getApplication<Application>().filesDir, "kruzen_staging_workspace").apply { if (!exists()) mkdirs() }
            val copyFile = File(copyDir, "${UUID.randomUUID()}_$fileName")
            runCatching { File(source.localStagingPath).copyTo(copyFile, overwrite = true) }
            source.copy(path = nextPath, rawRelativePath = nextPath, localStagingPath = copyFile.absolutePath)
        } else {
            source.copy(path = nextPath, rawRelativePath = nextPath)
        }
        val nextList = if (isCopy) {
            current.filterNot { it.path == nextPath } + newItem
        } else {
            current.filterNot { it.path == source.path || it.path == nextPath } + newItem
        }
        val nextModified = (repository.dbHelper.modifiedStagedPaths.value - (if (isCopy) emptySet() else setOf(source.path))) + nextPath
        repository.dbHelper.replaceAllStagedFiles(nextList, nextModified)
        return nextPath
    }

    fun toggleIncludeParentFolder(includeParent: Boolean) {
        var nextEntriesToSave: List<FileEntry>? = null
        _uploaderState.update { st ->
            val folderName = st.selectedFolderName
            if (folderName.isNullOrBlank()) {
                st.copy(includeParentFolderInPath = includeParent)
            } else {
                val updated = st.entries.map { entry ->
                    if (entry.localStagingPath != null) {
                        val nextPath = if (includeParent) {
                            "$folderName/${entry.rawRelativePath}"
                        } else {
                            entry.rawRelativePath
                        }
                        entry.copy(path = nextPath)
                    } else {
                        entry
                    }
                }
                nextEntriesToSave = updated
                st.copy(includeParentFolderInPath = includeParent, entries = updated)
            }
        }
        nextEntriesToSave?.let { repository.dbHelper.replaceAllStagedFiles(it) }
    }

    fun applyStagedEntriesMerge(
        incoming: List<FileEntry>,
        replaceConflicts: Boolean,
        archiveName: String? = null,
        folderName: String? = null,
        sourceModeName: String? = null,
        markAsModified: Boolean = false
    ): Pair<Int, Int> {
        var addedCount = 0
        var replacedCount = 0
        var mergedResult: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val map = linkedMapOf<String, FileEntry>()
            st.entries.forEach { map[it.path] = it }

            incoming.forEach { newItem ->
                val existing = map[newItem.path]
                if (existing == null) {
                    map[newItem.path] = newItem
                    addedCount++
                } else if (replaceConflicts) {
                    map[newItem.path] = newItem
                    replacedCount++
                }
            }
            val mergedList = map.values.toList()
            mergedResult = mergedList
            st.copy(
                entries = mergedList,
                totalStagedBytes = mergedList.sumOf { it.size },
                archiveName = archiveName ?: st.archiveName,
                selectedFolderName = folderName ?: st.selectedFolderName,
                sourceModeName = sourceModeName ?: st.sourceModeName,
                lastSuccessResult = null
            )
        }
        val nextMod = if (markAsModified) {
            repository.dbHelper.modifiedStagedPaths.value + incoming.map { it.path }
        } else {
            repository.dbHelper.modifiedStagedPaths.value
        }
        repository.dbHelper.replaceAllStagedFiles(mergedResult, nextMod)
        return addedCount to replacedCount
    }

    fun toggleStagedEntrySelection(path: String, selected: Boolean) {
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val updated = st.entries.map {
                if (it.path == path) it.copy(isSelected = selected) else it
            }
            latestEntries = updated
            val nextMap = st.assignedPartByPath.toMutableMap()
            if (st.splitParts.isNotEmpty()) {
                if (selected && !nextMap.containsKey(path)) {
                    nextMap[path] = st.splitParts.first().partIndex
                } else if (!selected) {
                    nextMap.remove(path)
                }
            }
            st.copy(entries = updated, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
    }

    fun toggleStagedFolderSelection(folderPrefix: String, selected: Boolean) {
        val normalizedPrefix = if (folderPrefix.isEmpty()) "" else folderPrefix.trim().trimEnd('/') + "/"
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val nextMap = st.assignedPartByPath.toMutableMap()
            val updated = st.entries.map { entry ->
                val clean = entry.path.replace("\\", "/").trimStart('/')
                val matches = if (normalizedPrefix.isEmpty()) {
                    !clean.contains('/')
                } else {
                    clean.startsWith(normalizedPrefix, ignoreCase = false)
                }
                if (matches) {
                    if (st.splitParts.isNotEmpty()) {
                        if (selected && !nextMap.containsKey(entry.path)) {
                            nextMap[entry.path] = st.splitParts.first().partIndex
                        } else if (!selected) {
                            nextMap.remove(entry.path)
                        }
                    }
                    entry.copy(isSelected = selected)
                } else entry
            }
            latestEntries = updated
            st.copy(entries = updated, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
    }

    fun removeSelectedStagedEntries(): Int {
        var removed = 0
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val toKeep = mutableListOf<FileEntry>()
            val nextMap = st.assignedPartByPath.toMutableMap()
            st.entries.forEach { entry ->
                if (entry.isSelected) {
                    removed++
                    nextMap.remove(entry.path)
                    entry.localStagingPath?.let { path ->
                        runCatching { File(path).delete() }
                    }
                } else {
                    toKeep.add(entry)
                }
            }
            latestEntries = toKeep
            st.copy(
                entries = toKeep,
                assignedPartByPath = nextMap,
                totalStagedBytes = toKeep.sumOf { it.size }
            )
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
        return removed
    }

    fun clearAllStagedEntries() {
        _uploaderState.update { st ->
            st.entries.forEach { entry ->
                entry.localStagingPath?.let { path -> runCatching { File(path).delete() } }
            }
            repository.resetIntakeStagingDir()
            st.copy(
                entries = emptyList(),
                assignedPartByPath = emptyMap(),
                archiveName = null,
                selectedFolderName = null,
                totalStagedBytes = 0L,
                lastSuccessResult = null
            )
        }
        repository.dbHelper.clearStagedWorkspaceFiles()
    }

    fun scanStagedGarbage(): BuildGarbageScanResult = UploadGarbageFilter.scanEntries(_uploaderState.value.entries)

    fun uncheckGarbagePaths(garbagePaths: Set<String>): Int {
        if (garbagePaths.isEmpty()) return 0
        var count = 0
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val nextMap = st.assignedPartByPath.toMutableMap()
            val updated = st.entries.map { entry ->
                if (entry.path in garbagePaths && entry.isSelected) {
                    count++
                    nextMap.remove(entry.path)
                    entry.copy(isSelected = false)
                } else {
                    entry
                }
            }
            latestEntries = updated
            st.copy(entries = updated, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
        return count
    }

    fun addSplitPart() {
        _uploaderState.update { st ->
            if (st.splitParts.isEmpty()) {
                val baseName = st.repoName.ifBlank {
                    st.selectedExistingRepo?.name ?: "project-batch"
                }
                val part1 = SplitBatchPart(
                    partIndex = 1,
                    repoMode = st.repoMode,
                    repoName = st.repoName.ifBlank { "$baseName-part1" },
                    repoDescription = st.repoDescription,
                    isPrivate = st.isPrivate,
                    selectedExistingRepo = st.selectedExistingRepo,
                    branchName = st.branchName.ifBlank { "main" },
                    commitMessage = st.commitMessage.ifBlank { "Bagian 1 via kruzenlab-uploader ⚡" }
                )
                val part2 = SplitBatchPart(
                    partIndex = 2,
                    repoMode = st.repoMode,
                    repoName = if (st.repoMode == "new") "${baseName}-part2" else "",
                    repoDescription = st.repoDescription,
                    isPrivate = st.isPrivate,
                    selectedExistingRepo = st.selectedExistingRepo,
                    branchName = st.branchName.ifBlank { "main" },
                    commitMessage = "Bagian 2 via kruzenlab-uploader ⚡"
                )
                val nextMap = mutableMapOf<String, Int>()
                st.entries.filter { it.isSelected }.forEach { nextMap[it.path] = 1 }
                st.copy(splitParts = listOf(part1, part2), assignedPartByPath = nextMap)
            } else {
                val nextIndex = (st.splitParts.maxOfOrNull { it.partIndex } ?: 1) + 1
                val first = st.splitParts.first()
                val nextPart = SplitBatchPart(
                    partIndex = nextIndex,
                    repoMode = first.repoMode,
                    repoName = if (first.repoMode == "new") "${first.repoName.removeSuffix("-part1")}-part$nextIndex" else "",
                    repoDescription = first.repoDescription,
                    isPrivate = first.isPrivate,
                    selectedExistingRepo = first.selectedExistingRepo,
                    branchName = first.branchName,
                    commitMessage = "Bagian $nextIndex via kruzenlab-uploader ⚡"
                )
                st.copy(splitParts = st.splitParts + nextPart)
            }
        }
    }

    fun removeSplitPart(partIndex: Int) {
        if (partIndex <= 1) return
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val remaining = st.splitParts.filterNot { it.partIndex == partIndex }
            if (remaining.size <= 1) {
                val updatedEntries = st.entries.map { entry ->
                    if (st.assignedPartByPath[entry.path] == partIndex) entry.copy(isSelected = false) else entry
                }
                latestEntries = updatedEntries
                st.copy(splitParts = emptyList(), assignedPartByPath = emptyMap(), entries = updatedEntries)
            } else {
                val updatedEntries = st.entries.map { entry ->
                    if (st.assignedPartByPath[entry.path] == partIndex) entry.copy(isSelected = false) else entry
                }
                latestEntries = updatedEntries
                val nextMap = st.assignedPartByPath.filterValues { it != partIndex }
                st.copy(splitParts = remaining, assignedPartByPath = nextMap, entries = updatedEntries)
            }
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
    }

    fun updateSplitPart(partIndex: Int, transform: (SplitBatchPart) -> SplitBatchPart) {
        _uploaderState.update { st ->
            st.copy(
                splitParts = st.splitParts.map {
                    if (it.partIndex == partIndex) transform(it) else it
                }
            )
        }
    }

    fun assignEntryToPart(path: String, partIndex: Int, assign: Boolean) {
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val nextMap = st.assignedPartByPath.toMutableMap()
            if (assign) {
                nextMap[path] = partIndex
            } else if (nextMap[path] == partIndex) {
                nextMap.remove(path)
            }
            val updatedEntries = st.entries.map { entry ->
                if (entry.path == path) {
                    entry.copy(isSelected = nextMap.containsKey(path))
                } else {
                    entry
                }
            }
            latestEntries = updatedEntries
            st.copy(entries = updatedEntries, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
    }

    fun assignFolderToPart(folderPrefix: String, partIndex: Int, assign: Boolean) {
        val normalizedPrefix = if (folderPrefix.isEmpty()) "" else folderPrefix.trimEnd('/') + "/"
        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { st ->
            val nextMap = st.assignedPartByPath.toMutableMap()
            val updatedEntries = st.entries.map { entry ->
                val matches = if (normalizedPrefix.isEmpty()) {
                    !entry.path.contains('/')
                } else {
                    entry.path.startsWith(normalizedPrefix)
                }
                if (matches) {
                    if (assign) {
                        nextMap[entry.path] = partIndex
                    } else if (nextMap[entry.path] == partIndex) {
                        nextMap.remove(entry.path)
                    }
                    entry.copy(isSelected = nextMap.containsKey(entry.path))
                } else {
                    entry
                }
            }
            latestEntries = updatedEntries
            st.copy(entries = updatedEntries, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
    }

    fun autoSplitStagedFiles(): Map<Int, Int> {
        val st = _uploaderState.value
        val parts = st.splitParts
        if (parts.isEmpty()) return emptyMap()
        val eligible = st.entries.filter { it.isSelected || st.assignedPartByPath.containsKey(it.path) }
            .ifEmpty { st.entries }
        if (eligible.isEmpty()) return emptyMap()

        val sortedBySizeDesc = eligible.sortedByDescending { it.size }
        val partByteTotals = LongArray(parts.size)
        val partCounts = IntArray(parts.size)
        val nextMap = mutableMapOf<String, Int>()
        val partIndices = parts.map { it.partIndex }

        sortedBySizeDesc.forEach { entry ->
            var bestBucket = 0
            for (i in 1 until parts.size) {
                if (partByteTotals[i] < partByteTotals[bestBucket] ||
                    (partByteTotals[i] == partByteTotals[bestBucket] && partCounts[i] < partCounts[bestBucket])
                ) {
                    bestBucket = i
                }
            }
            partByteTotals[bestBucket] += entry.size
            partCounts[bestBucket] += 1
            nextMap[entry.path] = partIndices[bestBucket]
        }

        var latestEntries: List<FileEntry> = emptyList()
        _uploaderState.update { cur ->
            val updatedEntries = cur.entries.map { entry ->
                entry.copy(isSelected = nextMap.containsKey(entry.path))
            }
            latestEntries = updatedEntries
            cur.copy(entries = updatedEntries, assignedPartByPath = nextMap)
        }
        repository.dbHelper.replaceAllStagedFiles(latestEntries)
        return parts.mapIndexed { idx, part -> part.partIndex to partCounts[idx] }.toMap()
    }

    fun refreshUploaderRepos() {
        viewModelScope.launch {
            repository.getRepositories().onSuccess { list ->
                _uploaderState.update { st ->
                    val chosen = st.selectedExistingRepo?.let { prev -> list.find { it.fullName == prev.fullName } } ?: list.firstOrNull()
                    st.copy(existingRepos = list, selectedExistingRepo = chosen)
                }
            }
        }
    }

    fun enqueueBackgroundPush(
        owner: String,
        repoName: String,
        isNewRepo: Boolean,
        repoDescription: String,
        isPrivate: Boolean,
        branch: String,
        commitMessage: String,
        filesToPush: List<FileEntry>,
        onError: (String) -> Unit,
        onQueued: () -> Unit
    ) {
        viewModelScope.launch {
            _uploaderState.update {
                it.copy(isUploading = true, progressPercent = 5, stageText = "Menyiapkan antrean background...", lastSuccessResult = null)
            }
            try {
                if (isNewRepo) {
                    _uploaderState.update { it.copy(stageText = "Membuat repositori $repoName...") }
                    val createRes = repository.createRepository(repoName, repoDescription, isPrivate)
                    if (createRes.isFailure) {
                        val msg = createRes.exceptionOrNull()?.localizedMessage ?: "Gagal membuat repositori"
                        _uploaderState.update { it.copy(isUploading = false, stageText = "") }
                        onError(msg)
                        return@launch
                    }
                }

                val batchId = UUID.randomUUID().toString()
                val stagingDir = File(repository.getStagingDir(), batchId).apply { mkdirs() }
                val modeName = _uploaderState.value.archiveMode.name

                // Stage all binaries cleanly to disk off the Main thread (zero large Heap Strings)
                val queueItems = withContext(Dispatchers.IO) {
                    filesToPush.mapIndexed { idx, entry ->
                        val stageFile = File(stagingDir, "item_${idx}.bin")
                        val existingPath = entry.localStagingPath
                        if (!existingPath.isNullOrBlank() && File(existingPath).exists()) {
                            FileInputStream(File(existingPath)).use { fis ->
                                FileOutputStream(stageFile).use { fos ->
                                    fis.copyTo(fos, bufferSize = 16 * 1024)
                                }
                            }
                        } else {
                            val decodedBytes = try {
                                Base64.decode(entry.contentBase64, Base64.DEFAULT)
                            } catch (_: Exception) {
                                entry.contentBase64.toByteArray(Charsets.UTF_8)
                            }
                            stageFile.writeBytes(decodedBytes)
                        }

                        UploadQueueItem(
                            batchId = batchId,
                            owner = owner,
                            repo = repoName,
                            branch = branch.ifBlank { "main" },
                            commitMessage = commitMessage,
                            uploadMode = modeName,
                            filePath = entry.path,
                            localStagingPath = stageFile.absolutePath,
                            sizeBytes = stageFile.length(),
                            status = "PENDING"
                        )
                    }
                }

                repository.dbHelper.enqueueUploadBatch(queueItems)

                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = OneTimeWorkRequestBuilder<UploadWorker>()
                    .setInputData(workDataOf(UploadWorker.KEY_BATCH_ID to batchId))
                    .setConstraints(constraints)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()

                _uploaderState.update { it.copy(activeBatchWorkId = request.id.toString()) }
                workManager.enqueue(request)
                onQueued()

                // Observe WorkInfo status
                workManager.getWorkInfoByIdFlow(request.id).collect { info ->
                    if (info != null) {
                        val stage = info.progress.getString(UploadWorker.KEY_STAGE)
                        val pct = info.progress.getInt(UploadWorker.KEY_PROGRESS, -1)
                        if (!stage.isNullOrBlank() || pct >= 0) {
                            _uploaderState.update {
                                it.copy(
                                    stageText = stage ?: it.stageText,
                                    progressPercent = if (pct >= 0) pct else it.progressPercent
                                )
                            }
                        }

                        when (info.state) {
                            WorkInfo.State.SUCCEEDED -> {
                                val sha = info.outputData.getString(UploadWorker.KEY_COMMIT_SHA)
                                val fullName = info.outputData.getString(UploadWorker.KEY_FULL_NAME)
                                val count = info.outputData.getInt(UploadWorker.KEY_FILE_COUNT, filesToPush.size)
                                _uploaderState.update {
                                    it.copy(
                                        isUploading = false,
                                        progressPercent = 100,
                                        stageText = "Push selesai!",
                                        lastSuccessResult = CommitResult(
                                            success = true,
                                            commitSha = sha,
                                            fullName = fullName,
                                            fileCount = count
                                        )
                                    )
                                }
                                return@collect
                            }
                            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                                val errMsg = info.outputData.getString(UploadWorker.KEY_ERROR) ?: "Upload terhenti"
                                _uploaderState.update { it.copy(isUploading = false, stageText = errMsg) }
                                onError(errMsg)
                                return@collect
                            }
                            else -> {}
                        }
                    }
                }
            } catch (e: Exception) {
                _uploaderState.update { it.copy(isUploading = false) }
                onError(e.localizedMessage ?: "Gagal memulai upload")
            }
        }
    }

    fun enqueueSequentialSplitUpload(
        defaultOwner: String,
        onError: (String) -> Unit,
        onQueued: (Int) -> Unit
    ) {
        val snapshot = _uploaderState.value
        val parts = snapshot.splitParts
        if (parts.isEmpty()) {
            onError("Tambahkan minimal 2 bagian atau gunakan mode upload tunggal.")
            return
        }

        val entryByPath = snapshot.entries.associateBy { it.path }
        val nonEmptyParts = parts.mapNotNull { part ->
            val files = snapshot.assignedPartByPath.entries
                .filter { it.value == part.partIndex }
                .mapNotNull { entryByPath[it.key] }
            if (files.isEmpty()) null else part to files
        }
        if (nonEmptyParts.isEmpty()) {
            onError("Belum ada berkas yang ditetapkan ke Bagian 1, 2, dst.")
            return
        }

        viewModelScope.launch {
            _uploaderState.update {
                it.copy(
                    isUploading = true,
                    progressPercent = 3,
                    stageText = "Menyiapkan ${nonEmptyParts.size} antrean bagian berurutan...",
                    lastSuccessResult = null
                )
            }

            try {
                val partTotal = nonEmptyParts.size
                val createdNewRepos = mutableSetOf<String>()
                val workRequests = mutableListOf<OneTimeWorkRequest>()
                val modeName = snapshot.archiveMode.name
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                nonEmptyParts.forEachIndexed { idx, (part, files) ->
                    val targetOwner: String
                    val targetRepo: String
                    if (part.repoMode == "new") {
                        val cleanNew = part.repoName.trim().replace("\\s+".toRegex(), "-")
                        if (cleanNew.isBlank()) {
                            _uploaderState.update { it.copy(isUploading = false, stageText = "") }
                            onError("Nama repositori baru untuk Bagian ${part.partIndex} kosong.")
                            return@launch
                        }
                        targetOwner = defaultOwner
                        targetRepo = cleanNew
                        if (createdNewRepos.add("$targetOwner/$targetRepo")) {
                            _uploaderState.update { it.copy(stageText = "Membuat repo $targetRepo untuk Bagian ${part.partIndex}...") }
                            val createRes = repository.createRepository(targetRepo, part.repoDescription, part.isPrivate)
                            if (createRes.isFailure) {
                                val msg = createRes.exceptionOrNull()?.localizedMessage ?: "Gagal membuat repo $targetRepo"
                                _uploaderState.update { it.copy(isUploading = false, stageText = "") }
                                onError(msg)
                                return@launch
                            }
                        }
                    } else {
                        val sel = part.selectedExistingRepo ?: snapshot.selectedExistingRepo
                        if (sel == null) {
                            _uploaderState.update { it.copy(isUploading = false, stageText = "") }
                            onError("Pilih repositori tujuan untuk Bagian ${part.partIndex}.")
                            return@launch
                        }
                        targetOwner = sel.fullName.substringBefore('/')
                        targetRepo = sel.name
                    }

                    val batchId = UUID.randomUUID().toString()
                    val stagingDir = File(repository.getStagingDir(), batchId).apply { mkdirs() }
                    val branch = part.branchName.trim().ifBlank { "main" }
                    val commitMsg = part.commitMessage.trim().ifBlank { "Bagian ${idx + 1}/$partTotal via kruzenlab-uploader" }

                    val queueItems = withContext(Dispatchers.IO) {
                        files.mapIndexed { fIdx, entry ->
                            val stageFile = File(stagingDir, "item_${fIdx}.bin")
                            val existingPath = entry.localStagingPath
                            if (!existingPath.isNullOrBlank() && File(existingPath).exists()) {
                                FileInputStream(File(existingPath)).use { fis ->
                                    FileOutputStream(stageFile).use { fos ->
                                        fis.copyTo(fos, bufferSize = 16 * 1024)
                                    }
                                }
                            } else {
                                val decodedBytes = try {
                                    Base64.decode(entry.contentBase64, Base64.DEFAULT)
                                } catch (_: Exception) {
                                    entry.contentBase64.toByteArray(Charsets.UTF_8)
                                }
                                stageFile.writeBytes(decodedBytes)
                            }
                            UploadQueueItem(
                                batchId = batchId,
                                owner = targetOwner,
                                repo = targetRepo,
                                branch = branch,
                                commitMessage = commitMsg,
                                uploadMode = modeName,
                                filePath = entry.path,
                                localStagingPath = stageFile.absolutePath,
                                sizeBytes = stageFile.length(),
                                status = "PENDING"
                            )
                        }
                    }
                    repository.dbHelper.enqueueUploadBatch(queueItems)

                    val req = OneTimeWorkRequestBuilder<UploadWorker>()
                        .setInputData(
                            workDataOf(
                                UploadWorker.KEY_BATCH_ID to batchId,
                                UploadWorker.KEY_PART_INDEX to (idx + 1),
                                UploadWorker.KEY_PART_TOTAL to partTotal
                            )
                        )
                        .setConstraints(constraints)
                        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                        .build()
                    workRequests.add(req)
                }

                var continuation = workManager.beginUniqueWork(
                    "kruzenlab_split_upload",
                    ExistingWorkPolicy.REPLACE,
                    workRequests.first()
                )
                for (i in 1 until workRequests.size) {
                    continuation = continuation.then(workRequests[i])
                }
                continuation.enqueue()

                _uploaderState.update { it.copy(activeBatchWorkId = workRequests.first().id.toString()) }
                onQueued(partTotal)

                var totalUploadedFiles = 0
                var finalSha: String? = null
                var finalFullName: String? = null

                for ((partIdx, req) in workRequests.withIndex()) {
                    var partDone = false
                    var partError: String? = null
                    workManager.getWorkInfoByIdFlow(req.id).takeWhile { !partDone }.collect { info ->
                        if (info != null) {
                            val stage = info.progress.getString(UploadWorker.KEY_STAGE)
                            val rawPct = info.progress.getInt(UploadWorker.KEY_PROGRESS, -1)
                            val overallPct = if (rawPct >= 0) {
                                (((partIdx * 100) + rawPct) / workRequests.size).coerceIn(1, 99)
                            } else -1
                            if (!stage.isNullOrBlank() || overallPct >= 0) {
                                _uploaderState.update {
                                    it.copy(
                                        stageText = stage ?: it.stageText,
                                        progressPercent = if (overallPct >= 0) overallPct else it.progressPercent
                                    )
                                }
                            }
                            when (info.state) {
                                WorkInfo.State.SUCCEEDED -> {
                                    finalSha = info.outputData.getString(UploadWorker.KEY_COMMIT_SHA)
                                    finalFullName = info.outputData.getString(UploadWorker.KEY_FULL_NAME)
                                    totalUploadedFiles += info.outputData.getInt(UploadWorker.KEY_FILE_COUNT, 0)
                                    partDone = true
                                }
                                WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                                    partError = info.outputData.getString(UploadWorker.KEY_ERROR)
                                        ?: "Bagian ${partIdx + 1}/$partTotal terhenti"
                                    partDone = true
                                }
                                else -> {}
                            }
                        }
                    }
                    if (partError != null) {
                        _uploaderState.update { it.copy(isUploading = false, stageText = partError!!) }
                        onError(partError!!)
                        return@launch
                    }
                }

                _uploaderState.update {
                    it.copy(
                        isUploading = false,
                        progressPercent = 100,
                        stageText = "Semua $partTotal bagian selesai di-push berurutan!",
                        lastSuccessResult = CommitResult(
                            success = true,
                            commitSha = finalSha,
                            fullName = finalFullName,
                            fileCount = totalUploadedFiles
                        )
                    )
                }
                rescanAllRepositories()
            } catch (e: Exception) {
                _uploaderState.update { it.copy(isUploading = false) }
                onError(e.localizedMessage ?: "Gagal memulai Split Batch Upload")
            }
        }
    }

    // Workflows & Conditional Polling (only when queued or in_progress)
    fun ensureWorkflowsInitialized() {
        if (!_workflowsState.value.hasInitialized) {
            refreshWorkflowRepos()
        }
    }

    fun refreshWorkflowRepos(onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            _workflowsState.update {
                it.copy(
                    isLoading = true,
                    operationProgress = OperationProgressState(true, "Memuat repositori Workflows...", 28)
                )
            }
            repository.getRepositories().fold(
                onSuccess = { list ->
                    val prev = _workflowsState.value.selectedRepo
                    val target = prev?.let { p -> list.find { it.fullName == p.fullName } } ?: list.firstOrNull()
                    _workflowsState.update {
                        it.copy(
                            repos = list,
                            selectedRepo = target,
                            selectedBranch = target?.defaultBranch ?: "main",
                            hasInitialized = true,
                            isLoading = false,
                            operationProgress = OperationProgressState()
                        )
                    }
                    if (target != null) {
                        refreshActiveWorkflowTab()
                    }
                },
                onFailure = { err ->
                    _workflowsState.update {
                        it.copy(isLoading = false, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal memuat repositori")
                }
            )
        }
    }

    fun selectWorkflowTab(tabIndex: Int) {
        _workflowsState.update { it.copy(selectedTab = tabIndex) }
        val st = _workflowsState.value
        val needsInitial = when (tabIndex) {
            0 -> st.releases.isEmpty()
            1 -> st.workflowRuns.isEmpty()
            2 -> st.branches.isEmpty()
            3 -> st.secrets.isEmpty()
            else -> false
        }
        if (needsInitial) {
            refreshActiveWorkflowTab()
        }
    }

    fun selectWorkflowRepo(repo: GitHubRepo) {
        _workflowsState.update {
            it.copy(
                selectedRepo = repo,
                selectedBranch = repo.defaultBranch,
                releases = emptyList(),
                workflowRuns = emptyList(),
                branches = emptyList(),
                secrets = emptyList()
            )
        }
        refreshActiveWorkflowTab()
    }

    fun syncSelectedRepoToWorkflows(repo: GitHubRepo, tabIndex: Int = 3) {
        val current = _workflowsState.value.selectedRepo
        if (current?.fullName == repo.fullName) {
            selectWorkflowTab(tabIndex)
        } else {
            _workflowsState.update {
                it.copy(
                    selectedRepo = repo,
                    selectedBranch = repo.defaultBranch,
                    selectedTab = tabIndex,
                    releases = emptyList(),
                    workflowRuns = emptyList(),
                    branches = emptyList(),
                    secrets = emptyList(),
                    hasInitialized = true
                )
            }
            refreshActiveWorkflowTab()
        }
    }

    fun syncWorkflowBranchSelection(branchName: String) {
        val wfRepo = _workflowsState.value.selectedRepo
        _workflowsState.update { it.copy(selectedBranch = branchName) }
        if (wfRepo != null && _explorerState.value.selectedRepo?.fullName == wfRepo.fullName) {
            _explorerState.update { it.copy(selectedBranch = branchName, currentPath = "") }
            fetchExplorerDirectory(wfRepo, branchName, "", forceNetwork = true) {}
        }
    }

    fun setWorkflowDefaultBranch(
        branchName: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit
    ) {
        val repo = _workflowsState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _workflowsState.update {
                it.copy(operationProgress = OperationProgressState(true, "Mengubah default branch ke $branchName...", 35))
            }
            repository.setDefaultBranch(owner, repo.name, branchName).fold(
                onSuccess = {
                    val updatedRepo = repo.copy(defaultBranch = branchName)
                    _workflowsState.update { st ->
                        st.copy(
                            selectedRepo = updatedRepo,
                            selectedBranch = branchName,
                            repos = st.repos.map { if (it.fullName == updatedRepo.fullName) updatedRepo else it },
                            operationProgress = OperationProgressState()
                        )
                    }
                    if (_explorerState.value.selectedRepo?.fullName == updatedRepo.fullName) {
                        _explorerState.update { st ->
                            st.copy(
                                selectedRepo = updatedRepo,
                                repos = st.repos.map { if (it.fullName == updatedRepo.fullName) updatedRepo else it }
                            )
                        }
                    }
                    onSuccess()
                },
                onFailure = {
                    _workflowsState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(it.localizedMessage ?: "Gagal mengatur default branch")
                }
            )
        }
    }

    fun deleteWorkflowBranch(
        branchName: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit
    ) {
        val repo = _workflowsState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _workflowsState.update {
                it.copy(operationProgress = OperationProgressState(true, "Menghapus branch $branchName...", 45))
            }
            repository.deleteBranch(owner, repo.name, branchName).fold(
                onSuccess = {
                    _workflowsState.update { st ->
                        val nextBranches = st.branches.filterNot { it.name == branchName }
                        val nextActive = if (st.selectedBranch == branchName) repo.defaultBranch else st.selectedBranch
                        st.copy(
                            branches = nextBranches,
                            selectedBranch = nextActive,
                            operationProgress = OperationProgressState()
                        )
                    }
                    onSuccess()
                },
                onFailure = {
                    _workflowsState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(it.localizedMessage ?: "Gagal menghapus branch")
                }
            )
        }
    }

    fun refreshActiveWorkflowTab(onError: (String) -> Unit = {}, onSuccess: () -> Unit = {}) {
        val repo = _workflowsState.value.selectedRepo ?: return
        val tab = _workflowsState.value.selectedTab
        val owner = repo.fullName.substringBefore('/')
        val tabLabel = when (tab) {
            0 -> "Memuat daftar Releases..."
            1 -> "Memuat Workflow Runs..."
            2 -> "Memuat daftar Branches..."
            else -> "Memuat Actions Secrets..."
        }

        viewModelScope.launch {
            _workflowsState.update {
                it.copy(
                    isLoading = true,
                    operationProgress = OperationProgressState(true, tabLabel, 35)
                )
            }
            when (tab) {
                0 -> {
                    repository.getReleases(owner, repo.name).fold(
                        onSuccess = { list ->
                            _workflowsState.update {
                                it.copy(releases = list, isLoading = false, operationProgress = OperationProgressState())
                            }
                            onSuccess()
                        },
                        onFailure = { err ->
                            _workflowsState.update {
                                it.copy(isLoading = false, operationProgress = OperationProgressState())
                            }
                            onError(err.localizedMessage ?: "Gagal memuat releases")
                        }
                    )
                }
                1 -> {
                    repository.getWorkflowRuns(owner, repo.name).fold(
                        onSuccess = { runs ->
                            _workflowsState.update {
                                it.copy(workflowRuns = runs, isLoading = false, operationProgress = OperationProgressState())
                            }
                            evaluateWorkflowPolling(runs)
                            onSuccess()
                        },
                        onFailure = { err ->
                            _workflowsState.update {
                                it.copy(isLoading = false, operationProgress = OperationProgressState())
                            }
                            onError(err.localizedMessage ?: "Gagal memuat workflow runs")
                        }
                    )
                }
                2 -> {
                    repository.getBranches(owner, repo.name).fold(
                        onSuccess = { branchList ->
                            _workflowsState.update {
                                it.copy(branches = branchList, isLoading = false, operationProgress = OperationProgressState())
                            }
                            onSuccess()
                        },
                        onFailure = { err ->
                            _workflowsState.update {
                                it.copy(isLoading = false, operationProgress = OperationProgressState())
                            }
                            onError(err.localizedMessage ?: "Gagal memuat branches")
                        }
                    )
                }
                3 -> {
                    repository.getRepoSecrets(owner, repo.name).fold(
                        onSuccess = { secretList ->
                            _workflowsState.update {
                                it.copy(secrets = secretList, isLoading = false, operationProgress = OperationProgressState())
                            }
                            onSuccess()
                        },
                        onFailure = { err ->
                            _workflowsState.update {
                                it.copy(isLoading = false, operationProgress = OperationProgressState())
                            }
                            onError(err.localizedMessage ?: "Gagal memuat Actions Secrets")
                        }
                    )
                }
            }
        }
    }

    fun upsertWorkflowSecret(
        secretName: String,
        secretValue: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit
    ) {
        val repo = _workflowsState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _workflowsState.update {
                it.copy(operationProgress = OperationProgressState(true, "Mengenkripsi & menyimpan $secretName...", 45))
            }
            repository.upsertRepoSecret(owner, repo.name, secretName, secretValue).fold(
                onSuccess = {
                    _workflowsState.update { it.copy(operationProgress = OperationProgressState()) }
                    refreshActiveWorkflowTab()
                    onSuccess()
                },
                onFailure = { err ->
                    _workflowsState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(err.localizedMessage ?: "Gagal menyimpan secret")
                }
            )
        }
    }

    fun deleteWorkflowSecret(
        secretName: String,
        onError: (String) -> Unit,
        onSuccess: () -> Unit
    ) {
        val repo = _workflowsState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _workflowsState.update {
                it.copy(operationProgress = OperationProgressState(true, "Menghapus secret $secretName...", 45))
            }
            repository.deleteRepoSecret(owner, repo.name, secretName).fold(
                onSuccess = {
                    _workflowsState.update { st ->
                        st.copy(
                            secrets = st.secrets.filterNot { it.name.equals(secretName, ignoreCase = true) },
                            operationProgress = OperationProgressState()
                        )
                    }
                    onSuccess()
                },
                onFailure = { err ->
                    _workflowsState.update { it.copy(operationProgress = OperationProgressState()) }
                    onError(err.localizedMessage ?: "Gagal menghapus secret")
                }
            )
        }
    }

    private fun evaluateWorkflowPolling(runs: List<WorkflowRun>) {
        val hasActiveRun = runs.any { it.status == "queued" || it.status == "in_progress" }
        if (hasActiveRun && pollingJob == null) {
            _workflowsState.update { it.copy(isAutoPolling = true) }
            pollingJob = viewModelScope.launch {
                while (true) {
                    delay(5000)
                    val repo = _workflowsState.value.selectedRepo ?: break
                    val owner = repo.fullName.substringBefore('/')
                    val res = repository.getWorkflowRuns(owner, repo.name)
                    if (res.isSuccess) {
                        val updated = res.getOrThrow()
                        _workflowsState.update { it.copy(workflowRuns = updated) }
                        val stillRunning = updated.any { it.status == "queued" || it.status == "in_progress" }
                        if (!stillRunning) break
                    } else {
                        break
                    }
                }
                _workflowsState.update { it.copy(isAutoPolling = false) }
                pollingJob = null
            }
        } else if (!hasActiveRun) {
            pollingJob?.cancel()
            pollingJob = null
            _workflowsState.update { it.copy(isAutoPolling = false) }
        }
    }

    // CI/CD Monitor State & Actions
    fun ensureCiCdInitialized() {
        if (!_cicdState.value.hasInitialized) {
            refreshCiCdRepos()
        }
    }

    fun refreshCiCdRepos(onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            _cicdState.update {
                it.copy(
                    isLoadingRuns = true,
                    operationProgress = OperationProgressState(true, "Memuat repositori CI/CD...", 25)
                )
            }
            repository.getRepositories().fold(
                onSuccess = { list ->
                    val prev = _cicdState.value.selectedRepo
                    val target = prev?.let { p -> list.find { it.fullName == p.fullName } } ?: list.firstOrNull()
                    _cicdState.update {
                        it.copy(
                            repos = list,
                            selectedRepo = target,
                            hasInitialized = true,
                            isLoadingRuns = false,
                            operationProgress = OperationProgressState()
                        )
                    }
                    if (target != null) {
                        refreshCiCdRuns()
                    }
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(isLoadingRuns = false, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal memuat repositori")
                }
            )
        }
    }

    fun selectCiCdRepo(repo: GitHubRepo) {
        _cicdState.update {
            it.copy(
                selectedRepo = repo,
                runs = emptyList(),
                selectedRun = null,
                jobs = emptyList(),
                rawJobLog = "",
                artifacts = emptyList(),
                extractedArtifactFiles = emptyList()
            )
        }
        refreshCiCdRuns()
    }

    fun refreshCiCdAll(
        onProgress: (String, Int) -> Unit = { _, _ -> },
        onDone: (RepoSyncSummary?, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val previousFullNames = collectKnownRepoFullNames()
            _isRefreshingRepos.value = true
            _cicdState.update {
                it.copy(
                    isLoadingRuns = true,
                    operationProgress = OperationProgressState(true, "Menyegarkan daftar repositori...", 18)
                )
            }
            onProgress("Menyegarkan daftar repositori...", 18)

            repository.getRepositories().fold(
                onSuccess = { list ->
                    val newRepos = if (previousFullNames.isNotEmpty()) {
                        list.filter { it.fullName !in previousFullNames }.map { it.fullName }
                    } else {
                        emptyList()
                    }
                    val summary = RepoSyncSummary(
                        totalCount = list.size,
                        newRepoNames = newRepos,
                        previousCount = previousFullNames.size
                    )

                    val prevSelected = _cicdState.value.selectedRepo
                    val target = prevSelected?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()

                    // Sync repositories across all tabs simultaneously
                    _dashboardState.update {
                        it.copy(repos = list, hasInitialized = true)
                    }
                    _explorerState.update { st ->
                        val kept = st.selectedRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        st.copy(
                            repos = list,
                            selectedRepo = kept,
                            selectedBranch = kept?.defaultBranch ?: st.selectedBranch,
                            hasLoadedRepos = true
                        )
                    }
                    _uploaderState.update { st ->
                        val kept = st.selectedExistingRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        val updatedParts = st.splitParts.map { part ->
                            val keptPartRepo = part.selectedExistingRepo?.let { s -> list.find { it.fullName == s.fullName } } ?: kept
                            part.copy(selectedExistingRepo = keptPartRepo)
                        }
                        st.copy(existingRepos = list, selectedExistingRepo = kept, splitParts = updatedParts)
                    }
                    _workflowsState.update { st ->
                        val kept = st.selectedRepo?.let { sel -> list.find { it.fullName == sel.fullName } } ?: list.firstOrNull()
                        st.copy(
                            repos = list,
                            selectedRepo = kept,
                            selectedBranch = kept?.defaultBranch ?: st.selectedBranch,
                            hasInitialized = true
                        )
                    }
                    _cicdState.update {
                        it.copy(
                            repos = list,
                            selectedRepo = target,
                            hasInitialized = true,
                            operationProgress = OperationProgressState(true, "Memuat riwayat GitHub Actions...", 62, target?.fullName ?: "")
                        )
                    }
                    onProgress("Memuat riwayat GitHub Actions...", 62)

                    if (target != null) {
                        val owner = target.fullName.substringBefore('/')
                        repository.getWorkflowRuns(owner, target.name).fold(
                            onSuccess = { runs ->
                                _cicdState.update {
                                    it.copy(
                                        runs = runs,
                                        isLoadingRuns = false,
                                        operationProgress = OperationProgressState()
                                    )
                                }
                                evaluateCiCdPolling(runs)
                                _isRefreshingRepos.value = false
                                onProgress("Selesai!", 100)
                                onDone(summary, null)
                            },
                            onFailure = { err ->
                                _cicdState.update {
                                    it.copy(isLoadingRuns = false, operationProgress = OperationProgressState())
                                }
                                _isRefreshingRepos.value = false
                                onDone(summary, err.localizedMessage ?: "Gagal memuat riwayat CI/CD")
                            }
                        )
                    } else {
                        _cicdState.update {
                            it.copy(runs = emptyList(), isLoadingRuns = false, operationProgress = OperationProgressState())
                        }
                        _isRefreshingRepos.value = false
                        onProgress("Selesai!", 100)
                        onDone(summary, null)
                    }
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(isLoadingRuns = false, operationProgress = OperationProgressState())
                    }
                    _isRefreshingRepos.value = false
                    onDone(null, err.localizedMessage ?: "Gagal menyegarkan repositori CI/CD")
                }
            )
        }
    }

    fun refreshCiCdRuns(onError: (String) -> Unit = {}, onSuccess: () -> Unit = {}) {
        val repo = _cicdState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _cicdState.update {
                it.copy(
                    isLoadingRuns = true,
                    operationProgress = OperationProgressState(true, "Memuat riwayat GitHub Actions...", 38)
                )
            }
            repository.getWorkflowRuns(owner, repo.name).fold(
                onSuccess = { runs ->
                    _cicdState.update {
                        it.copy(runs = runs, isLoadingRuns = false, operationProgress = OperationProgressState())
                    }
                    evaluateCiCdPolling(runs)
                    onSuccess()
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(isLoadingRuns = false, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal memuat riwayat CI/CD")
                }
            )
        }
    }

    private fun evaluateCiCdPolling(runs: List<WorkflowRun>) {
        val hasActive = runs.any {
            it.status == "queued" || it.status == "in_progress" || it.status == "waiting" || it.status == "pending"
        }
        if (hasActive && cicdPollingJob == null) {
            _cicdState.update { it.copy(isAutoPolling = true) }
            cicdPollingJob = viewModelScope.launch {
                while (true) {
                    delay(5000)
                    val repo = _cicdState.value.selectedRepo ?: break
                    val owner = repo.fullName.substringBefore('/')
                    val res = repository.getWorkflowRuns(owner, repo.name)
                    if (res.isSuccess) {
                        val updated = res.getOrThrow()
                        _cicdState.update { it.copy(runs = updated) }
                        if (!updated.any {
                                it.status == "queued" || it.status == "in_progress" || it.status == "waiting" || it.status == "pending"
                            }) break
                    } else {
                        break
                    }
                }
                _cicdState.update { it.copy(isAutoPolling = false) }
                cicdPollingJob = null
            }
        } else if (!hasActive) {
            cicdPollingJob?.cancel()
            cicdPollingJob = null
            _cicdState.update { it.copy(isAutoPolling = false) }
        }
    }

    fun cancelCiCdRun(
        runId: Long,
        onError: (String) -> Unit = {},
        onSuccess: () -> Unit = {}
    ) {
        val repo = _cicdState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _cicdState.update { it.copy(cancellingRunId = runId) }
            repository.cancelWorkflowRun(owner, repo.name, runId).fold(
                onSuccess = {
                    _cicdState.update { st ->
                        val updatedRuns = st.runs.map { r ->
                            if (r.id == runId) r.copy(status = "completed", conclusion = "cancelled") else r
                        }
                        val updatedSelected = if (st.selectedRun?.id == runId) {
                            st.selectedRun.copy(status = "completed", conclusion = "cancelled")
                        } else st.selectedRun
                        st.copy(
                            runs = updatedRuns,
                            selectedRun = updatedSelected,
                            cancellingRunId = null
                        )
                    }
                    onSuccess()
                    delay(900)
                    refreshCiCdRuns()
                },
                onFailure = { err ->
                    _cicdState.update { it.copy(cancellingRunId = null) }
                    onError(err.localizedMessage ?: "Gagal membatalkan workflow run #$runId")
                }
            )
        }
    }

    fun rerunCiCdRun(
        runId: Long,
        onError: (String) -> Unit = {},
        onSuccess: () -> Unit = {}
    ) {
        val repo = _cicdState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _cicdState.update { it.copy(rerunningRunId = runId) }
            repository.rerunWorkflow(owner, repo.name, runId).fold(
                onSuccess = {
                    _cicdState.update { st ->
                        val updatedRuns = st.runs.map { r ->
                            if (r.id == runId) r.copy(status = "queued", conclusion = null) else r
                        }
                        val updatedSelected = if (st.selectedRun?.id == runId) {
                            st.selectedRun.copy(status = "queued", conclusion = null)
                        } else st.selectedRun
                        st.copy(
                            runs = updatedRuns,
                            selectedRun = updatedSelected,
                            rerunningRunId = null
                        )
                    }
                    onSuccess()
                    delay(1200)
                    refreshCiCdRuns()
                },
                onFailure = { err ->
                    _cicdState.update { it.copy(rerunningRunId = null) }
                    onError(err.localizedMessage ?: "Gagal re-run workflow #$runId")
                }
            )
        }
    }

    fun triggerWorkflowDispatchAndRefresh(
        owner: String,
        repoName: String,
        workflowFileNameOrPath: String,
        branch: String,
        onError: (String) -> Unit = {},
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.triggerWorkflowDispatch(
                owner = owner,
                repo = repoName,
                workflowIdOrFileName = workflowFileNameOrPath,
                ref = branch
            ).fold(
                onSuccess = {
                    onSuccess()
                    if (_cicdState.value.selectedRepo?.fullName == "$owner/$repoName") {
                        delay(1200)
                        refreshCiCdRuns()
                    }
                },
                onFailure = { err ->
                    onError(err.localizedMessage ?: "Gagal menjalankan workflow")
                }
            )
        }
    }

    fun openCiCdRunDetail(run: WorkflowRun) {
        val repo = _cicdState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        _cicdState.update {
            it.copy(
                selectedRun = run,
                jobs = emptyList(),
                selectedJobId = null,
                rawJobLog = "",
                artifacts = emptyList(),
                extractedArtifactFiles = emptyList(),
                extractedFromArtifactName = null,
                isLoadingJobs = true,
                operationProgress = OperationProgressState(true, "Memuat job & artifak Run #${run.id}...", 25)
            )
        }
        viewModelScope.launch {
            val jobsDeferred = async { repository.getWorkflowJobs(owner, repo.name, run.id) }
            val artDeferred = async { repository.getWorkflowArtifacts(owner, repo.name, run.id) }
            val jobsList = jobsDeferred.await().getOrDefault(emptyList())
            val artList = artDeferred.await().getOrDefault(emptyList())

            _cicdState.update {
                it.copy(
                    jobs = jobsList,
                    artifacts = artList,
                    isLoadingJobs = false,
                    operationProgress = OperationProgressState(true, "Memuat log job...", 65)
                )
            }

            // Auto-load logs of first failed job or first job
            val targetJob = jobsList.firstOrNull { it.conclusion == "failure" } ?: jobsList.firstOrNull()
            if (targetJob != null) {
                loadCiCdJobLog(targetJob.id)
            } else {
                _cicdState.update { it.copy(operationProgress = OperationProgressState()) }
            }
        }
    }

    fun loadCiCdJobLog(jobId: Long, onError: (String) -> Unit = {}) {
        val repo = _cicdState.value.selectedRepo ?: return
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _cicdState.update {
                it.copy(
                    selectedJobId = jobId,
                    isLoadingJobLog = true,
                    operationProgress = OperationProgressState(true, "Mengambil log job #$jobId...", 70)
                )
            }
            repository.getJobLogs(owner, repo.name, jobId).fold(
                onSuccess = { text ->
                    _cicdState.update {
                        it.copy(rawJobLog = text, isLoadingJobLog = false, operationProgress = OperationProgressState())
                    }
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(
                            rawJobLog = "Gagal mengambil log job #$jobId: ${err.localizedMessage}",
                            isLoadingJobLog = false,
                            operationProgress = OperationProgressState()
                        )
                    }
                    onError(err.localizedMessage ?: "Gagal memuat log job")
                }
            )
        }
    }

    fun extractCiCdArtifactToCache(
        artifact: WorkflowArtifact,
        saveExtractedToPublicDownloads: Boolean = true,
        onProgress: (String, Int, String?) -> Unit = { _, _, _ -> },
        onError: (String) -> Unit,
        onSuccess: (files: List<ExtractedArtifactFile>, savedPublicCount: Int) -> Unit
    ) {
        val repo = _cicdState.value.selectedRepo ?: return
        val runId = _cicdState.value.selectedRun?.id
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            _cicdState.update {
                it.copy(
                    activeArtifactId = artifact.id,
                    extractedArtifactFiles = emptyList(),
                    operationProgress = OperationProgressState(true, "Mengunduh ${artifact.name}...", 4)
                )
            }
            repository.downloadAndExtractArtifactToCache(
                owner = owner,
                repo = repo.name,
                artifact = artifact,
                onProgress = { stage, pct, detail ->
                    val scaledPct = ProgressMath.fractionPercent(pct, 100, 4, if (saveExtractedToPublicDownloads) 86 else 98)
                    _cicdState.update {
                        it.copy(operationProgress = OperationProgressState(true, stage, scaledPct, detail))
                    }
                    onProgress(stage, scaledPct, detail)
                }
            ).fold(
                onSuccess = { files ->
                    var savedPublicCount = 0
                    if (saveExtractedToPublicDownloads) {
                        val ctx = getApplication<Application>().applicationContext
                        withContext(Dispatchers.IO) {
                            files.forEachIndexed { idx, fileItem ->
                                val src = File(fileItem.localCachePath)
                                if (src.exists()) {
                                    val savePct = ProgressMath.fractionPercent(idx + 1, files.size.coerceAtLeast(1), 88, 99)
                                    val saveMsg = "Menyimpan ${fileItem.name}..."
                                    _cicdState.update {
                                        it.copy(operationProgress = OperationProgressState(true, saveMsg, savePct, fileItem.relativePath))
                                    }
                                    onProgress(saveMsg, savePct, fileItem.relativePath)
                                    repository.saveFileBytesToInternalDownloads(
                                        repoFullName = repo.fullName,
                                        fileName = fileItem.name,
                                        bytes = src.readBytes(),
                                        sourceRunId = runId
                                    )
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        val pubRes = PublicDownloadsHelper.saveFileToPublicDownloads(
                                            context = ctx,
                                            sourceFile = src,
                                            fileName = fileItem.name
                                        )
                                        if (pubRes.isSuccess) savedPublicCount++
                                    }
                                }
                            }
                        }
                    }
                    _cicdState.update {
                        it.copy(
                            activeArtifactId = null,
                            extractedArtifactFiles = files,
                            extractedFromArtifactName = artifact.name,
                            operationProgress = OperationProgressState()
                        )
                    }
                    onProgress("Selesai!", 100, "${files.size} berkas")
                    onSuccess(files, savedPublicCount)
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(activeArtifactId = null, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal mengunduh/ekstrak artifact")
                }
            )
        }
    }

    fun downloadRawCiCdArtifactZip(
        artifact: WorkflowArtifact,
        onProgress: (String, Int, String?) -> Unit = { _, _, _ -> },
        onError: (String) -> Unit,
        onSuccess: (record: DownloadRecord, savedToPublicDownloads: Boolean) -> Unit
    ) {
        val repo = _cicdState.value.selectedRepo ?: return
        val runId = _cicdState.value.selectedRun?.id ?: 0L
        val owner = repo.fullName.substringBefore('/')
        val ctx = getApplication<Application>().applicationContext
        viewModelScope.launch {
            _cicdState.update {
                it.copy(
                    activeRawZipArtifactId = artifact.id,
                    operationProgress = OperationProgressState(true, "Menyiapkan unduhan ${artifact.name}.zip...", 5)
                )
            }
            repository.downloadArtifactToInternalStorage(
                owner = owner,
                repo = repo.name,
                artifact = artifact,
                runId = runId,
                onProgress = { stage, pct, detail ->
                    _cicdState.update {
                        it.copy(operationProgress = OperationProgressState(true, stage, pct, detail))
                    }
                    onProgress(stage, pct, detail)
                }
            ).fold(
                onSuccess = { rec ->
                    var savedPublic = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val pubRes = PublicDownloadsHelper.saveFileToPublicDownloads(
                            context = ctx,
                            sourceFile = File(rec.localPath),
                            fileName = rec.fileName,
                            mimeType = "application/zip"
                        )
                        savedPublic = pubRes.isSuccess
                    }
                    _cicdState.update {
                        it.copy(activeRawZipArtifactId = null, operationProgress = OperationProgressState())
                    }
                    onSuccess(rec, savedPublic)
                },
                onFailure = { err ->
                    _cicdState.update {
                        it.copy(activeRawZipArtifactId = null, operationProgress = OperationProgressState())
                    }
                    onError(err.localizedMessage ?: "Gagal mengunduh file ZIP artifak")
                }
            )
        }
    }

    fun closeCiCdRunDetail() {
        repository.clearCiCdArtifactCache()
        _cicdState.update {
            it.copy(
                selectedRun = null,
                jobs = emptyList(),
                selectedJobId = null,
                rawJobLog = "",
                artifacts = emptyList(),
                activeArtifactId = null,
                activeRawZipArtifactId = null,
                extractedArtifactFiles = emptyList(),
                extractedFromArtifactName = null
            )
        }
    }

    fun clearCiCdCache() {
        repository.clearCiCdArtifactCache()
        _cicdState.update {
            it.copy(
                extractedArtifactFiles = emptyList(),
                extractedFromArtifactName = null
            )
        }
    }

    fun refreshDownloads() {
        repository.dbHelper.refreshDownloads()
    }

    fun registerExtractedArtifactInDownloads(
        repoFullName: String,
        file: ExtractedArtifactFile,
        runId: Long?,
        onDone: (Result<DownloadRecord>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val src = File(file.localCachePath)
                if (!src.exists()) return@withContext Result.failure<DownloadRecord>(IllegalStateException("File cache tidak ditemukan"))
                repository.saveFileBytesToInternalDownloads(repoFullName, file.name, src.readBytes(), runId)
            }
            onDone(res)
        }
    }

    fun publishRunAsRelease(
        run: WorkflowRun,
        tagName: String,
        releaseTitle: String,
        releaseNotes: String,
        prerelease: Boolean,
        onProgress: (String) -> Unit,
        onProgressPercent: (String, Int) -> Unit = { _, _ -> },
        onError: (String) -> Unit,
        onSuccess: (GitHubRelease, Int) -> Unit
    ) {
        val repo = _cicdState.value.selectedRepo ?: run {
            onError("Repositori aktif tidak ditemukan")
            return
        }
        val owner = repo.fullName.substringBefore('/')
        viewModelScope.launch {
            try {
                val msg0 = "Memeriksa artifak build Run #${run.id}..."
                onProgress(msg0)
                onProgressPercent(msg0, 6)
                val artifacts = repository.getWorkflowArtifacts(owner, repo.name, run.id)
                    .getOrElse { err ->
                        onError(err.localizedMessage ?: "Gagal membaca artifak build")
                        return@launch
                    }
                    .filter { !it.expired }

                val attachments = mutableListOf<ReleaseAssetAttachment>()
                for ((aIdx, artifact) in artifacts.withIndex()) {
                    val basePct = ProgressMath.fractionPercent(aIdx, artifacts.size.coerceAtLeast(1), 10, 50)
                    onProgress("Mengekstrak ${artifact.name}.zip untuk mencari .apk...")
                    onProgressPercent("Mengekstrak ${artifact.name}.zip...", basePct)
                    val extracted = repository.downloadAndExtractArtifactToCache(
                        owner = owner,
                        repo = repo.name,
                        artifact = artifact,
                        onProgress = { s, p, _ ->
                            val mapped = ProgressMath.fractionPercent(p, 100, basePct, basePct + 35)
                            onProgressPercent(s, mapped)
                        }
                    ).getOrDefault(emptyList())
                    val apkFiles = extracted.filter { it.isApk }
                    if (apkFiles.isNotEmpty()) {
                        apkFiles.forEach { apk ->
                            attachments.add(
                                ReleaseAssetAttachment(
                                    displayName = apk.name,
                                    localFilePath = apk.localCachePath,
                                    sizeBytes = apk.sizeBytes
                                )
                            )
                        }
                        break
                    }
                }

                if (attachments.isEmpty()) {
                    onProgress("Tidak ada .apk di artifak — membuat Release metadata saja...")
                    onProgressPercent("Membuat Release metadata...", 55)
                }

                val relRes = repository.createReleaseWithAssets(
                    owner = owner,
                    repo = repo.name,
                    tagName = tagName.trim(),
                    name = releaseTitle.trim().ifBlank { tagName.trim() },
                    body = releaseNotes.trim(),
                    prerelease = prerelease,
                    assets = attachments,
                    onProgress = onProgress,
                    onProgressPercent = { s, p ->
                        val mapped = ProgressMath.fractionPercent(p, 100, 55, 100)
                        onProgressPercent(s, mapped)
                    }
                )
                repository.clearCiCdArtifactCache()
                relRes.fold(
                    onSuccess = { rel ->
                        onProgressPercent("Release ${rel.tagName} dipublikasikan!", 100)
                        onSuccess(rel, attachments.size)
                    },
                    onFailure = { err ->
                        onError(err.localizedMessage ?: "Gagal mempublikasikan Release")
                    }
                )
            } catch (e: Exception) {
                repository.clearCiCdArtifactCache()
                onError(e.localizedMessage ?: "Terjadi kesalahan saat Jadikan Release")
            }
        }
    }
}
