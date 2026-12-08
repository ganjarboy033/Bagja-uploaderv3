package com.example.xiyu

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.Color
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
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StagingFilesActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val toastController = remember { ToastController() }

            val appViewModel = remember { AppStateViewModel(application) }
            val uploaderState by appViewModel.uploaderState.collectAsState()

            var currentPath by remember { mutableStateOf("") }
            var searchQuery by remember { mutableStateOf("") }
            var categoryFilter by remember { mutableStateOf("ALL") } // ALL, CODE, IMAGE, MEDIA, OTHER
            var selectionFilter by remember { mutableStateOf("ALL") } // ALL, SELECTED, UNSELECTED
            var modifiedPaths by remember { mutableStateOf(setOf<String>()) }

            // Dialog / Sheet states
            var inspectTargetEntry by remember { mutableStateOf<FileEntry?>(null) }
            var editTargetEntry by remember { mutableStateOf<Pair<FileEntry, ByteArray>?>(null) }
            var imagePreviewEntry by remember { mutableStateOf<FileEntry?>(null) }
            var mediaPreviewEntry by remember { mutableStateOf<FileEntry?>(null) }
            var showNewFolderDialog by remember { mutableStateOf(false) }
            var showNewFileDialog by remember { mutableStateOf(false) }
            var itemToRename by remember { mutableStateOf<FileEntry?>(null) }
            var itemToCopy by remember { mutableStateOf<FileEntry?>(null) }
            var itemToMove by remember { mutableStateOf<FileEntry?>(null) }

            // Launchers
            val exportSingleFileLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri: Uri? ->
                if (uri != null && inspectTargetEntry != null) {
                    val entry = inspectTargetEntry!!
                    scope.launch {
                        val success = withContext(Dispatchers.IO) {
                            try {
                                val bytes = if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                    File(entry.localStagingPath).readBytes()
                                } else {
                                    Base64.decode(entry.contentBase64, Base64.DEFAULT)
                                }
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    os.write(bytes)
                                } != null
                            } catch (_: Exception) {
                                false
                            }
                        }
                        if (success) {
                            toastController.showSuccess("${entry.path.substringAfterLast('/')} berhasil diexport!")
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
                        val success = withContext(Dispatchers.IO) {
                            try {
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    ZipOutputStream(os).use { zos ->
                                        uploaderState.entries.forEach { entry ->
                                            val bytes = if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                                File(entry.localStagingPath).readBytes()
                                            } else {
                                                runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
                                            }
                                            zos.putNextEntry(ZipEntry(entry.path))
                                            zos.write(bytes)
                                            zos.closeEntry()
                                        }
                                    }
                                } != null
                            } catch (_: Exception) {
                                false
                            }
                        }
                        if (success) {
                            toastController.showSuccess("Semua file staging berhasil diexport sebagai ZIP!")
                        } else {
                            toastController.showError("Gagal export ZIP staging")
                        }
                    }
                }
            }

            val entries = uploaderState.entries
            val pathSegments = if (currentPath.isBlank()) emptyList() else currentPath.split('/').filter { it.isNotBlank() }

            val filteredEntries = remember(entries, currentPath, searchQuery, categoryFilter, selectionFilter) {
                val q = searchQuery.trim()
                entries.filter { entry ->
                    val cleanPath = entry.path.replace("\\", "/")
                    val parentFolder = if (cleanPath.contains('/')) cleanPath.substringBeforeLast('/') else ""
                    val inCurrentDir = parentFolder.equals(currentPath, ignoreCase = true) ||
                        (currentPath.isBlank() && !cleanPath.contains('/')) ||
                        cleanPath.startsWith("$currentPath/", ignoreCase = true)

                    val ext = cleanPath.substringAfterLast('.', "").lowercase()
                    val matchesCategory = when (categoryFilter) {
                        "CODE" -> ext in setOf("kt", "java", "ts", "tsx", "js", "json", "yml", "yaml", "xml", "md", "gradle", "properties", "sh", "txt", "html", "css", "smali", "gitignore", "env") || !cleanPath.contains('.')
                        "IMAGE" -> ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp")
                        "MEDIA" -> ext in setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "m4a", "aac")
                        "OTHER" -> ext in setOf("zip", "apk", "jar", "aab", "dex", "so", "bin", "pdf", "ttf")
                        else -> true
                    }

                    val matchesSelection = when (selectionFilter) {
                        "SELECTED" -> entry.isSelected
                        "UNSELECTED" -> !entry.isSelected
                        else -> true
                    }
                    val matchesQuery = q.isEmpty() || entry.path.contains(q, ignoreCase = true)
                    inCurrentDir && matchesCategory && matchesSelection && matchesQuery
                }
            }

            val chosenCount = entries.count { it.isSelected }
            val chosenBytes = entries.filter { it.isSelected }.sumOf { it.size }

            CompositionLocalProvider(LocalToastController provides toastController) {
                XIYUUploaderTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Scaffold(
                                topBar = {
                                    Surface(
                                        color = BrandDark,
                                        tonalElevation = 4.dp
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    IconButton(onClick = { finish() }) {
                                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = BrandCream)
                                                    }
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Column {
                                                        Text(
                                                            text = "FILE MANAGER & STAGING WORKSPACE",
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = BrandAccent,
                                                            letterSpacing = 1.2.sp
                                                        )
                                                        Text(
                                                            text = "SQLite Unrestricted Staging ⚡",
                                                            fontSize = 16.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = BrandCream
                                                        )
                                                    }
                                                }

                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    IconButton(onClick = { exportAllZipLauncher.launch("kruzen_staging_${System.currentTimeMillis()}.zip") }) {
                                                        Icon(Icons.Default.Archive, contentDescription = "Export All ZIP", tint = BrandCream)
                                                    }
                                                    IconButton(onClick = { showNewFolderDialog = true }) {
                                                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = BrandCream)
                                                    }
                                                    IconButton(onClick = { showNewFileDialog = true }) {
                                                        Icon(Icons.Default.NoteAdd, contentDescription = "New File", tint = BrandCream)
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(8.dp))

                                            // Breadcrumb bar
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState())
                                                    .background(BrandCream.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                TextButton(
                                                    onClick = { currentPath = "" },
                                                    contentPadding = PaddingValues(4.dp)
                                                ) {
                                                    Text("root", fontSize = 11.sp, color = if (currentPath.isBlank()) BrandAccent else BrandCream)
                                                }
                                                var accum = ""
                                                pathSegments.forEach { seg ->
                                                    accum = if (accum.isBlank()) seg else "$accum/$seg"
                                                    val target = accum
                                                    Text(">", fontSize = 11.sp, color = BrandCream.copy(alpha = 0.5f))
                                                    TextButton(
                                                        onClick = { currentPath = target },
                                                        contentPadding = PaddingValues(4.dp)
                                                    ) {
                                                        Text(seg, fontSize = 11.sp, color = if (currentPath == target) BrandAccent else BrandCream)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                bottomBar = {
                                    Surface(
                                        color = BrandDark,
                                        tonalElevation = 8.dp,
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
                                            Column {
                                                Text(
                                                    text = "$chosenCount file terpilih (${ZipExtractor.formatSize(chosenBytes)})",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = BrandCream
                                                )
                                                ThinHighlightText("Total staged: ${entries.size} berkas tanpa filter", color = BrandCream.copy(alpha = 0.7f))
                                            }

                                            Button(
                                                onClick = {
                                                    toastController.showSuccess("Staging diterapkan ke Uploader!")
                                                    finish()
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = BrandAccent, contentColor = BrandDark),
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
                                    FloatingActionButton(
                                        onClick = { showNewFileDialog = true },
                                        containerColor = BrandAccent,
                                        contentColor = BrandDark
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "Tambah")
                                    }
                                }
                            ) { innerPadding ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .background(BrandCream)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // Search & Quick Select bar
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            placeholder = { Text("🔍 Cari file (.env, .gitignore, src/)...", fontSize = 11.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        )

                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            TextButton(
                                                onClick = {
                                                    appViewModel.updateUploader { cur ->
                                                        cur.copy(entries = cur.entries.map { it.copy(isSelected = true) })
                                                    }
                                                    toastController.showSuccess("Semua file dipilih")
                                                },
                                                contentPadding = PaddingValues(4.dp)
                                            ) {
                                                Text("Semua", fontSize = 10.sp, color = BrandRose)
                                            }
                                            TextButton(
                                                onClick = {
                                                    appViewModel.updateUploader { cur ->
                                                        cur.copy(entries = cur.entries.map { it.copy(isSelected = false) })
                                                    }
                                                    toastController.showSuccess("Pilihan dibersihkan")
                                                },
                                                contentPadding = PaddingValues(4.dp)
                                            ) {
                                                Text("Batal", fontSize = 10.sp, color = BrandTextMuted)
                                            }
                                        }
                                    }

                                    // Category Filter Chips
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
                                            "OTHER" to "Lainnya"
                                        ).forEach { (k, lbl) ->
                                            FilterChip(
                                                selected = categoryFilter == k,
                                                onClick = { categoryFilter = k },
                                                label = { Text(lbl, fontSize = 10.sp) },
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                        }
                                    }

                                    // Selection Status Filter Chips
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "ALL" to "Status: Semua",
                                            "SELECTED" to "Terpilih ($chosenCount)",
                                            "UNSELECTED" to "Belum (${entries.size - chosenCount})"
                                        ).forEach { (k, lbl) ->
                                            FilterChip(
                                                selected = selectionFilter == k,
                                                onClick = { selectionFilter = k },
                                                label = { Text(lbl, fontSize = 10.sp) },
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                        }
                                    }

                                    // File List
                                    if (filteredEntries.isEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = BrandRose, modifier = Modifier.size(48.dp))
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text("Tidak ada berkas yang cocok.", fontWeight = FontWeight.Medium, color = BrandDark)
                                                ThinHighlightText("Semua file (.env, .gitignore, dsb) akan tampil di sini tanpa filter.")
                                            }
                                        }
                                    } else {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            items(filteredEntries, key = { it.path }) { entry ->
                                                val ext = entry.path.substringAfterLast('.', "").lowercase()
                                                val isImage = ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp")
                                                val isMedia = ext in setOf("mp4", "mkv", "webm", "mp3", "wav", "ogg", "m4a")
                                                val isArchive = ext in setOf("zip", "apk", "jar", "aab", "dex", "so", "bin")
                                                val isModified = entry.path in modifiedPaths

                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = BrandCardBg,
                                                    border = BorderStroke(0.75.dp, BrandBorder),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            scope.launch {
                                                                val bytes = withContext(Dispatchers.IO) {
                                                                    if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                                                        File(entry.localStagingPath).readBytes()
                                                                    } else {
                                                                        runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }.getOrDefault(entry.contentBase64.toByteArray())
                                                                    }
                                                                }
                                                                if (isImage) {
                                                                    imagePreviewEntry = entry
                                                                } else if (isMedia) {
                                                                    mediaPreviewEntry = entry
                                                                } else {
                                                                    editTargetEntry = entry to bytes
                                                                }
                                                            }
                                                        }
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Checkbox(
                                                            checked = entry.isSelected,
                                                            onCheckedChange = { checked ->
                                                                appViewModel.toggleStagedEntrySelection(entry.path, checked)
                                                            },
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
                                                            tint = BrandRose,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))

                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                Text(
                                                                    text = entry.path.substringAfterLast('/'),
                                                                    fontFamily = FontFamily.Monospace,
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = BrandDark,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.weight(1f, fill = false)
                                                                )
                                                                if (isModified) {
                                                                    Surface(
                                                                        color = BrandAccent.copy(alpha = 0.2f),
                                                                        shape = RoundedCornerShape(4.dp)
                                                                    ) {
                                                                        Text(
                                                                            text = "Modified",
                                                                            fontSize = 9.sp,
                                                                            fontWeight = FontWeight.Bold,
                                                                            color = BrandDark,
                                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                            ThinHighlightText(
                                                                text = "${entry.path} · ${ZipExtractor.formatSize(entry.size)}",
                                                                color = BrandTextMuted
                                                            )
                                                        }

                                                        var menuExpanded by remember { mutableStateOf(false) }
                                                        Box {
                                                            IconButton(
                                                                onClick = { menuExpanded = true },
                                                                modifier = Modifier.size(32.dp)
                                                            ) {
                                                                Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = BrandDark, modifier = Modifier.size(18.dp))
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
                                                                        scope.launch {
                                                                            val bytes = withContext(Dispatchers.IO) {
                                                                                if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                                                                    File(entry.localStagingPath).readBytes()
                                                                                } else {
                                                                                    runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }.getOrDefault(entry.contentBase64.toByteArray())
                                                                                }
                                                                            }
                                                                            editTargetEntry = entry to bytes
                                                                        }
                                                                    }
                                                                )
                                                                if (isImage) {
                                                                    DropdownMenuItem(
                                                                        text = { Text("Pratinjau Gambar") },
                                                                        leadingIcon = { Icon(Icons.Default.Image, null) },
                                                                        onClick = {
                                                                            menuExpanded = false
                                                                            imagePreviewEntry = entry
                                                                        }
                                                                    )
                                                                }
                                                                if (isMedia) {
                                                                    DropdownMenuItem(
                                                                        text = { Text("Putar Media Audio/Video") },
                                                                        leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                                                        onClick = {
                                                                            menuExpanded = false
                                                                            mediaPreviewEntry = entry
                                                                        }
                                                                    )
                                                                }
                                                                DropdownMenuItem(
                                                                    text = { Text("Info & Inspektur Arsip/Biner") },
                                                                    leadingIcon = { Icon(Icons.Default.Info, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        inspectTargetEntry = entry
                                                                    }
                                                                )
                                                                DropdownMenuItem(
                                                                    text = { Text("Export ke Perangkat") },
                                                                    leadingIcon = { Icon(Icons.Default.SaveAlt, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        inspectTargetEntry = entry
                                                                        exportSingleFileLauncher.launch(entry.path.substringAfterLast('/'))
                                                                    }
                                                                )
                                                                DropdownMenuItem(
                                                                    text = { Text("Ubah Nama (Rename)") },
                                                                    leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        itemToRename = entry
                                                                    }
                                                                )
                                                                DropdownMenuItem(
                                                                    text = { Text("Salin ke Folder") },
                                                                    leadingIcon = { Icon(Icons.Default.FileCopy, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        itemToCopy = entry
                                                                    }
                                                                )
                                                                DropdownMenuItem(
                                                                    text = { Text("Pindahkan ke Folder") },
                                                                    leadingIcon = { Icon(Icons.Default.DriveFileMove, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        itemToMove = entry
                                                                    }
                                                                )
                                                                DropdownMenuItem(
                                                                    text = { Text("Duplikat") },
                                                                    leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        val newPath = "${entry.path}_copy"
                                                                        val cloned = entry.copy(path = newPath, rawRelativePath = newPath)
                                                                        appViewModel.applyStagedEntriesMerge(listOf(cloned), replaceConflicts = true)
                                                                        toastController.showSuccess("Berkas diduplikasi menjadi $newPath")
                                                                    }
                                                                )
                                                                HorizontalDivider()
                                                                DropdownMenuItem(
                                                                    text = { Text("Hapus Berkas", color = MaterialTheme.colorScheme.error) },
                                                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                                                    onClick = {
                                                                        menuExpanded = false
                                                                        appViewModel.updateUploader { cur ->
                                                                            cur.copy(entries = cur.entries.filterNot { it.path == entry.path })
                                                                        }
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
                                }
                            }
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
                                            if (!target.localStagingPath.isNullOrBlank()) {
                                                runCatching { File(target.localStagingPath).writeBytes(updatedBytes) }
                                            }
                                        }
                                        val encoded = if (target.localStagingPath.isNullOrBlank()) {
                                            Base64.encodeToString(updatedBytes, Base64.NO_WRAP)
                                        } else ""
                                        appViewModel.updateUploader { cur ->
                                            cur.copy(
                                                entries = cur.entries.map {
                                                    if (it.path == target.path) it.copy(contentBase64 = encoded, size = updatedBytes.size.toLong())
                                                    else it
                                                }
                                            )
                                        }
                                        modifiedPaths = modifiedPaths + target.path
                                        editTargetEntry = null
                                        toastController.showSuccess("Berkas ${target.path} disimpan di staging")
                                    }
                                }
                            )
                        }

                        // File Info & Archive Inspector Dialog
                        if (inspectTargetEntry != null) {
                            val entry = inspectTargetEntry!!
                            val fileObj = if (!entry.localStagingPath.isNullOrBlank()) File(entry.localStagingPath) else null
                            val bytes = remember(entry) {
                                if (fileObj != null && fileObj.exists()) fileObj.readBytes()
                                else runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
                            }
                            val isZipArchive = entry.path.endsWith(".zip", true) || entry.path.endsWith(".apk", true) || entry.path.endsWith(".jar", true)
                            val inspectEntries = remember(bytes) {
                                if (isZipArchive) ZipExtractor.inspectZipBytes(bytes) else emptyList()
                            }

                            AlertDialog(
                                onDismissRequest = { inspectTargetEntry = null },
                                title = { Text("Info & Inspektur Berkas", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandDark)
                                        ThinHighlightText("Ukuran: ${ZipExtractor.formatSize(entry.size)} (${entry.size} bytes)")
                                        ThinHighlightText("Status Push: ${if (entry.isSelected) "Akan Di-push" else "Dilewati"}")
                                        ThinHighlightText("Staging Path: ${entry.localStagingPath ?: "In-Memory"}")

                                        if (isZipArchive) {
                                            Text("Isi Arsip (${inspectEntries.size} berkas):", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = BrandDark)
                                            Surface(
                                                color = BrandDark.copy(alpha = 0.05f),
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
                                            Text("Pratinjau Hex / ASCII (1KB pertama):", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = BrandDark)
                                            val asciiPreview = remember(bytes) {
                                                String(bytes.take(1024).toByteArray(), Charsets.UTF_8).replace(Regex("[\\p{Cntrl}&&[^\r\n\t]]"), ".")
                                            }
                                            Surface(
                                                color = BrandDark.copy(alpha = 0.05f),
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
                                                    val f = if (fileObj != null && fileObj.exists()) fileObj else {
                                                        val temp = File(context.cacheDir, entry.path.substringAfterLast('/'))
                                                        temp.writeBytes(bytes)
                                                        temp
                                                    }
                                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    context.startActivity(intent)
                                                } catch (e: Exception) {
                                                    toastController.showError("Gagal membuka dengan aplikasi luar: ${e.localizedMessage}")
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = BrandAccent, contentColor = BrandDark)
                                        ) {
                                            Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Buka Luar")
                                        }
                                        Button(
                                            onClick = { exportSingleFileLauncher.launch(entry.path.substringAfterLast('/')) },
                                            colors = ButtonDefaults.buttonColors(containerColor = BrandDark)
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

                        // Image Preview Dialog
                        if (imagePreviewEntry != null) {
                            val entry = imagePreviewEntry!!
                            val bytes = remember(entry) {
                                if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) {
                                    File(entry.localStagingPath).readBytes()
                                } else {
                                    runCatching { Base64.decode(entry.contentBase64, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
                                }
                            }
                            val bitmap = remember(bytes) {
                                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                            }

                            AlertDialog(
                                onDismissRequest = { imagePreviewEntry = null },
                                title = { Text("Pratinjau Gambar", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                                text = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                        ThinHighlightText("Resolusi: ${bitmap?.width ?: 0} x ${bitmap?.height ?: 0} px · ${ZipExtractor.formatSize(entry.size)}")

                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = BrandDark.copy(alpha = 0.05f),
                                            modifier = Modifier.fillMaxWidth().height(240.dp)
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                if (bitmap != null) {
                                                    AsyncImage(
                                                        model = if (!entry.localStagingPath.isNullOrBlank()) File(entry.localStagingPath) else bytes,
                                                        contentDescription = null,
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Fit
                                                    )
                                                } else {
                                                    Icon(Icons.Default.Image, null, tint = BrandRose, modifier = Modifier.size(64.dp))
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(onClick = { imagePreviewEntry = null }) { Text("Tutup") }
                                },
                                shape = RoundedCornerShape(20.dp)
                            )
                        }

                        // Media Player Dialog
                        if (mediaPreviewEntry != null) {
                            val entry = mediaPreviewEntry!!
                            val fileObj = remember(entry) {
                                if (!entry.localStagingPath.isNullOrBlank() && File(entry.localStagingPath).exists()) File(entry.localStagingPath) else null
                            }
                            var isPlaying by remember { mutableStateOf(false) }
                            val mediaPlayer = remember { MediaPlayer() }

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
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                        ThinHighlightText("Ukuran: ${ZipExtractor.formatSize(entry.size)}")

                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = BrandDark,
                                            modifier = Modifier.fillMaxWidth().height(160.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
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
                                                                if (fileObj != null) {
                                                                    mediaPlayer.reset()
                                                                    mediaPlayer.setDataSource(fileObj.absolutePath)
                                                                    mediaPlayer.prepare()
                                                                    mediaPlayer.start()
                                                                    isPlaying = true
                                                                }
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.size(64.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                                        contentDescription = null,
                                                        tint = BrandAccent,
                                                        modifier = Modifier.size(56.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(if (isPlaying) "Memutar media..." else "Ketuk tombol putar", fontSize = 11.sp, color = BrandCream)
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
                            var folderName by remember { mutableStateOf("") }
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
                                                val entry = FileEntry(path = dummyPath, contentBase64 = Base64.encodeToString(ByteArray(0), Base64.NO_WRAP), size = 0L, isSelected = true)
                                                appViewModel.applyStagedEntriesMerge(listOf(entry), replaceConflicts = true)
                                                showNewFolderDialog = false
                                                toastController.showSuccess("Folder $clean dibuat!")
                                            }
                                        },
                                        enabled = folderName.isNotBlank()
                                    ) {
                                        Text("Buat")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showNewFolderDialog = false }) { Text("Batal") }
                                }
                            )
                        }

                        // New File Dialog
                        if (showNewFileDialog) {
                            var filePath by remember { mutableStateOf(if (currentPath.isNotBlank()) "$currentPath/new_file.txt" else "new_file.txt") }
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
                                            label = { Text("Isi Berkas") },
                                            minLines = 3,
                                            maxLines = 6,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val cleanPath = filePath.trim().removePrefix("/")
                                            if (cleanPath.isNotBlank()) {
                                                val bytes = fileContent.toByteArray(Charsets.UTF_8)
                                                val entry = FileEntry(
                                                    path = cleanPath,
                                                    contentBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                                                    size = bytes.size.toLong(),
                                                    isSelected = true
                                                )
                                                appViewModel.applyStagedEntriesMerge(listOf(entry), replaceConflicts = true)
                                                showNewFileDialog = false
                                                toastController.showSuccess("Berkas $cleanPath dibuat!")
                                            }
                                        },
                                        enabled = filePath.isNotBlank()
                                    ) {
                                        Text("Buat Berkas")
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
                                                appViewModel.updateUploader { cur ->
                                                    cur.copy(
                                                        entries = cur.entries.map {
                                                            if (it.path == target.path) it.copy(path = nextPath, rawRelativePath = nextPath) else it
                                                        }
                                                    )
                                                }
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
                            var destFolder by remember { mutableStateOf("") }
                            AlertDialog(
                                onDismissRequest = { itemToCopy = null; itemToMove = null },
                                title = { Text(if (isCopy) "Salin Berkas ke Folder" else "Pindahkan Berkas ke Folder") },
                                text = {
                                    OutlinedTextField(
                                        value = destFolder,
                                        onValueChange = { destFolder = it },
                                        label = { Text("Folder Tujuan (e.g. src/utils)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val folder = destFolder.trim().trim('/')
                                            val fileName = target.path.substringAfterLast('/')
                                            val nextPath = if (folder.isBlank()) fileName else "$folder/$fileName"
                                            itemToCopy = null
                                            itemToMove = null
                                            appViewModel.updateUploader { cur ->
                                                val updated = if (isCopy) {
                                                    cur.entries + target.copy(path = nextPath, rawRelativePath = nextPath)
                                                } else {
                                                    cur.entries.map { if (it.path == target.path) it.copy(path = nextPath, rawRelativePath = nextPath) else it }
                                                }
                                                cur.copy(entries = updated)
                                            }
                                            toastController.showSuccess("Berhasil ${if (isCopy) "disalin" else "dipindahkan"} ke $nextPath")
                                        },
                                        enabled = true
                                    ) {
                                        Text("Proses")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { itemToCopy = null; itemToMove = null }) { Text("Batal") }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
