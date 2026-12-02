package com.example.xiyu.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.xiyu.data.model.FileEntry
import com.example.xiyu.data.model.SplitBatchPart
import com.example.xiyu.data.model.UploadArchiveMode
import com.example.xiyu.data.model.UserProfile
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.navigation.Screen
import com.example.xiyu.ui.theme.*
import com.example.xiyu.util.FolderImporter
import com.example.xiyu.util.WorkflowTemplateGenerator
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.util.ZipInspectEntry
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URL

enum class SourceMode {
    ARCHIVE, SAMPLE, LINK, PASTE
}

private data class PendingImportBatch(
    val entries: List<FileEntry>,
    val archiveName: String?,
    val folderName: String?,
    val sourceModeName: String?,
    val conflictingPaths: List<String>
)

private sealed interface StagingRowItem {
    val key: String

    data class FolderHeader(
        val folderKey: String,
        val entries: List<FileEntry>
    ) : StagingRowItem {
        override val key: String = "fld_$folderKey"
    }

    data class FileRow(
        val entry: FileEntry
    ) : StagingRowItem {
        override val key: String = "fil_${entry.path}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    appViewModel: AppStateViewModel,
    currentUser: UserProfile?,
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toastController = LocalToastController.current

    val appConfig by appViewModel.repository.dbHelper.configState.collectAsState()
    val state by appViewModel.uploaderState.collectAsState()
    val sourceMode = remember(state.sourceModeName) {
        runCatching { SourceMode.valueOf(state.sourceModeName) }.getOrDefault(SourceMode.ARCHIVE)
    }

    var stagingSelectionFilter by remember { mutableStateOf("ALL") }
    var isRefreshingRepos by remember { mutableStateOf(false) }
    var isScanningRepos by remember { mutableStateOf(false) }
    var isExtracting by remember { mutableStateOf(false) }
    var intakeProgressText by remember { mutableStateOf("") }

    // Link / Paste transient fields
    var linkUrl by remember { mutableStateOf("") }
    var pastePath by remember { mutableStateOf("README.md") }
    var pasteContent by remember { mutableStateOf("# kruzenlab-uploader Project\n\nUploaded via kruzenlab-uploader by DEV BAGJA / KruzenLab ⚡\n") }

    // Staged file inspection / editing (bytes loaded asynchronously on Dispatchers.IO)
    var stagedEditorPayload by remember { mutableStateOf<Pair<FileEntry, ByteArray>?>(null) }
    var largeBinaryEntryToInspect by remember { mutableStateOf<FileEntry?>(null) }
    var pendingConflictBatch by remember { mutableStateOf<PendingImportBatch?>(null) }
    var entryPendingReplacePath by remember { mutableStateOf<String?>(null) }
    var showCommitConfirmDialog by remember { mutableStateOf(false) }
    var showSplitCommitConfirmDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Worker starts regardless; notification shows if granted */ }

    LaunchedEffect(Unit) {
        if (state.existingRepos.isEmpty()) {
            appViewModel.refreshUploaderRepos()
        }
    }

    val normalizedRepoName = remember(state.repoName) {
        state.repoName.trim().replace("\\s+".toRegex(), "-")
    }
    val isRepoNameValid = remember(normalizedRepoName) {
        normalizedRepoName.isNotEmpty() && normalizedRepoName.matches(Regex("^[A-Za-z0-9._-]{1,100}$"))
    }

    val isSplitMode = state.splitParts.isNotEmpty()
    val chosenEntries = remember(state.entries, state.assignedPartByPath, isSplitMode) {
        if (isSplitMode) {
            state.entries.filter { state.assignedPartByPath.containsKey(it.path) }
        } else {
            state.entries.filter { it.isSelected }
        }
    }
    val chosenTotalBytes = remember(chosenEntries) { chosenEntries.sumOf { it.size } }

    val garbageScan = remember(state.entries) {
        appViewModel.scanStagedGarbage()
    }
    val selectedGarbageCount = remember(state.entries, garbageScan) {
        state.entries.count { it.isSelected && it.path in garbageScan.garbagePaths }
    }

