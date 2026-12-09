package com.example.xiyu

import android.content.ClipData
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.xiyu.data.model.FileEntry
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.theme.*
import com.example.xiyu.util.ExplorerSortMode
import com.example.xiyu.util.RepoTreeUtils
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class StagingFolderRow(
    val fullPath: String,
    val name: String,
    val fileCount: Int,
    val selectedCount: Int,
    val totalBytes: Long,
    val allSelected: Boolean,
    val hasModified: Boolean
)

private sealed interface StagingTreeNode {
    val key: String
    val depth: Int

    data class FolderNode(
        override val key: String,
        val fullPath: String,
        val name: String,
        override val depth: Int,
        val fileCount: Int,
        val selectedCount: Int,
        val totalBytes: Long,
        val allSelected: Boolean,
        val isExpanded: Boolean
    ) : StagingTreeNode

    data class FileNode(
        override val key: String,
        val entry: FileEntry,
        val displayName: String,
        override val depth: Int
    ) : StagingTreeNode
}

class StagingFilesActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_PATH = "extra_initial_path"
        const val EXTRA_INITIAL_VIEW_MODE = "extra_initial_view_mode"
        const val VIEW_MODE_DIR = "DIR"
        const val VIEW_MODE_TREE = "TREE"
        const val VIEW_MODE_ALL = "ALL"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialPath = intent?.getStringExtra(EXTRA_INITIAL_PATH)?.trim('/') ?: ""
        val initialViewMode = intent?.getStringExtra(EXTRA_INITIAL_VIEW_MODE)
            ?.takeIf { it in setOf(VIEW_MODE_DIR, VIEW_MODE_TREE, VIEW_MODE_ALL) }
            ?: VIEW_MODE_DIR

        setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val toastController = remember { ToastController() }

            val appViewModel = remember { AppStateViewModel(application) }
            LaunchedEffect(Unit) {
                appViewModel.reloadStagedFilesFromDb()
            }

            // Single Source of Truth directly from shared SQLite staging table
            val entries by appViewModel.repository.dbHelper.stagedFiles.collectAsState()
            val modifiedPaths by appViewModel.repository.dbHelper.modifiedStagedPaths.collectAsState()
            val appConfig by appViewModel.repository.dbHelper.configState.collectAsState()

            var currentPath by remember { mutableStateOf(initialPath) }
            var viewMode by remember { mutableStateOf(initialViewMode) }
            var searchQuery by remember { mutableStateOf("") }
            var categoryFilter by remember { mutableStateOf("ALL") } // ALL, CODE, IMAGE, MEDIA, OTHER, LARGE
            var selectionFilter by remember { mutableStateOf("ALL") } // ALL, SELECTED, UNSELECTED
            var sortMode by remember { mutableStateOf(ExplorerSortMode.FOLDER_FIRST) }
            var expandedTreeFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
            var treeInitialized by remember { mutableStateOf(false) }
            var stagingProgress by remember { mutableStateOf(OperationProgressState()) }
            var pendingExportFolderPath by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(entries) {
                if (!treeInitialized && entries.isNotEmpty()) {
                    // Expand top-level folders initially in Directory Tree mode
                    val topFolders = entries.mapNotNull { e ->
                        val clean = e.path.replace("\\", "/").trimStart('/')
                        if (clean.contains('/')) clean.substringBefore('/') else null
                    }.toSet()
                    expandedTreeFolders = topFolders
                    treeInitialized = true
                }
            }

            // Dialog / Sheet states
            var inspectTargetEntry by remember { mutableStateOf<FileEntry?>(null) }
            var editTargetEntry by remember { mutableStateOf<Pair<FileEntry, ByteArray>?>(null) }
            var imagePreviewEntry by remember { mutableStateOf<FileEntry?>(null) }
            var mediaPreviewEntry by remember { mutableStateOf<FileEntry?>(null) }
            var showNewFolderDialog by remember { mutableStateOf(false) }
            var showNewFileDialog by remember { mutableStateOf(false) }
            var showFabMenu by remember { mutableStateOf(false) }
            var itemToRename by remember { mutableStateOf<FileEntry?>(null) }
            var itemToCopy by remember { mutableStateOf<FileEntry?>(null) }
            var itemToMove by remember { mutableStateOf<FileEntry?>(null) }
            var folderToDelete by remember { mutableStateOf<StagingFolderRow?>(null) }

            BackHandler(enabled = viewMode == VIEW_MODE_DIR && currentPath.isNotBlank()) {
                currentPath = if (currentPath.contains('/')) currentPath.substringBeforeLast('/') else ""
            }

            // Launchers with 0–100% deterministic progress
            val exportSingleFileLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri: Uri? ->
                val entry = inspectTargetEntry
                if (uri != null && entry != null) {
                    scope.launch {
                        val fileName = entry.path.substringAfterLast('/')
                        stagingProgress = OperationProgressState(true, "Menyiapkan ekspor $fileName...", 15)
                        toastController.showProgress("Mengekspor $fileName...", 15)
                        val success = withContext(Dispatchers.IO) {
                            try {
                                val bytes = readEntryBytes(entry)
                                val total = bytes.size.coerceAtLeast(1)
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    var offset = 0
                                    val chunk = 16 * 1024
                                    while (offset < bytes.size) {
                                        val count = minOf(chunk, bytes.size - offset)
                                        os.write(bytes, offset, count)
                                        offset += count
                                        val pct = ProgressMath.fractionPercent(offset, total, 20, 98)
                                        stagingProgress = OperationProgressState(true, "Menulis $fileName...", pct, ZipExtractor.formatSize(offset.toLong()))
                                        toastController.showProgress("Mengekspor $fileName...", pct)
                                    }
                                } != null
                            } catch (_: Exception) {
                                false
                            }
                        }
                        stagingProgress = OperationProgressState()
                        if (success) {
                            toastController.showSuccess("$fileName berhasil diexport!")
                        } else {
                            toastController.showError("Gagal export berkas")
                        }
                    }
                }
            }

            val exportAllZipLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/zip")
            ) { uri: Uri? ->
                if (uri != null) {
                    scope.launch {
                        stagingProgress = OperationProgressState(true, "Mengemas semua berkas ke ZIP...", 2)
                        toastController.showProgress("Mengemas semua berkas ZIP...", 2)
                        val exportedCount = withContext(Dispatchers.IO) {
                            try {
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    RepoTreeUtils.writeStagingFolderZip(
                                        entries = entries,
                                        folderPrefix = "",
                                        outputStream = os,
                                        readBytes = { readEntryBytes(it) },
                                        onProgress = { processed, total, pct, path ->
                                            val label = "Mengemas ZIP ($processed/$total)..."
                                            stagingProgress = OperationProgressState(true, label, pct, path)
                                            toastController.showProgress(label, pct, path)
                                        }
                                    )
                                } ?: -1
                            } catch (_: Exception) {
                                -1
                            }
                        }
                        stagingProgress = OperationProgressState()
                        if (exportedCount >= 0) {
                            toastController.showSuccess("Semua file staging ($exportedCount) berhasil diexport sebagai ZIP!")
                        } else {
                            toastController.showError("Gagal export ZIP staging")
                        }
                    }
                }
            }

            val exportFolderZipLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/zip")
            ) { uri: Uri? ->
                val targetFolder = pendingExportFolderPath
                pendingExportFolderPath = null
                if (uri != null && !targetFolder.isNullOrBlank()) {
                    scope.launch {
                        val folderLabel = targetFolder.substringAfterLast('/')
                        stagingProgress = OperationProgressState(true, "Mengemas folder $folderLabel.zip...", 2)
                        toastController.showProgress("Mengemas folder $folderLabel...", 2)
                        val exportedCount = withContext(Dispatchers.IO) {
                            try {
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    RepoTreeUtils.writeStagingFolderZip(
                                        entries = entries,
                                        folderPrefix = targetFolder,
                                        outputStream = os,
                                        readBytes = { readEntryBytes(it) },
                                        onProgress = { processed, total, pct, path ->
                                            val label = "Mengemas $folderLabel ($processed/$total)..."
                                            stagingProgress = OperationProgressState(true, label, pct, path)
                                            toastController.showProgress(label, pct, path)
                                        }
                                    )
                                } ?: -1
                            } catch (_: Exception) {
                                -1
                            }
                        }
                        stagingProgress = OperationProgressState()
                        if (exportedCount >= 0) {
                            toastController.showSuccess("Folder $folderLabel ($exportedCount berkas) berhasil diexport ke ZIP!")
                        } else {
                            toastController.showError("Gagal export ZIP folder $folderLabel")
                        }
                    }
                }
            }

            fun openEntryViewer(entry: FileEntry) {
                val ext = entry.path.substringAfterLast('.', "").lowercase()
                val isImage = ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp")
                val isMedia = ext in setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "m4a", "aac")
                if (isImage) {
                    imagePreviewEntry = entry
                } else if (isMedia) {
                    mediaPreviewEntry = entry
                } else {
                    scope.launch {
                        val bytes = withContext(Dispatchers.IO) { readEntryBytes(entry) }
                        editTargetEntry = entry to bytes
                    }
                }
            }

            val hasActiveFilter = searchQuery.isNotBlank() || categoryFilter != "ALL" || selectionFilter != "ALL"

            val matchingEntries = remember(entries, searchQuery, categoryFilter, selectionFilter) {
                val q = searchQuery.trim()
                entries.filter { entry ->
                    val cleanPath = entry.path.replace("\\", "/").trimStart('/')
                    val fileName = cleanPath.substringAfterLast('/')
                    val ext = if (fileName.contains('.')) fileName.substringAfterLast('.', "").lowercase() else ""
                    val matchesCategory = when (categoryFilter) {
                        "CODE" -> ext in setOf(
                            "kt", "java", "ts", "tsx", "js", "jsx", "json", "yml", "yaml", "xml",
                            "md", "gradle", "kts", "properties", "sh", "txt", "html", "css", "scss",
                            "smali", "gitignore", "env", "pro", "toml", "py", "rb", "go", "rs", "c", "cpp", "h"
                        ) || fileName.startsWith(".") || !fileName.contains('.')
                        "IMAGE" -> ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp", "ico")
                        "MEDIA" -> ext in setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "m4a", "aac")
                        "OTHER" -> ext in setOf("zip", "apk", "jar", "aab", "dex", "so", "bin", "pdf", "ttf", "otf", "woff", "woff2")
                        "LARGE" -> entry.size >= 1024L * 1024L
                        else -> true
                    }
                    val matchesSelection = when (selectionFilter) {
                        "SELECTED" -> entry.isSelected
                        "UNSELECTED" -> !entry.isSelected
                        else -> true
                    }
                    val matchesQuery = q.isEmpty() || cleanPath.contains(q, ignoreCase = true)
                    matchesCategory && matchesSelection && matchesQuery
                }
            }

            // Synthesize child folders and direct files for Active Directory view (sorted by sortMode)
            val directoryFolders = remember(entries, currentPath, modifiedPaths, hasActiveFilter, sortMode) {
                if (hasActiveFilter) {
                    emptyList()
                } else {
                    val prefix = if (currentPath.isBlank()) "" else "${currentPath.trim('/')}/"
                    val grouped = linkedMapOf<String, MutableList<FileEntry>>()
                    entries.forEach { entry ->
                        val clean = entry.path.replace("\\", "/").trimStart('/')
                        if (prefix.isEmpty() || clean.startsWith(prefix)) {
                            val remainder = if (prefix.isEmpty()) clean else clean.removePrefix(prefix)
                            if (remainder.contains('/')) {
                                val childName = remainder.substringBefore('/')
                                if (childName.isNotBlank()) {
                                    grouped.getOrPut(childName) { mutableListOf() }.add(entry)
                                }
                            }
                        }
                    }
                    val mapped = grouped.entries.map { (folderName, items) ->
                        val fullFolder = if (currentPath.isBlank()) folderName else "$currentPath/$folderName"
                        val selectedCount = items.count { it.isSelected }
                        StagingFolderRow(
                            fullPath = fullFolder,
                            name = folderName,
                            fileCount = items.size,
                            selectedCount = selectedCount,
                            totalBytes = items.sumOf { it.size },
                            allSelected = items.isNotEmpty() && selectedCount == items.size,
                            hasModified = items.any { it.path in modifiedPaths }
                        )
                    }
                    when (sortMode) {
                        ExplorerSortMode.SIZE_DESC -> mapped.sortedWith(compareByDescending<StagingFolderRow> { it.totalBytes }.thenBy { it.name.lowercase() })
                        ExplorerSortMode.SIZE_ASC -> mapped.sortedWith(compareBy<StagingFolderRow> { it.totalBytes }.thenBy { it.name.lowercase() })
                        else -> mapped.sortedBy { it.name.lowercase() }
                    }
                }
            }

            val directFilesInCurrentDir = remember(matchingEntries, currentPath, viewMode, hasActiveFilter, sortMode) {
                val base = if (viewMode == VIEW_MODE_ALL || hasActiveFilter) {
                    matchingEntries
                } else {
                    val normCurrent = currentPath.trim('/')
                    matchingEntries.filter { entry ->
                        val clean = entry.path.replace("\\", "/").trimStart('/')
                        val parent = if (clean.contains('/')) clean.substringBeforeLast('/') else ""
                        parent == normCurrent
                    }
                }
                when (sortMode) {
                    ExplorerSortMode.SIZE_DESC -> base.sortedWith(compareByDescending<FileEntry> { it.size }.thenBy { it.path.lowercase() })
                    ExplorerSortMode.SIZE_ASC -> base.sortedWith(compareBy<FileEntry> { it.size }.thenBy { it.path.lowercase() })
                    ExplorerSortMode.NAME_ASC -> base.sortedBy { it.path.substringAfterLast('/').lowercase() }
                    ExplorerSortMode.FOLDER_FIRST -> {
                        if (viewMode == VIEW_MODE_ALL || hasActiveFilter) base.sortedBy { it.path.lowercase() }
                        else base.sortedBy { it.path.substringAfterLast('/').lowercase() }
                    }
                }
            }

            // Collect all unique folder paths in project for Tree Expand All & Kerangka Direktori
            val allFolderPaths = remember(matchingEntries) {
                val set = sortedSetOf<String>()
                matchingEntries.forEach { entry ->
                    val parts = entry.path.replace("\\", "/").trimStart('/').split('/')
                    var acc = ""
                    for (i in 0 until parts.size - 1) {
                        acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                        set.add(acc)
                    }
                }
                set.toSet()
            }

            val treeNodes = remember(matchingEntries, expandedTreeFolders, viewMode) {
                if (viewMode != VIEW_MODE_TREE) emptyList()
                else buildDirectoryTreeNodes(matchingEntries, expandedTreeFolders)
            }

            val chosenCount = entries.count { it.isSelected }
            val chosenBytes = entries.filter { it.isSelected }.sumOf { it.size }
            val totalAllBytes = entries.sumOf { it.size }
            val pathSegments = if (currentPath.isBlank()) emptyList() else currentPath.split('/').filter { it.isNotBlank() }

            CompositionLocalProvider(LocalToastController provides toastController) {
                XIYUUploaderTheme(themeSettings = appConfig.themeSettings) {
                    val palette = LocalKruzenPalette.current
                    val tokens = LocalKruzenUiTokens.current

                    val barContainer = if (tokens.isGlass) palette.cardBg.copy(alpha = 0.90f) else palette.dark
                    val barContent = if (tokens.isGlass) palette.dark else palette.cream

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = if (tokens.isGlass) Color.Transparent else palette.cream
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            KruzenGlassBackdrop()

                            Scaffold(
                                containerColor = if (tokens.isGlass) Color.Transparent else palette.cream,
                                topBar = {
                                    Surface(
                                        color = barContainer,
                                        border = if (tokens.isGlass) BorderStroke(1.dp, palette.border) else null,
                                        tonalElevation = if (tokens.isGlass) 0.dp else 4.dp
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .statusBarsPadding()
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    IconButton(onClick = { finish() }) {
                                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = barContent)
                                                    }
                                                    Column {
                                                        Text(
                                                            text = "FILE MANAGER & STAGING WORKSPACE",
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = palette.accent,
                                                            letterSpacing = 1.1.sp
                                                        )
                                                        Text(
                                                            text = "SQLite Unrestricted Staging (${entries.size} file)",
                                                            fontSize = 15.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = barContent,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }

                                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    IconButton(
                                                        onClick = {
                                                            if (entries.isEmpty()) {
                                                                toastController.showError("Staging kosong")
                                                            } else {
                                                                exportAllZipLauncher.launch("kruzen_staging_${System.currentTimeMillis()}.zip")
                                                            }
                                                        }
                                                    ) {
                                                        Icon(Icons.Default.Archive, contentDescription = "Export All ZIP", tint = barContent)
                                                    }
                                                    IconButton(onClick = { showNewFolderDialog = true }) {
                                                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = barContent)
                                                    }
                                                    IconButton(onClick = { showNewFileDialog = true }) {
                                                        Icon(Icons.Default.NoteAdd, contentDescription = "New File", tint = barContent)
                                                    }
                                                }
                                            }

                                            // Breadcrumb bar (only shown in Per Direktori mode)
                                            if (viewMode == VIEW_MODE_DIR) {
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(barContent.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .horizontalScroll(rememberScrollState()),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        TextButton(
                                                            onClick = { currentPath = "" },
                                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                            modifier = Modifier.height(28.dp)
                                                        ) {
                                                            Text(
                                                                "root",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (currentPath.isBlank()) palette.accent else barContent
                                                            )
                                                        }
                                                        var accum = ""
                                                        pathSegments.forEach { seg ->
                                                            accum = if (accum.isBlank()) seg else "$accum/$seg"
                                                            val target = accum
                                                            Text("/", fontSize = 11.sp, color = barContent.copy(alpha = 0.5f))
                                                            TextButton(
                                                                onClick = { currentPath = target },
                                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                                modifier = Modifier.height(28.dp)
                                                            ) {
                                                                Text(
                                                                    seg,
                                                                    fontSize = 11.sp,
                                                                    fontWeight = if (currentPath == target) FontWeight.Bold else FontWeight.Normal,
                                                                    color = if (currentPath == target) palette.accent else barContent
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (currentPath.isNotBlank()) {
                                                        IconButton(
                                                            onClick = {
                                                                pendingExportFolderPath = currentPath
                                                                val base = currentPath.substringAfterLast('/')
                                                                exportFolderZipLauncher.launch("$base.zip")
                                                            },
                                                            modifier = Modifier
                                                                .size(28.dp)
                                                                .testTag("staging_export_active_folder_zip_btn")
                                                        ) {
                                                            Icon(
                                                                Icons.Default.FolderZip,
                                                                contentDescription = "Ekspor Folder Ini sebagai ZIP",
                                                                tint = palette.accent,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                bottomBar = {
                                    Surface(
                                        color = barContainer,
                                        border = if (tokens.isGlass) BorderStroke(1.dp, palette.border) else null,
                                        tonalElevation = if (tokens.isGlass) 0.dp else 8.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .navigationBarsPadding()
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "$chosenCount file terpilih (${ZipExtractor.formatSize(chosenBytes)})",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = barContent
                                                )
                                                ThinHighlightText(
                                                    text = "Total staged: ${entries.size} berkas (${ZipExtractor.formatSize(totalAllBytes)})",
                                                    color = barContent.copy(alpha = 0.72f)
                                                )
                                            }

                                            Spacer(modifier = Modifier.width(8.dp))

                                            Button(
                                                onClick = {
                                                    appViewModel.reloadStagedFilesFromDb()
                                                    toastController.showSuccess("Staging disinkronkan ke Uploader ($chosenCount file siap push)")
                                                    finish()
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier.testTag("apply_and_return_btn")
                                            ) {
                                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Terapkan & Kembali", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                },
                                floatingActionButton = {
                                    Box {
                                        FloatingActionButton(
                                            onClick = { showFabMenu = true },
                                            containerColor = palette.accent,
                                            contentColor = palette.dark,
                                            modifier = Modifier.testTag("staging_fab_btn")
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = "Buat File atau Folder")
                                        }
                                        DropdownMenu(
                                            expanded = showFabMenu,
                                            onDismissRequest = { showFabMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Buat Berkas Baru") },
                                                leadingIcon = { Icon(Icons.Default.NoteAdd, null) },
                                                onClick = {
                                                    showFabMenu = false
                                                    showNewFileDialog = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Buat Folder Baru") },
                                                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) },
                                                onClick = {
                                                    showFabMenu = false
                                                    showNewFolderDialog = true
                                                }
                                            )
                                        }
                                    }
                                }
                            ) { innerPadding ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .background(if (tokens.isGlass) Color.Transparent else palette.cream)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OperationProgressCard(
                                        progress = stagingProgress,
                                        testTagName = "staging_operation_progress"
                                    )

                                    // View Mode Switcher: Per Direktori | Kerangka Direktori | Semua Berkas
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf(
                                            Triple(VIEW_MODE_DIR, "Per Direktori", Icons.Default.FolderOpen),
                                            Triple(VIEW_MODE_TREE, "Kerangka Direktori", Icons.Default.AccountTree),
                                            Triple(VIEW_MODE_ALL, "Semua Berkas (${entries.size})", Icons.Default.ViewList)
                                        ).forEach { (modeKey, modeLabel, modeIcon) ->
                                            FilterChip(
                                                selected = viewMode == modeKey,
                                                onClick = { viewMode = modeKey },
                                                leadingIcon = {
                                                    Icon(modeIcon, contentDescription = null, modifier = Modifier.size(14.dp))
                                                },
                                                label = { Text(modeLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = palette.dark,
                                                    selectedLabelColor = palette.cream,
                                                    selectedLeadingIconColor = palette.accent
                                                ),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.testTag("staging_mode_$modeKey")
                                            )
                                        }
                                    }

                                    // Search & Quick Select / Deselect / Delete Selected Bar
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            placeholder = { Text("🔍 Cari file (.env, .gitignore, src/)...", fontSize = 11.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            trailingIcon = {
                                                if (searchQuery.isNotEmpty()) {
                                                    IconButton(onClick = { searchQuery = "" }) {
                                                        Icon(Icons.Default.Clear, contentDescription = "Bersihkan cari", modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )

                                        TextButton(
                                            onClick = {
                                                appViewModel.setAllStagedSelected(true)
                                                toastController.showSuccess("Semua ${entries.size} file dipilih")
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                        ) {
                                            Text("Semua", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = palette.rose)
                                        }
                                        TextButton(
                                            onClick = {
                                                appViewModel.setAllStagedSelected(false)
                                                toastController.showSuccess("Pilihan dibersihkan")
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                        ) {
                                            Text("Batal", fontSize = 10.5.sp, color = palette.textMuted)
                                        }
                                    }

                                    // Category, Size, Selection & Sort Filter Chips
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "ALL" to "Semua",
                                            "CODE" to "Kode/Teks",
                                            "IMAGE" to "Gambar",
                                            "MEDIA" to "Media",
                                            "LARGE" to "Besar >1MB",
                                            "OTHER" to "Lainnya"
                                        ).forEach { (k, lbl) ->
                                            FilterChip(
                                                selected = categoryFilter == k,
                                                onClick = { categoryFilter = k },
                                                label = { Text(lbl, fontSize = 10.sp) },
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                        }
                                        VerticalDivider(modifier = Modifier.height(28.dp).align(Alignment.CenterVertically))
                                        listOf(
                                            "ALL" to "Status: Semua",
                                            "SELECTED" to "Terpilih ($chosenCount)",
                                            "UNSELECTED" to "Belum (${entries.size - chosenCount})"
                                        ).forEach { (k, lbl) ->
                                            FilterChip(
                                                selected = selectionFilter == k,
                                                onClick = { selectionFilter = k },
                                                label = { Text(lbl, fontSize = 10.sp) },
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                        }
                                        VerticalDivider(modifier = Modifier.height(28.dp).align(Alignment.CenterVertically))
                                        ExplorerSortMode.entries.forEach { mode ->
                                            FilterChip(
                                                selected = sortMode == mode,
                                                onClick = { sortMode = mode },
                                                label = { Text(mode.label, fontSize = 10.sp) },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.testTag("staging_sort_${mode.key}")
                                            )
                                        }
                                    }

                                    // Tree Expand/Collapse bar when in Kerangka Direktori mode
                                    if (viewMode == VIEW_MODE_TREE && entries.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            ThinHighlightText(
                                                text = "Kerangka: ${allFolderPaths.size} folder · ${matchingEntries.size} berkas",
                                                color = palette.textMuted
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                TextButton(
                                                    onClick = { expandedTreeFolders = allFolderPaths },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text("Buka Semua", fontSize = 10.sp, color = palette.rose, fontWeight = FontWeight.SemiBold)
                                                }
                                                TextButton(
                                                    onClick = { expandedTreeFolders = emptySet() },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text("Tutup Semua", fontSize = 10.sp, color = palette.textMuted)
                                                }
                                            }
                                        }
                                    }

                                    // Main Content List
                                    val isEmptyCurrentView = when (viewMode) {
                                        VIEW_MODE_TREE -> treeNodes.isEmpty()
                                        VIEW_MODE_ALL -> directFilesInCurrentDir.isEmpty()
                                        else -> directoryFolders.isEmpty() && directFilesInCurrentDir.isEmpty()
                                    }

                                    if (entries.isEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = palette.rose, modifier = Modifier.size(48.dp))
                                                Text("Belum ada berkas di Staging.", fontWeight = FontWeight.Bold, color = palette.dark)
                                                ThinHighlightText("Pilih ZIP/Folder di Uploader atau ketuk tombol + untuk membuat berkas baru.")
                                            }
                                        }
                                    } else if (isEmptyCurrentView) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Icon(Icons.Default.SearchOff, contentDescription = null, tint = palette.rose, modifier = Modifier.size(44.dp))
                                                Text("Tidak ada berkas yang cocok pada filter ini.", fontWeight = FontWeight.Medium, color = palette.dark)
                                                if (currentPath.isNotBlank() && viewMode == VIEW_MODE_DIR) {
                                                    OutlinedButton(onClick = { currentPath = "" }) {
                                                        Text("Kembali ke root", fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            contentPadding = PaddingValues(bottom = 88.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (viewMode == VIEW_MODE_TREE) {
                                                items(treeNodes, key = { it.key }) { node ->
                                                    when (node) {
                                                        is StagingTreeNode.FolderNode -> {
                                                            Surface(
                                                                shape = RoundedCornerShape(12.dp),
                                                                color = palette.cardBg,
                                                                border = BorderStroke(0.75.dp, palette.border),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(start = (node.depth * 14).dp)
                                                                    .clickable {
                                                                        expandedTreeFolders = if (node.isExpanded) {
                                                                            expandedTreeFolders - node.fullPath
                                                                        } else {
                                                                            expandedTreeFolders + node.fullPath
                                                                        }
                                                                    }
                                                            ) {
                                                                Row(
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                                    verticalAlignment = Alignment.CenterVertically
                                                                ) {
                                                                    Icon(
                                                                        imageVector = if (node.isExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                                                                        contentDescription = null,
                                                                        tint = palette.dark,
                                                                        modifier = Modifier.size(18.dp)
                                                                    )
                                                                    Spacer(modifier = Modifier.width(4.dp))
                                                                    Checkbox(
                                                                        checked = node.allSelected,
                                                                        onCheckedChange = { checked ->
                                                                            appViewModel.toggleStagedFolderSelection(node.fullPath, checked)
                                                                        },
                                                                        modifier = Modifier.size(22.dp)
                                                                    )
                                                                    Spacer(modifier = Modifier.width(8.dp))
                                                                    Icon(Icons.Default.Folder, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp))
                                                                    Spacer(modifier = Modifier.width(8.dp))
                                                                    Column(modifier = Modifier.weight(1f)) {
                                                                        Text(
                                                                            text = "${node.name}/",
                                                                            fontFamily = FontFamily.Monospace,
                                                                            fontSize = 12.sp,
                                                                            fontWeight = FontWeight.Bold,
                                                                            color = palette.dark,
                                                                            maxLines = 1,
                                                                            overflow = TextOverflow.Ellipsis
                                                                        )
                                                                        ThinHighlightText("${node.selectedCount}/${node.fileCount} file · ${ZipExtractor.formatSize(node.totalBytes)}")
                                                                    }
                                                                    IconButton(
                                                                        onClick = {
                                                                            pendingExportFolderPath = node.fullPath
                                                                            exportFolderZipLauncher.launch("${node.name}.zip")
                                                                        },
                                                                        modifier = Modifier
                                                                            .size(30.dp)
                                                                            .testTag("staging_tree_folder_zip_${node.name}")
                                                                    ) {
                                                                        Icon(
                                                                            Icons.Default.FolderZip,
                                                                            contentDescription = "Ekspor Folder sebagai ZIP",
                                                                            tint = palette.rose,
                                                                            modifier = Modifier.size(16.dp)
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                        is StagingTreeNode.FileNode -> {
                                                            StagingFileItemCard(
                                                                entry = node.entry,
                                                                titleOverride = node.displayName,
                                                                indentDp = node.depth * 14,
                                                                isModified = node.entry.path in modifiedPaths,
                                                                palette = palette,
                                                                onToggleSelect = { checked ->
                                                                    appViewModel.toggleStagedEntrySelection(node.entry.path, checked)
                                                                },
                                                                onOpenDefault = { openEntryViewer(node.entry) },
                                                                onOpenCodeEditor = {
                                                                    scope.launch {
                                                                        val bytes = withContext(Dispatchers.IO) { readEntryBytes(node.entry) }
                                                                        editTargetEntry = node.entry to bytes
                                                                    }
                                                                },
                                                                onOpenImagePreview = { imagePreviewEntry = node.entry },
                                                                onOpenMediaPreview = { mediaPreviewEntry = node.entry },
                                                                onInspect = { inspectTargetEntry = node.entry },
                                                                onExport = {
                                                                    inspectTargetEntry = node.entry
                                                                    exportSingleFileLauncher.launch(node.entry.path.substringAfterLast('/'))
                                                                },
                                                                onRename = { itemToRename = node.entry },
                                                                onCopyTo = { itemToCopy = node.entry },
                                                                onMoveTo = { itemToMove = node.entry },
                                                                onDuplicate = {
                                                                    val newPath = "${node.entry.path}_copy"
                                                                    val cloned = node.entry.copy(path = newPath, rawRelativePath = newPath)
                                                                    appViewModel.applyStagedEntriesMerge(listOf(cloned), replaceConflicts = true, markAsModified = true)
                                                                    toastController.showSuccess("Berkas diduplikasi menjadi $newPath")
                                                                },
                                                                onDelete = {
                                                                    appViewModel.deleteStagedPath(node.entry.path)
                                                                    toastController.showSuccess("${node.entry.path} dihapus dari staging")
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                // Parent ".." row when inside subfolder in DIR mode
                                                if (viewMode == VIEW_MODE_DIR && !hasActiveFilter && currentPath.isNotBlank()) {
                                                    item(key = "parent_up_dir") {
                                                        val parent = if (currentPath.contains('/')) currentPath.substringBeforeLast('/') else ""
                                                        Surface(
                                                            shape = RoundedCornerShape(12.dp),
                                                            color = palette.dark.copy(alpha = 0.06f),
                                                            border = BorderStroke(0.75.dp, palette.border),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clickable { currentPath = parent }
                                                        ) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Icon(Icons.Default.DriveFolderUpload, contentDescription = null, tint = palette.dark, modifier = Modifier.size(18.dp))
                                                                Spacer(modifier = Modifier.width(10.dp))
                                                                Text(
                                                                    text = ".. (Kembali ke ${if (parent.isBlank()) "root" else parent})",
                                                                    fontFamily = FontFamily.Monospace,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = palette.dark
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                // Folder cards inside active directory
                                                if (viewMode == VIEW_MODE_DIR && directoryFolders.isNotEmpty()) {
                                                    items(directoryFolders, key = { "dir_${it.fullPath}" }) { folder ->
                                                        Surface(
                                                            shape = RoundedCornerShape(12.dp),
                                                            color = palette.cardBg,
                                                            border = BorderStroke(0.9.dp, palette.border),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clickable { currentPath = folder.fullPath }
                                                                .testTag("staging_folder_${folder.fullPath}")
                                                        ) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Checkbox(
                                                                    checked = folder.allSelected,
                                                                    onCheckedChange = { checked ->
                                                                        appViewModel.toggleStagedFolderSelection(folder.fullPath, checked)
                                                                    },
                                                                    modifier = Modifier.size(24.dp)
                                                                )
                                                                Spacer(modifier = Modifier.width(8.dp))
                                                                Icon(Icons.Default.Folder, contentDescription = null, tint = palette.rose, modifier = Modifier.size(22.dp))
                                                                Spacer(modifier = Modifier.width(10.dp))
                                                                Column(modifier = Modifier.weight(1f)) {
                                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                        Text(
                                                                            text = "${folder.name}/",
                                                                            fontFamily = FontFamily.Monospace,
                                                                            fontSize = 13.sp,
                                                                            fontWeight = FontWeight.Bold,
                                                                            color = palette.dark,
                                                                            maxLines = 1,
                                                                            overflow = TextOverflow.Ellipsis
                                                                        )
                                                                        if (folder.hasModified) {
                                                                            ThinHighlightBadge("Modified")
                                                                        }
                                                                    }
                                                                    ThinHighlightText(
                                                                        text = "${folder.selectedCount}/${folder.fileCount} file terpilih · ${ZipExtractor.formatSize(folder.totalBytes)}",
                                                                        color = palette.textMuted
                                                                    )
                                                                }
                                                                var fMenu by remember { mutableStateOf(false) }
                                                                Box {
                                                                    IconButton(onClick = { fMenu = true }, modifier = Modifier.size(32.dp)) {
                                                                        Icon(Icons.Default.MoreVert, contentDescription = "Menu Folder", tint = palette.dark, modifier = Modifier.size(18.dp))
                                                                    }
                                                                    DropdownMenu(expanded = fMenu, onDismissRequest = { fMenu = false }) {
                                                                        DropdownMenuItem(
                                                                            text = { Text("Ekspor Folder sebagai ZIP", fontWeight = FontWeight.SemiBold) },
                                                                            leadingIcon = { Icon(Icons.Default.FolderZip, null, tint = palette.rose) },
                                                                            onClick = {
                                                                                fMenu = false
                                                                                pendingExportFolderPath = folder.fullPath
                                                                                exportFolderZipLauncher.launch("${folder.name}.zip")
                                                                            },
                                                                            modifier = Modifier.testTag("staging_folder_zip_${folder.name}")
                                                                        )
                                                                        DropdownMenuItem(
                                                                            text = { Text("Buka Folder") },
                                                                            leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                                                                            onClick = {
                                                                                fMenu = false
                                                                                currentPath = folder.fullPath
                                                                            }
                                                                        )
                                                                        DropdownMenuItem(
                                                                            text = { Text("Pilih Semua di Folder") },
                                                                            leadingIcon = { Icon(Icons.Default.CheckBox, null) },
                                                                            onClick = {
                                                                                fMenu = false
                                                                                appViewModel.toggleStagedFolderSelection(folder.fullPath, true)
                                                                            }
                                                                        )
                                                                        DropdownMenuItem(
                                                                            text = { Text("Batalkan Pilihan Folder") },
                                                                            leadingIcon = { Icon(Icons.Default.CheckBoxOutlineBlank, null) },
                                                                            onClick = {
                                                                                fMenu = false
                                                                                appViewModel.toggleStagedFolderSelection(folder.fullPath, false)
                                                                            }
                                                                        )
                                                                        HorizontalDivider()
                                                                        DropdownMenuItem(
                                                                            text = { Text("Hapus Folder", color = MaterialTheme.colorScheme.error) },
                                                                            leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = MaterialTheme.colorScheme.error) },
                                                                            onClick = {
                                                                                fMenu = false
                                                                                folderToDelete = folder
                                                                            }
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                // Direct files (or all matching files in ALL / Search mode)
                                                items(directFilesInCurrentDir, key = { "file_${it.path}" }) { entry ->
                                                    StagingFileItemCard(
                                                        entry = entry,
                                                        titleOverride = if (viewMode == VIEW_MODE_ALL || hasActiveFilter) entry.path else entry.path.substringAfterLast('/'),
                                                        indentDp = 0,
                                                        isModified = entry.path in modifiedPaths,
                                                        palette = palette,
                                                        onToggleSelect = { checked ->
                                                            appViewModel.toggleStagedEntrySelection(entry.path, checked)
                                                        },
                                                        onOpenDefault = { openEntryViewer(entry) },
                                                        onOpenCodeEditor = {
                                                            scope.launch {
                                                                val bytes = withContext(Dispatchers.IO) { readEntryBytes(entry) }
                                                                editTargetEntry = entry to bytes
                                                            }
                                                        },
                                                        onOpenImagePreview = { imagePreviewEntry = entry },
                                                        onOpenMediaPreview = { mediaPreviewEntry = entry },
                                                        onInspect = { inspectTargetEntry = entry },
                                                        onExport = {
                                                            inspectTargetEntry = entry
                                                            exportSingleFileLauncher.launch(entry.path.substringAfterLast('/'))
                                                        },
                                                        onRename = { itemToRename = entry },
                                                        onCopyTo = { itemToCopy = entry },
                                                        onMoveTo = { itemToMove = entry },
                                                        onDuplicate = {
                                                            val newPath = "${entry.path}_copy"
                                                            val cloned = entry.copy(path = newPath, rawRelativePath = newPath)
                                                            appViewModel.applyStagedEntriesMerge(listOf(cloned), replaceConflicts = true, markAsModified = true)
                                                            toastController.showSuccess("Berkas diduplikasi menjadi $newPath")
                                                        },
                                                        onDelete = {
                                                            appViewModel.deleteStagedPath(entry.path)
                                                            toastController.showSuccess("${entry.path} dihapus dari staging")
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Confirm Delete Folder
                        if (folderToDelete != null) {
                            val targetFolder = folderToDelete!!
                            AlertDialog(
                                onDismissRequest = { folderToDelete = null },
                                title = { Text("Hapus Folder dari Staging?", fontWeight = FontWeight.Bold) },
                                text = {
                                    Text("Seluruh ${targetFolder.fileCount} berkas di dalam '${targetFolder.fullPath}/' akan dihapus dari staging.")
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val prefix = "${targetFolder.fullPath}/"
                                            val remaining = entries.filterNot {
                                                val clean = it.path.replace("\\", "/").trimStart('/')
                                                clean.startsWith(prefix) || clean == targetFolder.fullPath
                                            }
                                            appViewModel.repository.dbHelper.replaceAllStagedFiles(remaining)
                                            folderToDelete = null
                                            toastController.showSuccess("Folder ${targetFolder.fullPath}/ dihapus")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                    ) {
                                        Text("Hapus")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { folderToDelete = null }) { Text("Batal") }
                                }
                            )
                        }

                        // Universal Code / Text / Archive Editor Dialog
                        if (editTargetEntry != null) {
                            val (target, initialBytes) = editTargetEntry!!
                            UniversalFileEditorDialog(
                                fileName = target.path.substringAfterLast('/'),
                                filePath = "Staging/${target.path}",
                                initialBytes = initialBytes,
                                allowRemoteCommit = false,
                                onDismiss = { editTargetEntry = null },
                                onSaveBytes = { updatedBytes, _ ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            appViewModel.updateStagedFileBytes(target.path, updatedBytes)
                                        }
                                        editTargetEntry = null
                                        toastController.showSuccess("Berkas ${target.path} disimpan & disinkronkan ke SQLite")
                                    }
                                }
                            )
                        }

                        // File Info & Archive Inspector Dialog
                        if (inspectTargetEntry != null) {
                            val entry = inspectTargetEntry!!
                            val bytes = remember(entry) { readEntryBytes(entry) }
                            val isZipArchive = entry.path.endsWith(".zip", true) || entry.path.endsWith(".apk", true) || entry.path.endsWith(".jar", true)
                            val inspectEntries = remember(bytes) {
                                if (isZipArchive) ZipExtractor.inspectZipBytes(bytes) else emptyList()
                            }

                            AlertDialog(
                                onDismissRequest = { inspectTargetEntry = null },
                                title = { Text("Info & Inspektur Berkas", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.dark)
                                        ThinHighlightText("Ukuran: ${ZipExtractor.formatSize(entry.size)} (${entry.size} bytes)")
                                        ThinHighlightText("Status Push: ${if (entry.isSelected) "Akan Di-push" else "Dilewati"}")
                                        ThinHighlightText("Sumber Staging: ${entry.localStagingPath ?: "Inline Base64 / SQLite"}")

                                        if (isZipArchive) {
                                            Text("Isi Arsip (${inspectEntries.size} berkas):", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.dark)
                                            Surface(
                                                color = palette.dark.copy(alpha = 0.05f),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth().height(140.dp)
                                            ) {
                                                LazyColumn(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                                    items(inspectEntries) { ie ->
                                                        Text("${if (ie.isDirectory) "📁" else "📄"} ${ie.path} (${ZipExtractor.formatSize(ie.size)})", fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                    }
                                                }
                                            }
                                        } else {
                                            Text("Pratinjau Hex / ASCII (1KB pertama):", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.dark)
                                            val asciiPreview = remember(bytes) {
                                                String(bytes.take(1024).toByteArray(), Charsets.UTF_8).replace(Regex("[\\p{Cntrl}&&[^\r\n\t]]"), ".")
                                            }
                                            Surface(
                                                color = palette.dark.copy(alpha = 0.05f),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth().height(120.dp)
                                            ) {
                                                Text(asciiPreview, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(8.dp))
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                try {
                                                    val f = if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                                        File(entry.localStagingPath)
                                                    } else {
                                                        File(context.cacheDir, entry.path.substringAfterLast('/')).apply { writeBytes(bytes) }
                                                    }
                                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                                    val isApk = f.name.endsWith(".apk", ignoreCase = true)
                                                    if (isApk && !context.packageManager.canRequestPackageInstalls()) {
                                                        toastController.showInfo("Aktifkan izin 'Instal aplikasi tidak dikenal' terlebih dahulu.")
                                                        context.startActivity(
                                                            Intent(
                                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                                Uri.parse("package:${context.packageName}")
                                                            )
                                                        )
                                                    } else {
                                                        val resolvedMime = if (isApk) {
                                                            "application/vnd.android.package-archive"
                                                        } else {
                                                            context.contentResolver.getType(uri) ?: "*/*"
                                                        }
                                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(uri, resolvedMime)
                                                            clipData = ClipData.newRawUri(f.name, uri)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        context.startActivity(intent)
                                                    }
                                                } catch (e: Exception) {
                                                    toastController.showError("Gagal membuka dengan aplikasi luar: ${e.localizedMessage}")
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.dark)
                                        ) {
                                            Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Buka Luar")
                                        }
                                        Button(
                                            onClick = { exportSingleFileLauncher.launch(entry.path.substringAfterLast('/')) },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.dark)
                                        ) {
                                            Icon(Icons.Default.SaveAlt, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Export")
                                        }
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { inspectTargetEntry = null }) { Text("Tutup") }
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                        }

                        // Image Preview Dialog with Pinch-to-Zoom & Pan + Checkerboard Transparency Grid
                        if (imagePreviewEntry != null) {
                            val entry = imagePreviewEntry!!
                            val bytes = remember(entry) { readEntryBytes(entry) }
                            val bitmap = remember(bytes) {
                                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                            }
                            var zoomScale by remember(entry) { mutableFloatStateOf(1f) }
                            var panOffset by remember(entry) { mutableStateOf(Offset.Zero) }

                            AlertDialog(
                                onDismissRequest = { imagePreviewEntry = null },
                                title = { Text("Pratinjau Gambar (Pinch-to-Zoom)", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                                text = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                        ThinHighlightText("Resolusi: ${bitmap?.width ?: 0} x ${bitmap?.height ?: 0} px · ${ZipExtractor.formatSize(entry.size)} · Zoom: ${"%.1f".format(zoomScale)}x")

                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color.Transparent,
                                            border = BorderStroke(1.dp, palette.border),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(260.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(Color(0xFFE5E7EB))
                                                    .pointerInput(Unit) {
                                                        detectTransformGestures { _, pan, zoom, _ ->
                                                            zoomScale = (zoomScale * zoom).coerceIn(1f, 5f)
                                                            if (zoomScale > 1f) {
                                                                panOffset = Offset(
                                                                    x = (panOffset.x + pan.x).coerceIn(-400f, 400f),
                                                                    y = (panOffset.y + pan.y).coerceIn(-400f, 400f)
                                                                )
                                                            } else {
                                                                panOffset = Offset.Zero
                                                            }
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                // Checkerboard background for alpha channel inspection
                                                Canvas(modifier = Modifier.fillMaxSize()) {
                                                    val cell = 16.dp.toPx()
                                                    val cols = (size.width / cell).toInt() + 1
                                                    val rows = (size.height / cell).toInt() + 1
                                                    for (r in 0 until rows) {
                                                        for (c in 0 until cols) {
                                                            if ((r + c) % 2 == 0) {
                                                                drawRect(
                                                                    color = Color.White,
                                                                    topLeft = Offset(c * cell, r * cell),
                                                                    size = androidx.compose.ui.geometry.Size(cell, cell)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (bitmap != null) {
                                                    AsyncImage(
                                                        model = bytes,
                                                        contentDescription = entry.path,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .graphicsLayer(
                                                                scaleX = zoomScale,
                                                                scaleY = zoomScale,
                                                                translationX = panOffset.x,
                                                                translationY = panOffset.y
                                                            ),
                                                        contentScale = ContentScale.Fit
                                                    )
                                                } else {
                                                    Icon(Icons.Default.Image, null, tint = palette.rose, modifier = Modifier.size(64.dp))
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (zoomScale > 1f) {
                                            TextButton(onClick = { zoomScale = 1f; panOffset = Offset.Zero }) {
                                                Text("Reset Zoom")
                                            }
                                        }
                                        Button(onClick = { imagePreviewEntry = null }) { Text("Tutup") }
                                    }
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                        }

                        // Media Player Dialog with Seekbar & Temp-File Fallback
                        if (mediaPreviewEntry != null) {
                            val entry = mediaPreviewEntry!!
                            val playableFile = remember(entry) {
                                val existing = entry.localStagingPath?.let { File(it) }
                                if (existing != null && existing.exists()) {
                                    existing
                                } else {
                                    val temp = File(context.cacheDir, "media_${System.currentTimeMillis()}_${entry.path.substringAfterLast('/')}")
                                    runCatching { temp.writeBytes(readEntryBytes(entry)) }
                                    temp
                                }
                            }
                            var isPlaying by remember { mutableStateOf(false) }
                            var durationMs by remember { mutableIntStateOf(0) }
                            var positionMs by remember { mutableIntStateOf(0) }
                            val mediaPlayer = remember { MediaPlayer() }

                            LaunchedEffect(isPlaying) {
                                while (isPlaying) {
                                    runCatching {
                                        if (mediaPlayer.isPlaying) {
                                            positionMs = mediaPlayer.currentPosition
                                            durationMs = mediaPlayer.duration.coerceAtLeast(1)
                                        } else {
                                            isPlaying = false
                                        }
                                    }
                                    delay(300)
                                }
                            }

                            DisposableEffect(entry) {
                                onDispose {
                                    runCatching {
                                        if (mediaPlayer.isPlaying) mediaPlayer.stop()
                                        mediaPlayer.release()
                                    }
                                }
                            }

                            AlertDialog(
                                onDismissRequest = {
                                    runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop(); mediaPlayer.release() }
                                    mediaPreviewEntry = null
                                },
                                title = { Text("Pemutar Media", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                                text = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                        ThinHighlightText("Ukuran: ${ZipExtractor.formatSize(entry.size)}")

                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = palette.dark,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                                verticalArrangement = Arrangement.Center,
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                IconButton(
                                                    onClick = {
                                                        if (isPlaying) {
                                                            runCatching { mediaPlayer.pause() }
                                                            isPlaying = false
                                                        } else {
                                                            runCatching {
                                                                if (durationMs == 0) {
                                                                    mediaPlayer.reset()
                                                                    mediaPlayer.setDataSource(playableFile.absolutePath)
                                                                    mediaPlayer.prepare()
                                                                    durationMs = mediaPlayer.duration.coerceAtLeast(1)
                                                                }
                                                                mediaPlayer.start()
                                                                isPlaying = true
                                                            }.onFailure {
                                                                toastController.showError("Format media tidak didukung pemutar bawaan")
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.size(64.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                                        contentDescription = null,
                                                        tint = palette.accent,
                                                        modifier = Modifier.size(56.dp)
                                                    )
                                                }
                                                Slider(
                                                    value = if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f,
                                                    onValueChange = { ratio ->
                                                        if (durationMs > 0) {
                                                            val seekPos = (ratio * durationMs).toInt()
                                                            positionMs = seekPos
                                                            runCatching { mediaPlayer.seekTo(seekPos) }
                                                        }
                                                    }
                                                )
                                                Text(
                                                    text = "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                                                    fontSize = 11.sp,
                                                    color = palette.cream
                                                )
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(onClick = {
                                        runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop(); mediaPlayer.release() }
                                        mediaPreviewEntry = null
                                    }) { Text("Tutup") }
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                        }

                        // New Folder Dialog
                        if (showNewFolderDialog) {
                            var folderName by remember(currentPath) {
                                mutableStateOf(if (currentPath.isNotBlank()) "$currentPath/" else "")
                            }
                            AlertDialog(
                                onDismissRequest = { showNewFolderDialog = false },
                                title = { Text("Buat Folder Baru di Staging") },
                                text = {
                                    OutlinedTextField(
                                        value = folderName,
                                        onValueChange = { folderName = it },
                                        label = { Text("Nama Folder (e.g. .github/workflows)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val clean = folderName.trim().trim('/')
                                            if (clean.isNotBlank()) {
                                                val dummyPath = "$clean/.gitkeep"
                                                val entry = FileEntry(
                                                    path = dummyPath,
                                                    contentBase64 = Base64.encodeToString(ByteArray(0), Base64.NO_WRAP),
                                                    size = 0L,
                                                    isSelected = true
                                                )
                                                appViewModel.applyStagedEntriesMerge(listOf(entry), replaceConflicts = true, markAsModified = true)
                                                showNewFolderDialog = false
                                                toastController.showSuccess("Folder $clean dibuat!")
                                            }
                                        },
                                        enabled = folderName.trim().trim('/').isNotBlank()
                                    ) {
                                        Text("Buat")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showNewFolderDialog = false }) { Text("Batal") }
                                }
                            )
                        }

                        // New File Dialog (Creates file & optionally opens directly in Universal Editor)
                        if (showNewFileDialog) {
                            var filePath by remember(currentPath) {
                                mutableStateOf(if (currentPath.isNotBlank()) "$currentPath/new_file.txt" else "new_file.txt")
                            }
                            var fileContent by remember { mutableStateOf("// KruzenLab Staging File\n") }
                            AlertDialog(
                                onDismissRequest = { showNewFileDialog = false },
                                title = { Text("Buat Berkas Baru") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = filePath,
                                            onValueChange = { filePath = it },
                                            label = { Text("Path Berkas (termasuk .env, .yml, .gitignore)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = fileContent,
                                            onValueChange = { fileContent = it },
                                            label = { Text("Isi Berkas Awal") },
                                            minLines = 3,
                                            maxLines = 6,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val cleanPath = filePath.trim().trimStart('/')
                                            if (cleanPath.isNotBlank()) {
                                                val bytes = fileContent.toByteArray(Charsets.UTF_8)
                                                val entry = FileEntry(
                                                    path = cleanPath,
                                                    contentBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                                                    size = bytes.size.toLong(),
                                                    isSelected = true
                                                )
                                                appViewModel.applyStagedEntriesMerge(listOf(entry), replaceConflicts = true, markAsModified = true)
                                                showNewFileDialog = false
                                                toastController.showSuccess("Berkas $cleanPath dibuat & siap diedit!")
                                                editTargetEntry = entry to bytes
                                            }
                                        },
                                        enabled = filePath.trim().trimStart('/').isNotBlank()
                                    ) {
                                        Text("Buat & Buka Editor")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showNewFileDialog = false }) { Text("Batal") }
                                }
                            )
                        }

                        // Rename Dialog
                        if (itemToRename != null) {
                            val target = itemToRename!!
                            var newName by remember { mutableStateOf(target.path.substringAfterLast('/')) }
                            AlertDialog(
                                onDismissRequest = { itemToRename = null },
                                title = { Text("Ubah Nama Berkas") },
                                text = {
                                    OutlinedTextField(
                                        value = newName,
                                        onValueChange = { newName = it },
                                        label = { Text("Nama Baru") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val trimmed = newName.trim()
                                            if (trimmed.isNotBlank()) {
                                                val parent = if (target.path.contains('/')) target.path.substringBeforeLast('/') + "/" else ""
                                                val nextPath = "$parent$trimmed"
                                                itemToRename = null
                                                appViewModel.renameStagedPath(target.path, nextPath)
                                                toastController.showSuccess("Berhasil diubah menjadi $nextPath")
                                            }
                                        },
                                        enabled = newName.isNotBlank()
                                    ) {
                                        Text("Simpan")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { itemToRename = null }) { Text("Batal") }
                                }
                            )
                        }

                        // Copy / Move Dialogs
                        if (itemToCopy != null || itemToMove != null) {
                            val target = itemToCopy ?: itemToMove!!
                            val isCopy = itemToCopy != null
                            var destFolder by remember(currentPath) { mutableStateOf(currentPath) }
                            AlertDialog(
                                onDismissRequest = { itemToCopy = null; itemToMove = null },
                                title = { Text(if (isCopy) "Salin Berkas ke Folder" else "Pindahkan Berkas ke Folder") },
                                text = {
                                    OutlinedTextField(
                                        value = destFolder,
                                        onValueChange = { destFolder = it },
                                        label = { Text("Folder Tujuan (kosong = root, misal: src/utils)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val nextPath = appViewModel.copyOrMoveStagedPath(target, destFolder, isCopy)
                                            itemToCopy = null
                                            itemToMove = null
                                            toastController.showSuccess("Berhasil ${if (isCopy) "disalin" else "dipindahkan"} ke $nextPath")
                                        }
                                    ) {
                                        Text("Proses")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { itemToCopy = null; itemToMove = null }) { Text("Batal") }
                                }
                            )
                        }
                        ToastHost(
                            controller = toastController,
                            modifier = Modifier
                                .padding(top = 92.dp)
                        )
                    }
                }
            }
        }
    }

    private fun readEntryBytes(entry: FileEntry): ByteArray {
        val local = entry.localStagingPath
        if (!local.isNullOrBlank()) {
            val file = File(local)
            if (file.exists()) {
                return runCatching { file.readBytes() }.getOrDefault(ByteArray(0))
            }
        }
        if (entry.contentBase64.isEmpty()) return ByteArray(0)
        return runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }
            .getOrDefault(entry.contentBase64.toByteArray(Charsets.UTF_8))
    }

    private fun buildDirectoryTreeNodes(
        entries: List<FileEntry>,
        expandedFolders: Set<String>
    ): List<StagingTreeNode> {
        val foldersMap = sortedMapOf<String, MutableList<FileEntry>>()
        val filesByFolder = mutableMapOf<String, MutableList<FileEntry>>()

        entries.forEach { entry ->
            val clean = entry.path.replace("\\", "/").trimStart('/')
            val parent = if (clean.contains('/')) clean.substringBeforeLast('/') else ""
            filesByFolder.getOrPut(parent) { mutableListOf() }.add(entry)
            val segments = clean.split('/')
            var acc = ""
            for (i in 0 until segments.size - 1) {
                acc = if (acc.isEmpty()) segments[i] else "$acc/${segments[i]}"
                foldersMap.getOrPut(acc) { mutableListOf() }.add(entry)
            }
        }

        val childrenFolders = mutableMapOf<String, MutableList<String>>()
        foldersMap.keys.forEach { full ->
            val parent = if (full.contains('/')) full.substringBeforeLast('/') else ""
            childrenFolders.getOrPut(parent) { mutableListOf() }.add(full)
        }

        val result = mutableListOf<StagingTreeNode>()
        fun appendChildren(parentPath: String, depth: Int) {
            childrenFolders[parentPath]?.sortedBy { it.lowercase() }?.forEach { folderFull ->
                val list = foldersMap[folderFull] ?: emptyList()
                val sel = list.count { it.isSelected }
                val expanded = folderFull in expandedFolders
                result.add(
                    StagingTreeNode.FolderNode(
                        key = "tree_dir_$folderFull",
                        fullPath = folderFull,
                        name = folderFull.substringAfterLast('/'),
                        depth = depth,
                        fileCount = list.size,
                        selectedCount = sel,
                        totalBytes = list.sumOf { it.size },
                        allSelected = list.isNotEmpty() && sel == list.size,
                        isExpanded = expanded
                    )
                )
                if (expanded) {
                    appendChildren(folderFull, depth + 1)
                }
            }
            filesByFolder[parentPath]?.sortedBy { it.path.substringAfterLast('/').lowercase() }?.forEach { entry ->
                result.add(
                    StagingTreeNode.FileNode(
                        key = "tree_file_${entry.path}",
                        entry = entry,
                        displayName = entry.path.substringAfterLast('/'),
                        depth = depth
                    )
                )
            }
        }
        appendChildren("", 0)
        return result
    }

    private fun formatDurationMs(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val min = totalSec / 60
        val sec = totalSec % 60
        return "%02d:%02d".format(min, sec)
    }
}

@Composable
private fun StagingFileItemCard(
    entry: FileEntry,
    titleOverride: String,
    indentDp: Int,
    isModified: Boolean,
    palette: KruzenPalette,
    onToggleSelect: (Boolean) -> Unit,
    onOpenDefault: () -> Unit,
    onOpenCodeEditor: () -> Unit,
    onOpenImagePreview: () -> Unit,
    onOpenMediaPreview: () -> Unit,
    onInspect: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onCopyTo: () -> Unit,
    onMoveTo: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = entry.path.substringAfterLast('.', "").lowercase()
    val isImage = ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp")
    val isMedia = ext in setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "m4a", "aac")
    val isArchive = ext in setOf("zip", "apk", "jar", "aab", "dex", "so", "bin")

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.cardBg,
        border = BorderStroke(0.75.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentDp.dp)
            .clickable { onOpenDefault() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = entry.isSelected,
                onCheckedChange = onToggleSelect,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = when {
                    isImage -> Icons.Default.Image
                    isMedia -> Icons.Default.PlayCircle
                    isArchive -> Icons.Default.Archive
                    else -> Icons.Default.Code
                },
                contentDescription = null,
                tint = palette.rose,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = titleOverride,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.dark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isModified) {
                        Surface(
                            color = palette.accent.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "Modified",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.dark,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                ThinHighlightText(
                    text = "${entry.path} · ${ZipExtractor.formatSize(entry.size)}",
                    color = palette.textMuted
                )
            }

            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = palette.dark, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Buka di Universal Editor/Viewer") },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = {
                            menuExpanded = false
                            onOpenCodeEditor()
                        }
                    )
                    if (isImage) {
                        DropdownMenuItem(
                            text = { Text("Pratinjau Gambar (Zoom)") },
                            leadingIcon = { Icon(Icons.Default.Image, null) },
                            onClick = {
                                menuExpanded = false
                                onOpenImagePreview()
                            }
                        )
                    }
                    if (isMedia) {
                        DropdownMenuItem(
                            text = { Text("Putar Media Audio/Video") },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                            onClick = {
                                menuExpanded = false
                                onOpenMediaPreview()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Info & Inspektur Arsip/Biner") },
                        leadingIcon = { Icon(Icons.Default.Info, null) },
                        onClick = {
                            menuExpanded = false
                            onInspect()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Export ke Perangkat") },
                        leadingIcon = { Icon(Icons.Default.SaveAlt, null) },
                        onClick = {
                            menuExpanded = false
                            onExport()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Ubah Nama (Rename)") },
                        leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Salin ke Folder") },
                        leadingIcon = { Icon(Icons.Default.FileCopy, null) },
                        onClick = {
                            menuExpanded = false
                            onCopyTo()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Pindahkan ke Folder") },
                        leadingIcon = { Icon(Icons.Default.DriveFileMove, null) },
                        onClick = {
                            menuExpanded = false
                            onMoveTo()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Duplikat") },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Hapus Berkas", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
