package com.example.xiyu.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.xiyu.data.model.DownloadRecord
import com.example.xiyu.ui.components.*
import com.example.xiyu.ui.theme.*
import com.example.xiyu.util.PublicDownloadsHelper
import com.example.xiyu.util.ZipExtractor
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DownloadsScreen(
    appViewModel: AppStateViewModel,
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toastController = LocalToastController.current
    val downloads by appViewModel.downloads.collectAsState()
    val configState by appViewModel.repository.dbHelper.configState.collectAsState()

    var isRefreshing by remember { mutableStateOf(false) }
    var downloadSearchQuery by remember { mutableStateOf("") }
    var downloadTypeFilter by remember { mutableStateOf("ALL") }
    var recordToDelete by remember { mutableStateOf<DownloadRecord?>(null) }
    var recordToInspect by remember { mutableStateOf<Pair<DownloadRecord, ByteArray>?>(null) }
    var recordPendingExport by remember { mutableStateOf<DownloadRecord?>(null) }
    var busyExtractId by remember { mutableStateOf<Long?>(null) }
    var busyPublicSaveId by remember { mutableStateOf<Long?>(null) }
    var downloadProgress by remember { mutableStateOf(OperationProgressState()) }
    var pendingInstallRecord by remember { mutableStateOf<DownloadRecord?>(null) }

    fun launchApkInstaller(record: DownloadRecord) {
        scope.launch {
            try {
                val f = File(record.localPath)
                if (!f.exists() || f.length() <= 0L) {
                    toastController.showError("Berkas APK tidak ditemukan atau kosong (${record.fileName})")
                    return@launch
                }

                val isValidApk = withContext(Dispatchers.IO) {
                    runCatching {
                        val pm = context.packageManager
                        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageArchiveInfo(f.absolutePath, PackageManager.PackageInfoFlags.of(0L))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getPackageArchiveInfo(f.absolutePath, 0)
                        }
                        pkgInfo != null
                    }.getOrDefault(false)
                }

                if (!isValidApk) {
                    toastController.showError("Berkas APK rusak atau bukan paket Android yang valid (${record.fileName})")
                    return@launch
                }

                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    f
                )
                val activity = context.findHostActivity()
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    clipData = ClipData.newRawUri(f.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (activity == null) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                (activity ?: context).startActivity(installIntent)
            } catch (e: Exception) {
                toastController.showError("Gagal membuka installer APK: ${e.localizedMessage ?: "Tidak ada aplikasi installer"}")
            }
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val pending = pendingInstallRecord
        pendingInstallRecord = null
        if (pending != null) {
            if (context.packageManager.canRequestPackageInstalls()) {
                launchApkInstaller(pending)
            } else {
                toastController.showInfo("Izin 'Instal aplikasi tidak dikenal' belum diaktifkan.")
            }
        }
    }

    fun requestOrLaunchApkInstall(record: DownloadRecord) {
        val f = File(record.localPath)
        if (!f.exists() || f.length() <= 0L) {
            toastController.showError("Berkas APK tidak ditemukan atau kosong")
            return
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            pendingInstallRecord = record
            toastController.showInfo("Aktifkan izin 'Instal aplikasi tidak dikenal' lalu kembali untuk melanjutkan instalasi.")
            runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
                unknownSourcesLauncher.launch(settingsIntent)
            }.onFailure { err ->
                pendingInstallRecord = null
                toastController.showError("Tidak dapat membuka pengaturan izin instalasi: ${err.localizedMessage}")
            }
            return
        }
        launchApkInstaller(record)
    }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val target = recordPendingExport
        recordPendingExport = null
        if (uri != null && target != null) {
            scope.launch {
                try {
                    downloadProgress = OperationProgressState(true, "Mengekspor ${target.fileName}...", 10)
                    toastController.showProgress("Mengekspor ${target.fileName}...", 10)
                    withContext(Dispatchers.IO) {
                        val src = File(target.localPath)
                        if (!src.exists()) throw IllegalStateException("File internal tidak ditemukan")
                        val total = src.length().coerceAtLeast(1L)
                        var copied = 0L
                        var lastPct = 10
                        val buf = ByteArray(8192)
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            src.inputStream().use { inp ->
                                var n: Int
                                while (inp.read(buf).also { n = it } != -1) {
                                    out.write(buf, 0, n)
                                    copied += n
                                    val pct = ProgressMath.streamDownloadPercent(copied, total, 12, 99)
                                    if (pct > lastPct) {
                                        lastPct = pct
                                        scope.launch {
                                            downloadProgress = OperationProgressState(true, "Mengekspor ${target.fileName}...", pct)
                                            toastController.showProgress("Mengekspor ${target.fileName}...", pct)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    downloadProgress = OperationProgressState()
                    toastController.showSuccess("Disimpan ke penyimpanan perangkat: ${target.fileName}")
                } catch (e: Exception) {
                    downloadProgress = OperationProgressState()
                    toastController.showError("Gagal mengekspor file: ${e.localizedMessage}")
                }
            }
        }
    }

    val sdf = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (tokens.isGlass) Color.Transparent else palette.cream)
            .padding(horizontal = if (tokens.isCompact) 12.dp else 16.dp, vertical = if (tokens.isCompact) 8.dp else 10.dp)
            .testTag("downloads_screen")
    ) {
        // Header with Manual Refresh Control
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "KRUZENLAB DOWNLOADS ⚡",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.rose,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = "Artifak & Unduhan (${downloads.size})",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = palette.dark
                )
                ThinHighlightText("Ekstrak (Unzip) atau simpan ZIP utuh langsung ke folder Download/ HP.", color = palette.textMuted)
            }

            RefreshIconButton(
                isRefreshing = isRefreshing,
                contentDescription = "Refresh Downloads",
                onClick = {
                    isRefreshing = true
                    appViewModel.refreshDownloads()
                    isRefreshing = false
                    toastController.showSuccess("Daftar unduhan diperbarui (${downloads.size} berkas)")
                },
                modifier = Modifier.testTag("refresh_downloads_btn")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        ListSearchAndFilterBar(
            searchQuery = downloadSearchQuery,
            onSearchQueryChange = { downloadSearchQuery = it },
            searchPlaceholder = "🔍 Cari nama berkas atau repositori...",
            filterOptions = listOf(
                "ALL" to "Semua (${downloads.size})",
                "apk" to "APK",
                "zip" to "ZIP",
                "log" to "Log",
                "OTHER" to "Lainnya"
            ),
            selectedFilterKey = downloadTypeFilter,
            onSelectFilterKey = { downloadTypeFilter = it },
            searchTestTag = "downloads_search_input"
        )

        Spacer(modifier = Modifier.height(10.dp))

        OperationProgressCard(
            progress = downloadProgress,
            modifier = Modifier.padding(bottom = 8.dp),
            testTagName = "downloads_operation_progress_card"
        )

        val filteredDownloads = remember(downloads, downloadSearchQuery, downloadTypeFilter) {
            val q = downloadSearchQuery.trim()
            downloads.filter { item ->
                val matchesType = when (downloadTypeFilter) {
                    "ALL" -> true
                    "OTHER" -> item.fileType !in listOf("apk", "zip", "log")
                    else -> item.fileType.equals(downloadTypeFilter, ignoreCase = true)
                }
                val matchesQuery = q.isEmpty() ||
                    item.fileName.contains(q, ignoreCase = true) ||
                    item.repoFullName.contains(q, ignoreCase = true) ||
                    item.fileType.contains(q, ignoreCase = true)
                matchesType && matchesQuery
            }
        }

        if (filteredDownloads.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.DownloadForOffline,
                        contentDescription = null,
                        tint = palette.rose,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (downloads.isEmpty()) "Belum ada berkas tersimpan." else "Tidak ada berkas yang cocok dengan filter.",
                        fontWeight = FontWeight.SemiBold,
                        color = palette.dark
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    ThinHighlightText(
                        text = if (downloads.isEmpty()) "Unduh artifak build atau simpan log dari tab Workflows / CI/CD Monitor." else "Coba ubah kata kunci atau kategori berkas.",
                        color = palette.textMuted
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(tokens.itemSpacing)
            ) {
                items(filteredDownloads, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(tokens.cardCornerRadius),
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(tokens.cardPadding)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .background(palette.palePink, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = when (item.fileType) {
                                            "apk" -> Icons.Default.Android
                                            "zip" -> Icons.Default.FolderZip
                                            "log" -> Icons.Default.Description
                                            else -> Icons.Default.InsertDriveFile
                                        },
                                        contentDescription = null,
                                        tint = palette.dark,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.dark,
                                        maxLines = 1
                                    )
                                    ThinHighlightText(
                                        text = "${item.repoFullName} · ${ZipExtractor.formatSize(item.sizeBytes)} · ${sdf.format(Date(item.createdAt))}",
                                        color = palette.textMuted
                                    )
                                }
                                ThinHighlightBadge(item.fileType.uppercase())
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (configState.enableAutoInstallApk && item.fileType == "apk") {
                                    Button(
                                        onClick = { requestOrLaunchApkInstall(item) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF15803D),
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("install_apk_btn_${item.id}")
                                    ) {
                                        Icon(Icons.Default.Android, null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Instal APK", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                    }
                                }

                                if (item.fileType == "zip") {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                busyExtractId = item.id
                                                downloadProgress = OperationProgressState(true, "Mengekstrak ${item.fileName}...", 5)
                                                toastController.showProgress("Mengekstrak ${item.fileName}...", 5)
                                                appViewModel.repository.extractZipDownloadEntry(
                                                    downloadRecord = item,
                                                    onProgress = { s, p ->
                                                        val mapped = (p * 0.85).toInt().coerceIn(5, 85)
                                                        scope.launch {
                                                            downloadProgress = OperationProgressState(true, s, mapped, item.fileName)
                                                            toastController.showProgress(s, mapped, item.fileName)
                                                        }
                                                    }
                                                ).fold(
                                                    onSuccess = { list ->
                                                        var pubCount = 0
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                            withContext(Dispatchers.IO) {
                                                                val totalPub = list.size.coerceAtLeast(1)
                                                                list.forEachIndexed { idx, rec ->
                                                                    val pct = ProgressMath.fractionPercent(idx + 1, totalPub, 86, 99)
                                                                    scope.launch {
                                                                        downloadProgress = OperationProgressState(true, "Menyimpan ke Download/ HP...", pct, rec.fileName)
                                                                        toastController.showProgress("Menyimpan ke Download/ HP...", pct, rec.fileName)
                                                                    }
                                                                    val res = PublicDownloadsHelper.saveFileToPublicDownloads(
                                                                        context = context,
                                                                        sourceFile = File(rec.localPath),
                                                                        fileName = rec.fileName
                                                                    )
                                                                    if (res.isSuccess) pubCount++
                                                                }
                                                            }
                                                        }
                                                        busyExtractId = null
                                                        downloadProgress = OperationProgressState()
                                                        val msg = if (pubCount > 0) {
                                                            "Berhasil ekstrak ${list.size} berkas ke tab Downloads & folder Download/ HP!"
                                                        } else {
                                                            "Berhasil mengekstrak ${list.size} berkas ke tab Downloads!"
                                                        }
                                                        toastController.showSuccess(msg)
                                                    },
                                                    onFailure = { err ->
                                                        busyExtractId = null
                                                        downloadProgress = OperationProgressState()
                                                        toastController.showError("Gagal ekstrak: ${err.localizedMessage}")
                                                    }
                                                )
                                            }
                                        },
                                        enabled = busyExtractId == null && busyPublicSaveId == null,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("downloads_extract_zip_btn_${item.id}")
                                    ) {
                                        if (busyExtractId == item.id) {
                                            Text("Ekstrak ${downloadProgress.percent}%", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        } else {
                                            Icon(Icons.Default.Unarchive, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Ekstrak (Unzip)", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                scope.launch {
                                                    busyPublicSaveId = item.id
                                                    downloadProgress = OperationProgressState(true, "Menyimpan ${item.fileName} ke Download/ HP...", 30)
                                                    toastController.showProgress("Menyimpan ${item.fileName} ke Download/ HP...", 30)
                                                    PublicDownloadsHelper.saveFileToPublicDownloads(
                                                        context = context,
                                                        sourceFile = File(item.localPath),
                                                        fileName = item.fileName,
                                                        mimeType = "application/zip"
                                                    ).fold(
                                                        onSuccess = { pubPath ->
                                                            busyPublicSaveId = null
                                                            downloadProgress = OperationProgressState()
                                                            toastController.showSuccess("ZIP utuh disimpan ke $pubPath!")
                                                        },
                                                        onFailure = { err ->
                                                            busyPublicSaveId = null
                                                            downloadProgress = OperationProgressState()
                                                            toastController.showError("Gagal simpan ZIP: ${err.localizedMessage}")
                                                        }
                                                    )
                                                }
                                            } else {
                                                recordPendingExport = item
                                                exportDocumentLauncher.launch(item.fileName)
                                            }
                                        },
                                        enabled = busyExtractId == null && busyPublicSaveId == null,
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("downloads_save_zip_btn_${item.id}")
                                    ) {
                                        if (busyPublicSaveId == item.id) {
                                            Text("Menyimpan ${downloadProgress.percent}%", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        } else {
                                            Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Unduh ZIP (Utuh)", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                scope.launch {
                                                    busyPublicSaveId = item.id
                                                    downloadProgress = OperationProgressState(true, "Menyimpan ${item.fileName} ke HP...", 35)
                                                    toastController.showProgress("Menyimpan ${item.fileName} ke HP...", 35)
                                                    PublicDownloadsHelper.saveFileToPublicDownloads(
                                                        context = context,
                                                        sourceFile = File(item.localPath),
                                                        fileName = item.fileName
                                                    ).fold(
                                                        onSuccess = { pubPath ->
                                                            busyPublicSaveId = null
                                                            downloadProgress = OperationProgressState()
                                                            toastController.showSuccess("Disimpan langsung ke $pubPath!")
                                                        },
                                                        onFailure = { err ->
                                                            busyPublicSaveId = null
                                                            downloadProgress = OperationProgressState()
                                                            toastController.showError("Gagal simpan: ${err.localizedMessage}")
                                                        }
                                                    )
                                                }
                                            } else {
                                                recordPendingExport = item
                                                exportDocumentLauncher.launch(item.fileName)
                                            }
                                        },
                                        enabled = busyPublicSaveId == null,
                                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("downloads_save_public_btn_${item.id}")
                                    ) {
                                        if (busyPublicSaveId == item.id) {
                                            Text("Menyimpan ${downloadProgress.percent}%", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        } else {
                                            Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Simpan ke HP", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val bytes = withContext(Dispatchers.IO) {
                                                    val f = File(item.localPath)
                                                    if (!f.exists()) throw IllegalStateException("File hilang dari penyimpanan internal")
                                                    f.readBytes()
                                                }
                                                recordToInspect = item to bytes
                                            } catch (e: Exception) {
                                                toastController.showError("Gagal membuka: ${e.localizedMessage}")
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(Icons.Default.Visibility, null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Inspeksi", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                }

                                OutlinedButton(
                                    onClick = {
                                        recordPendingExport = item
                                        exportDocumentLauncher.launch(item.fileName)
                                    },
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(Icons.Default.SaveAlt, null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Ekspor", fontSize = 10.sp, maxLines = 1, softWrap = false)
                                }

                                IconButton(
                                    onClick = {
                                        try {
                                            val f = File(item.localPath)
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                f
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "*/*"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Bagikan ${item.fileName}"))
                                        } catch (e: Exception) {
                                            toastController.showError("Gagal membagikan file: ${e.localizedMessage}")
                                        }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = "Bagikan", tint = palette.rose, modifier = Modifier.size(16.dp))
                                }

                                IconButton(
                                    onClick = { recordToDelete = item },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Hapus", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        AttributionFooter()
    }

    if (recordToInspect != null) {
        val (rec, bytes) = recordToInspect!!
        UniversalFileEditorDialog(
            fileName = rec.fileName,
            filePath = "Downloads/${rec.fileName}",
            initialBytes = bytes,
            allowRemoteCommit = false,
            onDismiss = { recordToInspect = null },
            onSaveBytes = { newBytes, _ ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        File(rec.localPath).writeBytes(newBytes)
                    }
                    appViewModel.refreshDownloads()
                    recordToInspect = null
                    toastController.showSuccess("Perubahan berkas lokal disimpan")
                }
            }
        )
    }

    if (recordToDelete != null) {
        val target = recordToDelete!!
        UniversalConfirmDialog(
            title = "Hapus Unduhan Internal?",
            message = "Berkas \"${target.fileName}\" akan dihapus permanen dari penyimpanan internal aplikasi.",
            confirmText = "Hapus",
            isDestructive = true,
            onConfirm = {
                scope.launch {
                    appViewModel.repository.deleteInternalDownload(target)
                    toastController.showSuccess("${target.fileName} dihapus dari Downloads")
                }
            },
            onDismiss = { recordToDelete = null }
        )
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