    val visibleEntries = remember(state.entries, state.searchFilter, stagingSelectionFilter, isSplitMode, state.assignedPartByPath) {
        val q = state.searchFilter.trim()
        state.entries.filter { entry ->
            val selectedFlag = if (isSplitMode) state.assignedPartByPath.containsKey(entry.path) else entry.isSelected
            val matchesFilter = when (stagingSelectionFilter) {
                "SELECTED" -> selectedFlag
                "UNSELECTED" -> !selectedFlag
                else -> true
            }
            val matchesQuery = q.isEmpty() || entry.path.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    val stagingRows = remember(visibleEntries, state.isFilesExpanded) {
        if (!state.isFilesExpanded || visibleEntries.isEmpty()) {
            emptyList()
        } else {
            val grouped = visibleEntries.groupBy { it.path.substringBeforeLast('/', "") }
            buildList {
                grouped.forEach { (folderKey, entriesInFolder) ->
                    add(StagingRowItem.FolderHeader(folderKey, entriesInFolder))
                    entriesInFolder.forEach { entry ->
                        add(StagingRowItem.FileRow(entry))
                    }
                }
            }
        }
    }

    val partStatsByIndex = remember(state.entries, state.assignedPartByPath, state.splitParts) {
        val entryByPath = state.entries.associateBy { it.path }
        state.splitParts.associate { part ->
            val files = state.assignedPartByPath.entries
                .filter { it.value == part.partIndex }
                .mapNotNull { entryByPath[it.key] }
            part.partIndex to (files.size to files.sumOf { it.size })
        }
    }

    fun openStagedEntryAsync(entry: FileEntry) {
        if (entry.size > 6L * 1024L * 1024L) {
            largeBinaryEntryToInspect = entry
            return
        }
        scope.launch {
            val loadedBytes = withContext(Dispatchers.IO) {
                val stagingPath = entry.localStagingPath
                if (!stagingPath.isNullOrBlank() && File(stagingPath).exists()) {
                    try {
                        File(stagingPath).readBytes()
                    } catch (_: Exception) {
                        ByteArray(0)
                    }
                } else {
                    try {
                        Base64.decode(entry.contentBase64, Base64.DEFAULT)
                    } catch (_: Exception) {
                        entry.contentBase64.toByteArray(Charsets.UTF_8)
                    }
                }
            }
            stagedEditorPayload = entry to loadedBytes
        }
    }

    fun handleIncomingBatch(
        incoming: List<FileEntry>,
        archiveLabel: String?,
        folderLabel: String?,
        sourceModeName: String?
    ) {
        val existingPaths = state.entries.map { it.path }.toSet()
        val conflicts = incoming.map { it.path }.filter { existingPaths.contains(it) }
        if (conflicts.isNotEmpty()) {
            pendingConflictBatch = PendingImportBatch(
                entries = incoming,
                archiveName = archiveLabel,
                folderName = folderLabel,
                sourceModeName = sourceModeName,
                conflictingPaths = conflicts
            )
        } else {
            val (added, _) = appViewModel.applyStagedEntriesMerge(
                incoming = incoming,
                replaceConflicts = false,
                archiveName = archiveLabel,
                folderName = folderLabel,
                sourceModeName = sourceModeName
            )
            toastController.showSuccess("$added berkas ditambahkan ke staging (total ${state.entries.size + added} berkas)")
        }
    }

    fun resolveDisplayName(uri: Uri): String {
        var name: String? = null
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = cursor.getString(idx)
                }
            }
        } catch (_: Exception) {}
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "project.zip"
    }

    val replaceSingleFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val targetPath = entryPendingReplacePath
        entryPendingReplacePath = null
        if (uri != null && targetPath != null) {
            scope.launch {
                try {
                    val replaced = withContext(Dispatchers.IO) {
                        val stagingDir = File(
                            appViewModel.repository.getIntakeStagingDir(),
                            "rep_${System.currentTimeMillis()}"
                        ).apply { mkdirs() }
                        val outFile = File(stagingDir, "replaced.bin")
                        var total = 0L
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            FileOutputStream(outFile).use { fos ->
                                val buf = ByteArray(8192)
                                var r: Int
                                while (inp.read(buf).also { r = it } != -1) {
                                    total += r
                                    if (total > ZipExtractor.MAX_FILE_BYTES) {
                                        outFile.delete()
                                        throw IllegalStateException("Ukuran file pengganti melebihi batas 100 MB.")
                                    }
                                    fos.write(buf, 0, r)
                                }
                            }
                        } ?: throw IllegalStateException("Tidak dapat membaca berkas pengganti")
                        FileEntry(
                            path = targetPath,
                            contentBase64 = "",
                            size = total,
                            isSelected = true,
                            rawRelativePath = targetPath,
                            localStagingPath = outFile.absolutePath
                        )
                    }
                    appViewModel.applyStagedEntriesMerge(listOf(replaced), replaceConflicts = true)
                    toastController.showSuccess("Berkas $targetPath berhasil diganti!")
                } catch (e: Exception) {
                    toastController.showError("Gagal mengganti file: ${e.localizedMessage}")
                }
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            isExtracting = true
            intakeProgressText = "Memulai pembacaan arsip..."
            val displayName = resolveDisplayName(uri)
            val isZip = displayName.endsWith(".zip", ignoreCase = true)
            val rawMode = state.archiveMode == UploadArchiveMode.RAW_ZIP || !isZip

            toastController.showInfo(
                if (rawMode) "Streaming berkas $displayName (maks 100 MB)..."
                else "Mengekstrak arsip $displayName ke staging disk (maks 500 MB)...",
                isLoading = true
            )

            scope.launch {
                try {
                    val loaded = withContext(Dispatchers.IO) {
                        val stagingDir = File(
                            appViewModel.repository.getIntakeStagingDir(),
                            "imp_${System.currentTimeMillis()}"
                        ).apply { mkdirs() }
                        val input = context.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("Tidak dapat membaca berkas")
                        input.use { stream ->
                            if (rawMode) {
                                listOf(
                                    ZipExtractor.readRawToStaging(stream, displayName, stagingDir) { bytesRead ->
                                        intakeProgressText = "Streaming ${ZipExtractor.formatSize(bytesRead)}..."
                                    }
                                )
                            } else {
                                ZipExtractor.extractZipToStaging(
                                    inputStream = stream,
                                    stagingDir = stagingDir,
                                    removeGit = state.removeGitFolders,
                                    smartGitignore = appConfig.enableSmartGitignore
                                ) { count, path, totalBytes ->
                                    intakeProgressText = "$count berkas (${ZipExtractor.formatSize(totalBytes)}): $path"
                                }
                            }
                        }
                    }
                    handleIncomingBatch(
                        incoming = loaded,
                        archiveLabel = displayName,
                        folderLabel = null,
                        sourceModeName = SourceMode.ARCHIVE.name
                    )
                } catch (e: Exception) {
                    toastController.showError("Gagal memuat arsip: ${e.localizedMessage}")
                } finally {
                    isExtracting = false
                    intakeProgressText = ""
                }
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            isExtracting = true
            intakeProgressText = "Memindai struktur folder..."
            toastController.showInfo("Memindai folder perangkat ke staging disk...", isLoading = true)

            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val stagingDir = File(
                            appViewModel.repository.getIntakeStagingDir(),
                            "dir_${System.currentTimeMillis()}"
                        ).apply { mkdirs() }
                        FolderImporter.importFolderToStaging(
                            context = context,
                            treeUri = treeUri,
                            stagingDir = stagingDir,
                            removeGit = state.removeGitFolders,
                            includeParentFolder = state.includeParentFolderInPath,
                            smartGitignore = appConfig.enableSmartGitignore
                        ) { count, relPath, cumulativeBytes ->
                            intakeProgressText = "$count file (${ZipExtractor.formatSize(cumulativeBytes)}): $relPath"
                        }
                    }
                    handleIncomingBatch(
                        incoming = result.entries,
                        archiveLabel = "Folder: ${result.folderName}",
                        folderLabel = result.folderName,
                        sourceModeName = SourceMode.ARCHIVE.name
                    )
                } catch (e: Exception) {
                    toastController.showError("Gagal memuat folder: ${e.localizedMessage}")
                } finally {
                    isExtracting = false
                    intakeProgressText = ""
                }
            }
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun executeBackgroundPush() {
        requestNotificationPermissionIfNeeded()

        val owner = if (state.repoMode == "new") {
            currentUser?.login ?: "bagja_dev"
        } else {
            state.selectedExistingRepo?.fullName?.substringBefore("/") ?: (currentUser?.login ?: "bagja_dev")
        }

        val targetRepoName = if (state.repoMode == "new") {
            normalizedRepoName
        } else {
            state.selectedExistingRepo?.name ?: ""
        }

        if (targetRepoName.isBlank()) {
            toastController.showError("Pilih atau masukkan nama repositori target!")
            return
        }

        val finalFiles = addGeneratedFiles(
            chosenEntries,
            targetRepoName,
            state.repoDescription,
            state.readmeChoice,
            state.licenseChoice,
            state.gitignoreChoice
        )

        appViewModel.enqueueBackgroundPush(
            owner = owner,
            repoName = targetRepoName,
            isNewRepo = state.repoMode == "new",
            repoDescription = state.repoDescription,
            isPrivate = state.isPrivate,
            branch = state.branchName,
            commitMessage = state.commitMessage,
            filesToPush = finalFiles,
            onError = { err ->
                toastController.showError("Push gagal: $err")
            },
            onQueued = {
                toastController.showInfo("Upload berjalan di background (WakeLock aktif)", isLoading = false)
            }
        )
    }

    fun executeSplitBackgroundPush() {
        requestNotificationPermissionIfNeeded()
        appViewModel.enqueueSequentialSplitUpload(
            defaultOwner = currentUser?.login ?: "bagja_dev",
            onError = { err ->
                toastController.showError("Split Batch Push gagal: $err")
            },
            onQueued = { partTotal ->
                toastController.showInfo("$partTotal bagian diantrekan berurutan via WorkManager!", isLoading = false)
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(if (tokens.isGlass) Color.Transparent else palette.cream)
            .testTag("upload_screen"),
        contentPadding = PaddingValues(
            start = if (tokens.isCompact) 14.dp else 20.dp,
            end = if (tokens.isCompact) 14.dp else 20.dp,
            top = if (tokens.isCompact) 12.dp else 16.dp,
            bottom = 48.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item(key = "upload_header") {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .clickable { onNavigate(Screen.Dashboard) }
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.rose,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Kembali ke Dashboard", fontSize = 12.sp, color = palette.textMuted)
                }

                Text(
                    text = "KRUZENLAB BATCH UPLOADER ⚡",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.rose,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Atomic Single-Tree Push",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp,
                    color = palette.dark
                )
                ThinHighlightText(
                    "Multi-import akumulatif · Smart Filter · Split Batch (+Bagian) · WorkManager WakeLock.",
                    color = palette.textMuted
                )
            }
        }

        // Intake Source Card
        item(key = "upload_intake_source") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, palette.border),
                color = palette.cardBg,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SourceTabButton(
                            label = "Archive",
                            icon = Icons.Default.CloudUpload,
                            isSelected = sourceMode == SourceMode.ARCHIVE,
                            onClick = { appViewModel.updateUploader { it.copy(sourceModeName = SourceMode.ARCHIVE.name) } },
                            testTag = "tab_source_archive"
                        )
                        SourceTabButton(
                            label = "Sample",
                            icon = Icons.Default.Folder,
                            isSelected = sourceMode == SourceMode.SAMPLE,
                            onClick = { appViewModel.updateUploader { it.copy(sourceModeName = SourceMode.SAMPLE.name) } },
                            testTag = "tab_source_sample"
                        )
                        SourceTabButton(
                            label = "Paste",
                            icon = Icons.Default.EditNote,
                            isSelected = sourceMode == SourceMode.PASTE,
                            onClick = { appViewModel.updateUploader { it.copy(sourceModeName = SourceMode.PASTE.name) } },
                            testTag = "tab_source_paste"
                        )
                        SourceTabButton(
                            label = "Link",
                            icon = Icons.Default.Link,
                            isSelected = sourceMode == SourceMode.LINK,
                            onClick = { appViewModel.updateUploader { it.copy(sourceModeName = SourceMode.LINK.name) } },
                            testTag = "tab_source_link"
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("Mode Pemrosesan Arsip", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(
                            selected = state.archiveMode == UploadArchiveMode.ATOMIC_EXTRACT,
                            onClick = {
                                appViewModel.updateUploader { it.copy(archiveMode = UploadArchiveMode.ATOMIC_EXTRACT) }
                            },
                            label = { Text("Ekstrak & Atomic Push", fontSize = 11.sp) },
                            shape = RoundedCornerShape(14.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.dark,
                                selectedLabelColor = palette.cream
                            )
                        )
                        FilterChip(
                            selected = state.archiveMode == UploadArchiveMode.RAW_ZIP,
                            onClick = {
                                appViewModel.updateUploader { it.copy(archiveMode = UploadArchiveMode.RAW_ZIP) }
                            },
                            label = { Text("Upload ZIP Utuh", fontSize = 11.sp) },
                            shape = RoundedCornerShape(14.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.dark,
                                selectedLabelColor = palette.cream
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    when (sourceMode) {
                        SourceMode.ARCHIVE -> {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = palette.cream.copy(alpha = 0.5f),
                                border = BorderStroke(1.5.dp, palette.rose.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .testTag("pick_archive_box")
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(palette.palePink),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isExtracting) {
                                            CircularProgressIndicator(color = palette.rose, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Default.CloudUpload, null, tint = palette.rose, modifier = Modifier.size(24.dp))
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = state.archiveName ?: "Pilih Arsip .ZIP, Berkas, atau Folder Proyek",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = palette.dark
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = when {
                                            isExtracting && intakeProgressText.isNotBlank() -> intakeProgressText
                                            state.archiveName != null -> "${state.entries.size} files siap (${ZipExtractor.formatSize(chosenTotalBytes)})"
                                            else -> "Streaming disk hingga 100 MB/file · 500 MB/batch · 100% tanpa filter ekstensi"
                                        },
                                        fontSize = 11.sp,
                                        color = palette.textMuted
                                    )

                                    Spacer(modifier = Modifier.height(14.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                                            enabled = !isExtracting,
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                            shape = RoundedCornerShape(14.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("pick_file_zip_btn")
                                        ) {
                                            Icon(Icons.Default.FolderZip, null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Pilih File / ZIP", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }

                                        OutlinedButton(
                                            onClick = { folderPickerLauncher.launch(null) },
                                            enabled = !isExtracting,
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.2.dp, palette.rose),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("pick_folder_btn")
                                        ) {
                                            Icon(Icons.Default.CreateNewFolder, null, tint = palette.rose, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Pilih Folder", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark, maxLines = 1)
                                        }
                                    }

                                    if (!state.selectedFolderName.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = palette.cardBg,
                                            border = BorderStroke(0.5.dp, palette.border),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Sertakan nama folder induk",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.dark
                                                    )
                                                    ThinHighlightText(
                                                        if (state.includeParentFolderInPath) "Path: ${state.selectedFolderName}/..."
                                                        else "Path: langsung ke root repositori"
                                                    )
                                                }
                                                Switch(
                                                    checked = state.includeParentFolderInPath,
                                                    onCheckedChange = { appViewModel.toggleIncludeParentFolder(it) },
                                                    modifier = Modifier.testTag("toggle_include_parent_folder")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SourceMode.SAMPLE -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.cream.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(16.dp)
                            ) {
                                Text("Muat Proyek Contoh (KruzenLab Starter + CI/CD)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.dark)
                                Spacer(modifier = Modifier.height(4.dp))
                                ThinHighlightText("Membuat berkas demo Kotlin, JSON, Markdown & .github/workflows/build.yml (if: always() + gradle-build.log).")
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        val workflowYml = WorkflowTemplateGenerator.generateAndroidBuildWorkflow(state.branchName)
                                        val sampleList = listOf(
                                            createEntry(".github/workflows/build.yml", workflowYml),
                                            createEntry("src/main/kotlin/App.kt", "package com.kruzenlab\n\nfun main() {\n    println(\"kruzenlab-uploader ready ⚡\")\n}\n"),
                                            createEntry("src/main/resources/config.json", "{\n  \"appName\": \"kruzenlab-uploader\",\n  \"author\": \"DEV BAGJA / KruzenLab\",\n  \"version\": \"2.1.0\"\n}\n"),
                                            createEntry("docs/architecture.md", "# KruzenLab Cloud Architecture\n\nAtomic Git tree commit engine by DEV BAGJA.\n"),
                                            createEntry("README.md", "# kruzenlab-uploader\n\nCloud Repository Manager & Batch Uploader.\n")
                                        )
                                        handleIncomingBatch(
                                            incoming = sampleList,
                                            archiveLabel = "kruzenlab-starter.zip",
                                            folderLabel = null,
                                            sourceModeName = SourceMode.SAMPLE.name
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.testTag("load_sample_project_btn")
                                ) {
                                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Muat File Contoh", fontSize = 12.sp)
                                }
                            }
                        }

                        SourceMode.PASTE -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.cream.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(16.dp)
                            ) {
                                OutlinedTextField(
                                    value = pastePath,
                                    onValueChange = { pastePath = it },
                                    label = { Text("Path File (e.g., .github/workflows/ci.yml)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("paste_path_input")
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = pasteContent,
                                    onValueChange = { pasteContent = it },
                                    label = { Text("Isi Kode / Teks") },
                                    minLines = 4,
                                    maxLines = 8,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("paste_content_input")
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        if (pastePath.isNotBlank()) {
                                            val clean = ZipExtractor.cleanPath(pastePath)
                                            val newEntry = createEntry(clean, pasteContent)
                                            handleIncomingBatch(
                                                incoming = listOf(newEntry),
                                                archiveLabel = null,
                                                folderLabel = null,
                                                sourceModeName = SourceMode.PASTE.name
                                            )
                                            pastePath = ""
                                            pasteContent = ""
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.testTag("add_pasted_file_btn")
                                ) {
                                    Text("Tambahkan File", fontSize = 12.sp)
                                }
                            }
                        }

                        SourceMode.LINK -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.cream.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(16.dp)
                            ) {
                                OutlinedTextField(
                                    value = linkUrl,
                                    onValueChange = { linkUrl = it },
                                    label = { Text("URL Arsip Langsung (.zip)") },
                                    placeholder = { Text("https://example.com/project.zip") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("link_url_input")
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        if (linkUrl.isNotBlank()) {
                                            isExtracting = true
                                            intakeProgressText = "Mengunduh arsip dari URL..."
                                            val rawMode = state.archiveMode == UploadArchiveMode.RAW_ZIP
                                            toastController.showInfo("Mengunduh arsip dari URL ke staging disk...", isLoading = true)
                                            scope.launch {
                                                try {
                                                    val fileName = linkUrl.substringAfterLast("/").ifBlank { "archive.zip" }
                                                    val loaded = withContext(Dispatchers.IO) {
                                                        val stagingDir = File(
                                                            appViewModel.repository.getIntakeStagingDir(),
                                                            "url_${System.currentTimeMillis()}"
                                                        ).apply { mkdirs() }
                                                        URL(linkUrl).openStream().use { stream ->
                                                            if (rawMode) {
                                                                listOf(ZipExtractor.readRawToStaging(stream, fileName, stagingDir))
                                                            } else {
                                                                ZipExtractor.extractZipToStaging(
                                                                    inputStream = stream,
                                                                    stagingDir = stagingDir,
                                                                    removeGit = state.removeGitFolders,
                                                                    smartGitignore = appConfig.enableSmartGitignore
                                                                )
                                                            }
                                                        }
                                                    }
                                                    handleIncomingBatch(
                                                        incoming = loaded,
                                                        archiveLabel = fileName,
                                                        folderLabel = null,
                                                        sourceModeName = SourceMode.LINK.name
                                                    )
                                                } catch (e: Exception) {
                                                    toastController.showError("Gagal download: ${e.localizedMessage}")
                                                } finally {
                                                    isExtracting = false
                                                    intakeProgressText = ""
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isExtracting && linkUrl.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.testTag("fetch_link_btn")
                                ) {
                                    Text("Unduh & Proses", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Smart File Filter (Pre-Scan Sampah Build & Peringatan HTTP 422)
        if (state.entries.isNotEmpty() && (garbageScan.garbagePaths.isNotEmpty() || garbageScan.overLimitPaths.isNotEmpty() || garbageScan.oversizedWarningPaths.isNotEmpty())) {
            item(key = "upload_smart_filter_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.palePink.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, palette.rose.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("smart_file_filter_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Smart File Filter (Pre-Scan Sampah Build)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.dark
                                )
                                ThinHighlightText(
                                    text = "Deteksi otomatis node_modules/, .gradle/, build/, .git/ & file raksasa anti HTTP 422.",
                                    color = palette.textMuted
                                )
                            }
                        }

                        if (garbageScan.garbagePaths.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Terdeteksi ${garbageScan.garbagePaths.size} berkas sampah (${ZipExtractor.formatSize(garbageScan.garbageBytes)})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.dark,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val unchecked = appViewModel.uncheckGarbagePaths(garbageScan.garbagePaths)
                                        toastController.showSuccess("$unchecked berkas sampah dilepas dari ceklis upload!")
                                    },
                                    enabled = selectedGarbageCount > 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .height(34.dp)
                                        .testTag("uncheck_garbage_btn")
                                ) {
                                    Text(
                                        text = if (selectedGarbageCount > 0) "Lepas Ceklis ($selectedGarbageCount)" else "Sudah Bersih",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        if (garbageScan.overLimitPaths.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Risiko HTTP 422 (>=50 MB): ${garbageScan.overLimitPaths.take(3).joinToString(", ")}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        } else if (garbageScan.oversizedWarningPaths.isNotEmpty()) {
                            ThinHighlightText(
                                text = "⚠️ ${garbageScan.oversizedWarningPaths.size} berkas berukuran >= 25 MB. Pertimbangkan Split Batch atau lepas ceklis jika tidak diperlukan.",
                                color = palette.rose
                            )
                        }
                    }
                }
            }
        }

        // Files to push Section Header & Controls (Directly inside main LazyColumn — no fixed-height nested scroll trap)
        if (state.entries.isNotEmpty()) {
            item(key = "files_preview_header") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, palette.border),
                    color = palette.cardBg,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("files_preview_section")
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { appViewModel.updateUploader { it.copy(isFilesExpanded = !it.isFilesExpanded) } },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Files to push — ${chosenEntries.size} dari ${state.entries.size} (${ZipExtractor.formatSize(chosenTotalBytes)})",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = palette.dark
                                )
                                ThinHighlightText(
                                    text = if (isSplitMode) "Mode Split Aktif: ceklis file/folder bersifat eksklusif per Bagian (B1/B2/...)."
                                    else "Ketuk file untuk edit (async IO), atau centang folder/file untuk aksi massal.",
                                    color = palette.textMuted
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        appViewModel.clearAllStagedEntries()
                                        toastController.showSuccess("Staging dibersihkan")
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Reset Staging", fontSize = 10.sp, color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                                }
                                Icon(
                                    imageVector = if (state.isFilesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (state.isFilesExpanded) "Ciutkan Daftar File" else "Perluas Daftar File",
                                    tint = palette.rose
                                )
                            }
                        }

                        if (state.entries.size > 1000) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.palePink,
                                border = BorderStroke(1.dp, palette.rose.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = palette.rose, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    ThinHighlightText(
                                        text = "Terdeteksi ${state.entries.size} berkas (>1.000). Gunakan fitur + Tambah Bagian (Split Batch) & Rate Limit Pacer ON agar upload aman dan stabil.",
                                        fontSize = 10.sp,
                                        color = palette.dark
                                    )
                                }
                            }
                        }

                        if (state.isFilesExpanded) {
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TextButton(
                                        onClick = {
                                            appViewModel.updateUploader { cur ->
                                                if (cur.splitParts.isNotEmpty()) {
                                                    val firstPart = cur.splitParts.first().partIndex
                                                    val nextMap = cur.assignedPartByPath.toMutableMap()
                                                    cur.entries.forEach { e ->
                                                        if (!nextMap.containsKey(e.path)) nextMap[e.path] = firstPart
                                                    }
                                                    cur.copy(
                                                        entries = cur.entries.map { it.copy(isSelected = true) },
                                                        assignedPartByPath = nextMap
                                                    )
                                                } else {
                                                    cur.copy(entries = cur.entries.map { it.copy(isSelected = true) })
                                                }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Pilih Semua", fontSize = 11.sp, color = palette.rose, maxLines = 1, softWrap = false)
                                    }
                                    TextButton(
                                        onClick = {
                                            appViewModel.updateUploader { cur ->
                                                cur.copy(
                                                    entries = cur.entries.map { it.copy(isSelected = false) },
                                                    assignedPartByPath = emptyMap()
                                                )
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Bersihkan", fontSize = 11.sp, color = palette.textMuted, maxLines = 1, softWrap = false)
                                    }
                                }

                                OutlinedTextField(
                                    value = state.searchFilter,
                                    onValueChange = { q -> appViewModel.updateUploader { it.copy(searchFilter = q) } },
                                    placeholder = { Text("🔍 Cari file...", fontSize = 11.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    modifier = Modifier.width(145.dp)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "ALL" to "Semua (${state.entries.size})",
                                    "SELECTED" to "Terpilih (${chosenEntries.size})",
                                    "UNSELECTED" to "Belum Dipilih (${state.entries.size - chosenEntries.size})"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = stagingSelectionFilter == key,
                                        onClick = { stagingSelectionFilter = key },
                                        label = { Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                                        shape = RoundedCornerShape(tokens.smallCornerRadius)
                                    )
                                }
                            }

                            if (chosenEntries.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val removed = appViewModel.removeSelectedStagedEntries()
                                            toastController.showSuccess("$removed berkas dihapus dari staging")
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Hapus Terpilih (${chosenEntries.size})", fontSize = 10.sp, color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                                    }

                                    OutlinedButton(
                                        onClick = { openStagedEntryAsync(chosenEntries.first()) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, null, tint = palette.dark, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Edit File", fontSize = 10.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                    }

                                    if (chosenEntries.size == 1) {
                                        OutlinedButton(
                                            onClick = {
                                                entryPendingReplacePath = chosenEntries.first().path
                                                replaceSingleFileLauncher.launch(arrayOf("*/*"))
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(Icons.Default.SwapHoriz, null, tint = palette.rose, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Ganti File", fontSize = 10.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Virtualized Staging File Tree items flowing smoothly inside the single LazyColumn
            if (state.isFilesExpanded && stagingRows.isEmpty()) {
                item(key = "files_preview_empty_filter") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.cardBg.copy(alpha = 0.7f),
                        border = BorderStroke(0.5.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier.padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ThinHighlightText("Tidak ada berkas staging yang cocok dengan filter.", color = palette.textMuted)
                        }
                    }
                }
            } else if (state.isFilesExpanded) {
                items(stagingRows, key = { it.key }) { row ->
                    when (row) {
                        is StagingRowItem.FolderHeader -> {
                            val folderKey = row.folderKey
                            val entriesInFolder = row.entries
                            val allFolderSelected = entriesInFolder.all { it.isSelected }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.palePink.copy(alpha = 0.55f),
                                border = BorderStroke(0.5.dp, palette.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isSplitMode) {
                                            val firstPart = state.splitParts.first().partIndex
                                            val allInFirst = entriesInFolder.all { state.assignedPartByPath[it.path] == firstPart }
                                            appViewModel.assignFolderToPart(folderKey, firstPart, !allInFirst)
                                        } else {
                                            appViewModel.toggleStagedFolderSelection(folderKey, !allFolderSelected)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isSplitMode) {
                                        Checkbox(
                                            checked = allFolderSelected,
                                            onCheckedChange = { checked ->
                                                appViewModel.toggleStagedFolderSelection(folderKey, checked)
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = palette.rose, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (folderKey.isEmpty()) "(root)" else "$folderKey/",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.dark,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isSplitMode) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            state.splitParts.forEach { part ->
                                                val allInThisPart = entriesInFolder.all { state.assignedPartByPath[it.path] == part.partIndex }
                                                FilterChip(
                                                    selected = allInThisPart,
                                                    onClick = {
                                                        appViewModel.assignFolderToPart(folderKey, part.partIndex, !allInThisPart)
                                                    },
                                                    label = { Text("B${part.partIndex}", fontSize = 9.sp, maxLines = 1, softWrap = false) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = palette.dark,
                                                        selectedLabelColor = palette.cream
                                                    ),
                                                    modifier = Modifier.height(26.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        Text("${entriesInFolder.size}", fontSize = 10.sp, color = palette.textMuted)
                                    }
                                }
                            }
                        }

                        is StagingRowItem.FileRow -> {
                            val entry = row.entry
                            val assignedPart = state.assignedPartByPath[entry.path]
                            val isGarbage = entry.path in garbageScan.garbagePaths
                            val isOverLimit = entry.path in garbageScan.overLimitPaths

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.cardBg.copy(alpha = 0.85f),
                                border = BorderStroke(0.5.dp, if (isOverLimit) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else palette.border.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp)
                                    .clickable { openStagedEntryAsync(entry) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isSplitMode) {
                                        Checkbox(
                                            checked = entry.isSelected,
                                            onCheckedChange = { checked ->
                                                appViewModel.toggleStagedEntrySelection(entry.path, checked)
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.path.substringAfterLast('/'),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = palette.dark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isGarbage || isOverLimit) {
                                            Text(
                                                text = if (isOverLimit) "HTTP 422 Risk (>=50MB)" else "Build Sampah",
                                                fontSize = 9.sp,
                                                color = if (isOverLimit) MaterialTheme.colorScheme.error else palette.rose,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = ZipExtractor.formatSize(entry.size),
                                        fontSize = 10.sp,
                                        color = palette.textMuted
                                    )

                                    if (isSplitMode) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            state.splitParts.forEach { part ->
                                                val isAssignedHere = assignedPart == part.partIndex
                                                FilterChip(
                                                    selected = isAssignedHere,
                                                    onClick = {
                                                        appViewModel.assignEntryToPart(entry.path, part.partIndex, !isAssignedHere)
                                                    },
                                                    label = { Text("B${part.partIndex}", fontSize = 9.sp, maxLines = 1, softWrap = false) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = palette.dark,
                                                        selectedLabelColor = palette.cream
                                                    ),
                                                    modifier = Modifier
                                                        .height(26.dp)
                                                        .testTag("assign_b${part.partIndex}_${entry.path}")
                                                )
                                            }
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(Icons.Default.Edit, contentDescription = "Inspect", tint = palette.rose, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Repository Target Configuration + Multi-Part Split Batch (+ Tambah Bagian)
        item(key = "upload_repo_config") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, palette.border),
                color = palette.cardBg,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Konfigurasi Repositori Target", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = palette.dark)
                            ThinHighlightText("Auto-init repo baru, Split Batch berurutan & checkpoint SQLite.")
                        }
                        IconButton(
                            onClick = {
                                isScanningRepos = true
                                appViewModel.rescanAllRepositories { err ->
                                    isScanningRepos = false
                                    if (err == null) toastController.showSuccess("Daftar repositori dipindai ulang!")
                                    else toastController.showError(err)
                                }
                            },
                            enabled = !isScanningRepos,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("uploader_rescan_repos_btn")
                        ) {
                            if (isScanningRepos) {
                                CircularProgressIndicator(color = palette.rose, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Sync, contentDescription = "Scan Ulang Repo", tint = palette.rose)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Split Batch Controls Bar (+ Tambah Bagian & Auto-Split)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                appViewModel.addSplitPart()
                                toastController.showSuccess(
                                    if (!isSplitMode) "Mode Split Batch aktif (Bagian 1 & 2 siap!)"
                                    else "Bagian baru ditambahkan!"
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, palette.rose),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("add_split_part_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = palette.rose, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isSplitMode) "+ Tambah Bagian (${state.splitParts.size})" else "+ Tambah Bagian (Split Batch)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.dark,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        if (isSplitMode) {
                            Button(
                                onClick = {
                                    val dist = appViewModel.autoSplitStagedFiles()
                                    if (dist.isEmpty()) {
                                        toastController.showError("Belum ada file di staging untuk dibagi rata.")
                                    } else {
                                        val summary = dist.entries.joinToString(", ") { "B${it.key}: ${it.value}" }
                                        toastController.showSuccess("Dibagi rata otomatis ($summary)")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(36.dp)
                                    .testTag("auto_split_btn")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Bagi Rata Otomatis", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (!isSplitMode) {
                        // Single-Target Mode (100% Preserved)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = state.repoMode == "new",
                                onClick = { appViewModel.updateUploader { it.copy(repoMode = "new") } },
                                label = { Text("Repositori Baru", fontSize = 12.sp) },
                                shape = RoundedCornerShape(20.dp),
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream),
                                modifier = Modifier.testTag("mode_new_repo")
                            )
                            FilterChip(
                                selected = state.repoMode == "existing",
                                onClick = { appViewModel.updateUploader { it.copy(repoMode = "existing") } },
                                label = { Text("Repositori Yang Ada", fontSize = 12.sp) },
                                shape = RoundedCornerShape(20.dp),
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream),
                                modifier = Modifier.testTag("mode_existing_repo")
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (state.repoMode == "new") {
                            OutlinedTextField(
                                value = state.repoName,
                                onValueChange = { v -> appViewModel.updateUploader { it.copy(repoName = v) } },
                                label = { Text("Nama Repositori") },
                                placeholder = { Text("e.g. kruzen-cloud-app") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("repo_name_input")
                            )

                            if (state.repoName.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                ThinHighlightText("Target: $normalizedRepoName")
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            OutlinedTextField(
                                value = state.repoDescription,
                                onValueChange = { v -> appViewModel.updateUploader { it.copy(repoDescription = v) } },
                                label = { Text("Deskripsi Repositori (opsional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("repo_desc_input")
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Privasi:", fontSize = 12.sp, color = palette.textMuted)
                                FilterChip(
                                    selected = state.isPrivate,
                                    onClick = { appViewModel.updateUploader { it.copy(isPrivate = true) } },
                                    label = { Text("Private", fontSize = 11.sp) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream)
                                )
                                FilterChip(
                                    selected = !state.isPrivate,
                                    onClick = { appViewModel.updateUploader { it.copy(isPrivate = false) } },
                                    label = { Text("Public", fontSize = 11.sp) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream)
                                )
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SearchableDropdownField(
                                    title = "Pilih Repositori Target",
                                    items = state.existingRepos,
                                    selectedItem = state.selectedExistingRepo,
                                    selectedDisplayText = state.selectedExistingRepo?.fullName ?: "Pilih repositori…",
                                    itemLabel = { it.fullName },
                                    itemSubtitle = { it.description ?: "Default branch: ${it.defaultBranch}" },
                                    itemBadge = { if (it.isPrivate) "Private" else "Public" },
                                    leadingIcon = Icons.Default.Folder,
                                    searchPlaceholder = "🔍 Cari repositori tujuan...",
                                    onSelect = { repo ->
                                        appViewModel.updateUploader {
                                            it.copy(selectedExistingRepo = repo, branchName = repo.defaultBranch)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTagName = "select_existing_repo_dropdown"
                                )
                                RefreshIconButton(
                                    isRefreshing = isRefreshingRepos,
                                    contentDescription = "Refresh Daftar Repositori",
                                    onClick = {
                                        isRefreshingRepos = true
                                        appViewModel.refreshUploaderRepos()
                                        isRefreshingRepos = false
                                        toastController.showSuccess("Daftar repositori diperbarui")
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = state.branchName,
                            onValueChange = { v -> appViewModel.updateUploader { it.copy(branchName = v) } },
                            label = { Text("Target Branch") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("target_branch_input")
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = state.commitMessage,
                            onValueChange = { v -> appViewModel.updateUploader { it.copy(commitMessage = v) } },
                            label = { Text("Pesan Commit") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("commit_message_input")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val count = chosenEntries.size
                                    val hasCode = chosenEntries.any { it.path.endsWith(".kt") || it.path.endsWith(".ts") || it.path.endsWith(".js") }
                                    val smartMsg = if (hasCode) "feat: update core module and components ($count files)"
                                    else "chore: sync project structure and documentation ($count files)"
                                    appViewModel.updateUploader { it.copy(commitMessage = smartMsg) }
                                    toastController.showSuccess("Saran commit diterapkan!")
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Smart Commit", fontSize = 10.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    val title = if (state.repoMode == "new") normalizedRepoName.ifEmpty { "kruzenlab-project" }
                                    else state.selectedExistingRepo?.name ?: "kruzenlab-project"
                                    val genReadme = """
                                        # $title
                                        > Managed with kruzenlab-uploader ⚡
                                        
                                        ## Overview
                                        Automated Cloud Git batch sync containing ${chosenEntries.size} files.
                                        Developed by DEV BAGJA / KruzenLab.
                                    """.trimIndent()
                                    appViewModel.updateUploader { cur ->
                                        cur.copy(
                                            readmeChoice = "starter",
                                            entries = cur.entries.filter { it.path != "README.md" } + createEntry("README.md", genReadme)
                                        )
                                    }
                                    toastController.showSuccess("README.md dibuat!")
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.MenuBook, null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Gen README", fontSize = 10.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text("Ekstra & Template Berkas", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = palette.dark)
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("README", fontSize = 10.sp, color = palette.textMuted)
                                OptionChip(
                                    label = if (state.readmeChoice == "starter") "Starter" else "None",
                                    onClick = {
                                        appViewModel.updateUploader {
                                            it.copy(readmeChoice = if (it.readmeChoice == "starter") "none" else "starter")
                                        }
                                    }
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("License", fontSize = 10.sp, color = palette.textMuted)
                                OptionChip(
                                    label = state.licenseChoice,
                                    onClick = {
                                        val next = when (state.licenseChoice) {
                                            "MIT" -> "Apache 2.0"
                                            "Apache 2.0" -> "GPL 3.0"
                                            "GPL 3.0" -> "None"
                                            else -> "MIT"
                                        }
                                        appViewModel.updateUploader { it.copy(licenseChoice = next) }
                                    }
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(".gitignore", fontSize = 10.sp, color = palette.textMuted)
                                OptionChip(
                                    label = state.gitignoreChoice,
                                    onClick = {
                                        val next = when (state.gitignoreChoice) {
                                            "Node" -> "Java / Gradle"
                                            "Java / Gradle" -> "Python"
                                            "Python" -> "None"
                                            else -> "Node"
                                        }
                                        appViewModel.updateUploader { it.copy(gitignoreChoice = next) }
                                    }
                                )
                            }
                        }
                    } else {
                        // Multi-Part Split Batch Cards
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.splitParts.forEach { part ->
                                val stats = partStatsByIndex[part.partIndex] ?: (0 to 0L)
                                SplitBatchPartCard(
                                    part = part,
                                    fileCount = stats.first,
                                    totalBytes = stats.second,
                                    existingRepos = state.existingRepos,
                                    canRemove = part.partIndex >= 2,
                                    onUpdate = { transform -> appViewModel.updateSplitPart(part.partIndex, transform) },
                                    onRemove = { appViewModel.removeSplitPart(part.partIndex) }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            appViewModel.updateUploader { it.copy(removeGitFolders = !it.removeGitFolders) }
                        }
                    ) {
                        Checkbox(
                            checked = state.removeGitFolders,
                            onCheckedChange = { checked -> appViewModel.updateUploader { it.copy(removeGitFolders = checked) } },
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Buang folder .git internal saat ekstrak (ekstensi lain tetap 100% lolos)",
                            fontSize = 11.sp,
                            color = palette.dark
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Push Button triggering WorkManager Background Worker (Single or Sequential Split Batch)
                    val canStartSingle = !state.isUploading && chosenEntries.isNotEmpty() && (state.repoMode != "new" || isRepoNameValid)
                    val canStartSplit = !state.isUploading && state.assignedPartByPath.isNotEmpty()

                    Button(
                        onClick = {
                            if (isSplitMode) showSplitCommitConfirmDialog = true
                            else showCommitConfirmDialog = true
                        },
                        enabled = if (isSplitMode) canStartSplit else canStartSingle,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("push_to_github_btn")
                    ) {
                        if (state.isUploading) {
                            CircularProgressIndicator(color = palette.cream, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(state.stageText.ifEmpty { "Upload Latar Belakang Berjalan…" }, fontSize = 12.sp, maxLines = 1)
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isSplitMode) "Push Berurutan (${state.splitParts.size} Bagian) ⚡" else "Push Background ke GitHub ⚡",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (state.isUploading || state.progressPercent > 0) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { (state.progressPercent.coerceIn(0, 100)) / 100f },
                            color = palette.accent,
                            trackColor = palette.palePink,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(state.stageText, fontSize = 11.sp, color = palette.rose, modifier = Modifier.weight(1f), maxLines = 1)
                            Text("${state.progressPercent}%", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                        }
                    }
                }
            }
        }

        item(key = "upload_footer") {
            Spacer(modifier = Modifier.height(4.dp))
            AttributionFooter()
        }
    }

    // Conflict Path Resolution Dialog for Accumulative Multi-Import
    if (pendingConflictBatch != null) {
        val batch = pendingConflictBatch!!
        AlertDialog(
            onDismissRequest = { pendingConflictBatch = null },
            title = { Text("Konflik Path Ditemukan", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.dark) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${batch.conflictingPaths.size} berkas dari sumber baru memiliki path yang sudah ada di staging.",
                        fontSize = 12.sp,
                        color = palette.textDark
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .verticalScroll(rememberScrollState())
                            .background(palette.cream, RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        batch.conflictingPaths.take(30).forEach { p ->
                            Text(p, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = palette.rose, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    ThinHighlightText("Pilih apakah berkas yang bentrok akan ditimpa versi baru atau dilewati.", color = palette.textMuted)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConflictBatch = null
                        val (added, replaced) = appViewModel.applyStagedEntriesMerge(
                            incoming = batch.entries,
                            replaceConflicts = true,
                            archiveName = batch.archiveName,
                            folderName = batch.folderName,
                            sourceModeName = batch.sourceModeName
                        )
                        toastController.showSuccess("+$added baru, $replaced ditimpa di staging!")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream)
                ) {
                    Text("Timpa (Replace)")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { pendingConflictBatch = null }) {
                        Text("Batal", color = palette.textMuted)
                    }
                    OutlinedButton(
                        onClick = {
                            pendingConflictBatch = null
                            val (added, _) = appViewModel.applyStagedEntriesMerge(
                                incoming = batch.entries,
                                replaceConflicts = false,
                                archiveName = batch.archiveName,
                                folderName = batch.folderName,
                                sourceModeName = batch.sourceModeName
                            )
                            toastController.showSuccess("+$added berkas baru ditambahkan (${batch.conflictingPaths.size} duplikat dilewati)")
                        }
                    ) {
                        Text("Lewati Duplikat")
                    }
                }
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = palette.cardBg
        )
    }

    // Universal Editor for staged file (<= 6 MB) loaded asynchronously off Main Thread
    if (stagedEditorPayload != null) {
        val (target, initialBytes) = stagedEditorPayload!!
        UniversalFileEditorDialog(
            fileName = target.path.substringAfterLast('/'),
            filePath = "Staging/${target.path}",
            initialBytes = initialBytes,
            allowRemoteCommit = false,
            onDismiss = { stagedEditorPayload = null },
            onSaveBytes = { updatedBytes, _ ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val stagingPath = target.localStagingPath
                        if (!stagingPath.isNullOrBlank()) {
                            runCatching { File(stagingPath).writeBytes(updatedBytes) }
                        }
                    }
                    val encoded = if (target.localStagingPath.isNullOrBlank()) {
                        Base64.encodeToString(updatedBytes, Base64.NO_WRAP)
                    } else {
                        ""
                    }
                    appViewModel.updateUploader { cur ->
                        cur.copy(
                            entries = cur.entries.map {
                                if (it.path == target.path) it.copy(contentBase64 = encoded, size = updatedBytes.size.toLong())
                                else it
                            },
                            totalStagedBytes = cur.entries.sumOf {
                                if (it.path == target.path) updatedBytes.size.toLong() else it.size
                            }
                        )
                    }
                    stagedEditorPayload = null
                    toastController.showSuccess("Berkas staging ${target.path} diperbarui")
                }
            }
        )
    }

    // Streaming-safe Inspector for Large Files (> 6 MB)
    if (largeBinaryEntryToInspect != null) {
        val target = largeBinaryEntryToInspect!!
        val isZipOrApk = target.path.endsWith(".zip", true) ||
            target.path.endsWith(".apk", true) ||
            target.path.endsWith(".jar", true)
        var innerArchiveList by remember(target) { mutableStateOf<List<ZipInspectEntry>>(emptyList()) }

        LaunchedEffect(target) {
            val stagingPath = target.localStagingPath
            if (isZipOrApk && !stagingPath.isNullOrBlank()) {
                innerArchiveList = withContext(Dispatchers.IO) {
                    ZipExtractor.inspectZipFile(File(stagingPath))
                }
            }
        }

        AlertDialog(
            onDismissRequest = { largeBinaryEntryToInspect = null },
            title = { Text("Inspektur Berkas Besar", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.path, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                    ThinHighlightText("Ukuran: ${ZipExtractor.formatSize(target.size)} · Mode Streaming Disk (aman tanpa muat penuh ke RAM)")
                    if (isZipOrApk && innerArchiveList.isNotEmpty()) {
                        ThinHighlightText("Daftar isi arsip (${innerArchiveList.size} entri):")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState())
                                .background(palette.cream, RoundedCornerShape(10.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            innerArchiveList.take(200).forEach { entry ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                    Text(ZipExtractor.formatSize(entry.size), fontSize = 10.sp, color = palette.textMuted)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { largeBinaryEntryToInspect = null }, colors = ButtonDefaults.buttonColors(containerColor = palette.dark)) {
                    Text("Tutup")
                }
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = palette.cardBg
        )
    }

    // Modal: Confirmation for Single Background Push
    if (showCommitConfirmDialog) {
        val targetName = if (state.repoMode == "new") normalizedRepoName else state.selectedExistingRepo?.fullName ?: "repo"
        UniversalConfirmDialog(
            title = "Konfirmasi Background Batch Push",
            message = "Push ${chosenEntries.size} berkas ke $targetName (branch: ${state.branchName}) via WorkManager & WakeLock anti-putus?",
            confirmText = "Push Sekarang",
            onConfirm = { executeBackgroundPush() },
            onDismiss = { showCommitConfirmDialog = false }
        )
    }

    // Modal: Confirmation for Sequential Split Batch Push
    if (showSplitCommitConfirmDialog) {
        val activeParts = state.splitParts.filter { (partStatsByIndex[it.partIndex]?.first ?: 0) > 0 }
        val summaryLines = activeParts.joinToString("\n") { p ->
            val st = partStatsByIndex[p.partIndex] ?: (0 to 0L)
            val repoLabel = if (p.repoMode == "new") p.repoName else (p.selectedExistingRepo?.fullName ?: state.selectedExistingRepo?.fullName ?: "-")
            "• Bagian ${p.partIndex}: ${st.first} file (${ZipExtractor.formatSize(st.second)}) -> $repoLabel [${p.branchName}]"
        }
        UniversalConfirmDialog(
            title = "Konfirmasi Split Batch Berurutan",
            message = "WorkManager akan mem-push ${activeParts.size} bagian secara berurutan (Bagian 1 selesai baru lanjut Bagian 2):\n\n$summaryLines",
            confirmText = "Jalankan Berurutan",
            onConfirm = { executeSplitBackgroundPush() },
            onDismiss = { showSplitCommitConfirmDialog = false }
        )
    }

    // Success dialog
    if (state.lastSuccessResult != null) {
        val res = state.lastSuccessResult!!
        AlertDialog(
            onDismissRequest = { appViewModel.updateUploader { it.copy(lastSuccessResult = null) } },
            title = {
                Text(
                    text = "Commit Sukses! ⚡",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = palette.dark
                )
            },
            text = {
                Column {
                    Text("Berhasil mengirim ${res.fileCount} file ke ${res.fullName}.", fontSize = 13.sp, color = palette.dark)
                    Spacer(modifier = Modifier.height(6.dp))
                    ThinHighlightText("Commit SHA: ${res.commitSha?.take(8) ?: "unknown"}")
                    Spacer(modifier = Modifier.height(6.dp))
                    ThinHighlightText("Transaksi background atomic tree selesai & dicatat ke SQLite.")
                }
            },
            confirmButton = {
                Button(
                    onClick = { appViewModel.updateUploader { it.copy(lastSuccessResult = null) } },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Selesai")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        appViewModel.updateUploader { it.copy(lastSuccessResult = null) }
                        onNavigate(Screen.RepoExplorer)
                    }
                ) {
                    Text("Lihat di File Manager", color = palette.rose)
                }
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = palette.cardBg
        )
    }
}

@Composable
private fun SplitBatchPartCard(
    part: SplitBatchPart,
    fileCount: Int,
    totalBytes: Long,
    existingRepos: List<com.example.xiyu.data.model.GitHubRepo>,
    canRemove: Boolean,
    onUpdate: ((SplitBatchPart) -> SplitBatchPart) -> Unit,
    onRemove: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.cream.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("split_part_card_${part.partIndex}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThinHighlightBadge("Bagian ${part.partIndex}", badgeColor = palette.dark)
                    ThinHighlightText("$fileCount file (${ZipExtractor.formatSize(totalBytes)})", color = palette.rose)
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("remove_split_part_${part.partIndex}")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Hapus Bagian ${part.partIndex}", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = part.repoMode == "new",
                    onClick = { onUpdate { it.copy(repoMode = "new") } },
                    label = { Text("Repo Baru", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream)
                )
                FilterChip(
                    selected = part.repoMode == "existing",
                    onClick = { onUpdate { it.copy(repoMode = "existing") } },
                    label = { Text("Repo Yang Ada", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = palette.dark, selectedLabelColor = palette.cream)
                )
            }

            if (part.repoMode == "new") {
                OutlinedTextField(
                    value = part.repoName,
                    onValueChange = { v -> onUpdate { it.copy(repoName = v) } },
                    label = { Text("Nama Repo Baru Bagian ${part.partIndex}") },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Privasi:", fontSize = 11.sp, color = palette.textMuted)
                    FilterChip(
                        selected = part.isPrivate,
                        onClick = { onUpdate { it.copy(isPrivate = true) } },
                        label = { Text("Private", fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = !part.isPrivate,
                        onClick = { onUpdate { it.copy(isPrivate = false) } },
                        label = { Text("Public", fontSize = 10.sp) }
                    )
                }
            } else {
                SearchableDropdownField(
                    title = "Pilih Repo Bagian ${part.partIndex}",
                    items = existingRepos,
                    selectedItem = part.selectedExistingRepo,
                    selectedDisplayText = part.selectedExistingRepo?.fullName ?: "Pilih repositori…",
                    itemLabel = { it.fullName },
                    itemSubtitle = { "Default: ${it.defaultBranch}" },
                    itemBadge = { if (it.isPrivate) "Private" else "Public" },
                    leadingIcon = Icons.Default.Folder,
                    searchPlaceholder = "🔍 Cari repositori...",
                    onSelect = { repo ->
                        onUpdate { it.copy(selectedExistingRepo = repo, branchName = repo.defaultBranch) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "split_part_repo_dropdown_${part.partIndex}"
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = part.branchName,
                    onValueChange = { v -> onUpdate { it.copy(branchName = v) } },
                    label = { Text("Branch") },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.weight(0.42f)
                )
                OutlinedTextField(
                    value = part.commitMessage,
                    onValueChange = { v -> onUpdate { it.copy(commitMessage = v) } },
                    label = { Text("Commit Message") },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier.weight(0.58f)
                )
            }
        }
    }
}

@Composable
private fun SourceTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = LocalKruzenPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) palette.dark else palette.cream,
        border = if (isSelected) null else BorderStroke(1.dp, palette.border),
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) palette.accent else palette.rose,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSelected) palette.cream else palette.dark
            )
        }
    }
}

@Composable
private fun OptionChip(label: String, onClick: () -> Unit) {
    val palette = LocalKruzenPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = palette.palePink,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.dark,
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp)
        )
    }
}

private fun createEntry(path: String, text: String): FileEntry {
    val bytes = text.toByteArray(Charsets.UTF_8)
    val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
    return FileEntry(
        path = path,
        contentBase64 = base64,
        size = bytes.size.toLong(),
        isSelected = true
    )
}

private fun addGeneratedFiles(
    files: List<FileEntry>,
    repoName: String,
    description: String,
    readme: String,
    license: String,
    gitignore: String
): List<FileEntry> {
    val result = files.toMutableList()
    if (readme != "none" && files.none { it.path.equals("README.md", ignoreCase = true) }) {
        val content = "# $repoName\n\n${description.ifEmpty { "Managed with kruzenlab-uploader ⚡" }}\n"
        result.add(createEntry("README.md", content))
    }
    if (license != "None" && files.none { it.path.equals("LICENSE", ignoreCase = true) }) {
        val text = "MIT License\n\nCopyright (c) 2026 KruzenLab / DEV BAGJA\n\nPermission is hereby granted, free of charge..."
        result.add(createEntry("LICENSE", text))
    }
    if (gitignore != "None" && files.none { it.path == ".gitignore" }) {
        val template = when (gitignore) {
            "Java / Gradle" -> ".gradle/\nbuild/\n*.class\n.idea/\n"
            "Python" -> "__pycache__/\n*.py[cod]\n.venv/\nvenv/\n"
            else -> "node_modules/\n.env\ndist/\nbuild/\n"
        }
        result.add(createEntry(".gitignore", template))
    }
    return result
}
