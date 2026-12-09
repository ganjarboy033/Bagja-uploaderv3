package com.example.xiyu.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.xiyu.data.model.FileEntry
import com.example.xiyu.ui.components.ProgressMath
import java.io.File
import java.io.FileOutputStream

data class FolderImportResult(
    val folderName: String,
    val entries: List<FileEntry>,
    val totalBytes: Long
)

object FolderImporter {

    private data class DiscoveredDocFile(
        val docUri: Uri,
        val relPath: String,
        val name: String,
        val estimatedSize: Long
    )

    /**
     * Zero-permission recursive traversal of a user-selected directory via Android SAF (OpenDocumentTree).
     * Streams every file (all extensions & dotfiles unrestricted) directly to disk staging up to 100 MB/file
     * and 500 MB cumulative batch, emitting deterministic 0–100% progress.
     */
    fun importFolderToStaging(
        context: Context,
        treeUri: Uri,
        stagingDir: File,
        removeGit: Boolean = false,
        includeParentFolder: Boolean = false,
        smartGitignore: Boolean = false,
        onProgress: (fileCount: Int, currentPath: String, cumulativeBytes: Long) -> Unit = { _, _, _ -> },
        onProgressPercent: (percent: Int, fileCount: Int, currentPath: String, cumulativeBytes: Long) -> Unit = { _, _, _, _ -> }
    ): FolderImportResult {
        if (!stagingDir.exists()) stagingDir.mkdirs()

        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootFolderName = resolveDocumentDisplayName(context, treeUri, rootDocId)
            .ifBlank { "SelectedFolder" }

        onProgressPercent(4, 0, "Memindai struktur folder $rootFolderName...", 0L)

        val discovered = mutableListOf<DiscoveredDocFile>()
        fun collect(parentDocId: String, relativeDirPrefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )

            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val childDocId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val childName = if (nameCol >= 0) cursor.getString(nameCol) else continue
                    val mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                    val sizeHint = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L

                    val relPath = if (relativeDirPrefix.isEmpty()) {
                        ZipExtractor.cleanPath(childName)
                    } else {
                        ZipExtractor.cleanPath("$relativeDirPrefix/$childName")
                    }

                    if (ZipExtractor.shouldSkip(relPath, removeGit, smartGitignore = false)) {
                        continue
                    }

                    val isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDirectory) {
                        collect(childDocId, relPath)
                    } else {
                        if (discovered.size >= ZipExtractor.MAX_FILES_COUNT) {
                            throw IllegalStateException("Maksimal ${ZipExtractor.MAX_FILES_COUNT} berkas dalam satu batch upload.")
                        }
                        val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                        discovered.add(DiscoveredDocFile(fileUri, relPath, childName, sizeHint))
                    }
                }
            }
        }

        collect(rootDocId, "")

        val entries = mutableListOf<FileEntry>()
        var cumulativeBytes = 0L
        val buffer = ByteArray(8192)
        var parsedGitignore = SmartGitignoreFilter.ParsedRules()
        val totalFiles = discovered.size.coerceAtLeast(1)
        onProgressPercent(8, 0, "${discovered.size} berkas ditemukan...", 0L)

        discovered.forEachIndexed { idx, doc ->
            if (ZipExtractor.shouldSkip(doc.relPath, removeGit, smartGitignore, parsedGitignore)) {
                return@forEachIndexed
            }

            val stagedFile = File(stagingDir, "dir_$idx.bin")
            var fileTotal = 0L
            val input = resolver.openInputStream(doc.docUri)
                ?: throw IllegalStateException("Tidak dapat membuka berkas: ${doc.relPath}")

            input.use { stream ->
                FileOutputStream(stagedFile).use { fos ->
                    var n: Int
                    while (stream.read(buffer).also { n = it } != -1) {
                        fileTotal += n
                        cumulativeBytes += n
                        if (fileTotal > ZipExtractor.MAX_FILE_BYTES) {
                            stagedFile.delete()
                            throw IllegalStateException("File \"${doc.relPath}\" melebihi batas 100 MB per file.")
                        }
                        if (cumulativeBytes > ZipExtractor.MAX_BATCH_BYTES) {
                            stagedFile.delete()
                            throw IllegalStateException("Total ukuran folder melebihi batas 500 MB per batch.")
                        }
                        fos.write(buffer, 0, n)
                    }
                }
            }

            if (smartGitignore && doc.name.equals(".gitignore", ignoreCase = true) && fileTotal <= 256 * 1024) {
                runCatching {
                    parsedGitignore = SmartGitignoreFilter.parseGitignoreText(stagedFile.readText())
                }
            }

            val finalPath = if (includeParentFolder) "$rootFolderName/${doc.relPath}" else doc.relPath
            entries.add(
                FileEntry(
                    path = finalPath,
                    contentBase64 = "",
                    size = fileTotal,
                    isSelected = true,
                    rawRelativePath = doc.relPath,
                    localStagingPath = stagedFile.absolutePath
                )
            )
            val pct = ProgressMath.fractionPercent(idx + 1, totalFiles, 8, 98)
            onProgress(entries.size, finalPath, cumulativeBytes)
            onProgressPercent(pct, entries.size, finalPath, cumulativeBytes)
        }

        val filteredEntries = if (smartGitignore && (parsedGitignore.directoryNames.isNotEmpty() || parsedGitignore.exactNames.isNotEmpty() || parsedGitignore.extensions.isNotEmpty())) {
            entries.filterNot { entry ->
                val skip = SmartGitignoreFilter.shouldIgnore(entry.rawRelativePath, true, parsedGitignore)
                if (skip && !entry.localStagingPath.isNullOrBlank()) {
                    runCatching { File(entry.localStagingPath).delete() }
                }
                skip
            }
        } else {
            entries
        }

        onProgressPercent(100, filteredEntries.size, "Impor folder selesai!", filteredEntries.sumOf { it.size })

        return FolderImportResult(
            folderName = rootFolderName,
            entries = filteredEntries,
            totalBytes = filteredEntries.sumOf { it.size }
        )
    }

    private fun resolveDocumentDisplayName(context: Context, treeUri: Uri, docId: String): String {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        try {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) {
                        val value = cursor.getString(idx)
                        if (!value.isNullOrBlank()) return value
                    }
                }
            }
        } catch (_: Exception) {}
        return treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "SelectedFolder"
    }
}
