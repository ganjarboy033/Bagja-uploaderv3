package com.example.xiyu.util

import com.example.xiyu.data.model.FileEntry
import com.example.xiyu.data.model.GitTreeNode
import com.example.xiyu.data.model.RepoContentItem
import com.example.xiyu.ui.components.ProgressMath
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class FolderSizeSummary(
    val fileCount: Int,
    val totalBytes: Long
)

enum class ExplorerCategoryFilter(val key: String, val label: String) {
    ALL("ALL", "Semua"),
    DIR("DIR", "Folder"),
    CODE("CODE", "Kode & Config"),
    IMAGE("IMAGE", "Gambar"),
    MEDIA("MEDIA", "Media"),
    ARCHIVE("ARCHIVE", "Arsip"),
    LARGE("LARGE", "Besar >1MB")
}

enum class ExplorerSortMode(val key: String, val label: String) {
    FOLDER_FIRST("FOLDER_FIRST", "Folder Dulu"),
    NAME_ASC("NAME_ASC", "Nama A–Z"),
    SIZE_DESC("SIZE_DESC", "Terbesar"),
    SIZE_ASC("SIZE_ASC", "Terkecil")
}

object RepoTreeUtils {

    private val CODE_EXTS = setOf(
        "kt", "java", "ts", "tsx", "js", "jsx", "py", "json", "yml", "yaml",
        "xml", "gradle", "kts", "md", "html", "css", "scss", "sh", "pro",
        "properties", "toml", "c", "cpp", "h", "go", "rs", "rb", "php", "sql", "env"
    )
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "bmp", "ico")
    private val MEDIA_EXTS = setOf("mp4", "mkv", "webm", "mov", "mp3", "wav", "ogg", "m4a", "aac")
    private val ARCHIVE_EXTS = setOf("zip", "apk", "aab", "jar", "tar", "gz", "7z", "rar")

    /**
     * Aggregates original byte size and recursive file count for every directory path in [nodes].
     * Key "" represents the repository root total.
     */
    fun computeFolderSizes(nodes: List<GitTreeNode>): Map<String, FolderSizeSummary> {
        val counts = HashMap<String, Int>()
        val bytes = HashMap<String, Long>()

        nodes.forEach { node ->
            if (node.type == "blob") {
                val clean = node.path.replace("\\", "/").trimStart('/')
                if (clean.isNotEmpty()) {
                    val fileSize = (node.size ?: 0L).coerceAtLeast(0L)
                    counts[""] = (counts[""] ?: 0) + 1
                    bytes[""] = (bytes[""] ?: 0L) + fileSize

                    var idx = clean.indexOf('/')
                    while (idx > 0) {
                        val folderPath = clean.substring(0, idx)
                        counts[folderPath] = (counts[folderPath] ?: 0) + 1
                        bytes[folderPath] = (bytes[folderPath] ?: 0L) + fileSize
                        idx = clean.indexOf('/', idx + 1)
                    }
                }
            }
        }

        val result = LinkedHashMap<String, FolderSizeSummary>(counts.size)
        counts.keys.forEach { key ->
            result[key] = FolderSizeSummary(
                fileCount = counts[key] ?: 0,
                totalBytes = bytes[key] ?: 0L
            )
        }
        return result
    }

    /**
     * Computes recursive folder stats from Staging [FileEntry] items.
     */
    fun computeFolderSizesFromEntries(entries: List<FileEntry>): Map<String, FolderSizeSummary> {
        val counts = HashMap<String, Int>()
        val bytes = HashMap<String, Long>()

        entries.forEach { entry ->
            val clean = entry.path.replace("\\", "/").trimStart('/')
            if (clean.isNotEmpty()) {
                val fileSize = (entry.size ?: 0L).coerceAtLeast(0L)
                counts[""] = (counts[""] ?: 0) + 1
                bytes[""] = (bytes[""] ?: 0L) + fileSize

                var idx = clean.indexOf('/')
                while (idx > 0) {
                    val folderPath = clean.substring(0, idx)
                    counts[folderPath] = (counts[folderPath] ?: 0) + 1
                    bytes[folderPath] = (bytes[folderPath] ?: 0L) + fileSize
                    idx = clean.indexOf('/', idx + 1)
                }
            }
        }

        val result = LinkedHashMap<String, FolderSizeSummary>(counts.size)
        counts.keys.forEach { key ->
            result[key] = FolderSizeSummary(
                fileCount = counts[key] ?: 0,
                totalBytes = bytes[key] ?: 0L
            )
        }
        return result
    }

    /**
     * Converts recursive [GitTreeNode] items strictly under [currentPath] into [RepoContentItem]
     * list for recursive in-folder search & quick filtering.
     */
    fun collectRecursiveItemsUnderPrefix(
        nodes: List<GitTreeNode>,
        currentPath: String
    ): List<RepoContentItem> {
        val cleanRoot = currentPath.replace("\\", "/").trim('/')
        val prefix = if (cleanRoot.isEmpty()) "" else "$cleanRoot/"
        return nodes.mapNotNull { node ->
            val clean = node.path.replace("\\", "/").trim('/')
            if (clean.isEmpty()) return@mapNotNull null
            if (prefix.isNotEmpty() && !clean.startsWith(prefix)) return@mapNotNull null

            val itemType = if (node.type == "tree") "dir" else "file"
            RepoContentItem(
                name = clean.substringAfterLast('/'),
                path = clean,
                sha = node.sha,
                size = (node.size ?: 0L).coerceAtLeast(0L),
                type = itemType
            )
        }
    }

    fun matchesCategory(item: RepoContentItem, categoryKey: String, folderSizes: Map<String, FolderSizeSummary>): Boolean {
        val isDir = item.type == "dir"
        val ext = item.name.substringAfterLast('.', "").lowercase()
        val effectiveSize = if (isDir) (folderSizes[item.path]?.totalBytes ?: item.size) else item.size
        return when (categoryKey) {
            ExplorerCategoryFilter.DIR.key -> isDir
            ExplorerCategoryFilter.CODE.key -> !isDir && (ext in CODE_EXTS || item.name.startsWith(".") || !item.name.contains('.'))
            ExplorerCategoryFilter.IMAGE.key -> !isDir && ext in IMAGE_EXTS
            ExplorerCategoryFilter.MEDIA.key -> !isDir && ext in MEDIA_EXTS
            ExplorerCategoryFilter.ARCHIVE.key -> !isDir && ext in ARCHIVE_EXTS
            ExplorerCategoryFilter.LARGE.key -> effectiveSize >= 1024L * 1024L
            else -> true
        }
    }

    fun filterAndSortItems(
        items: List<RepoContentItem>,
        query: String,
        categoryKey: String,
        sortMode: ExplorerSortMode,
        folderSizes: Map<String, FolderSizeSummary>
    ): List<RepoContentItem> {
        val q = query.trim()
        val filtered = items.filter { item ->
            val matchesCat = matchesCategory(item, categoryKey, folderSizes)
            val matchesQuery = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.path.contains(q, ignoreCase = true)
            matchesCat && matchesQuery
        }

        fun effectiveSize(item: RepoContentItem): Long {
            return if (item.type == "dir") (folderSizes[item.path]?.totalBytes ?: item.size) else item.size
        }

        return when (sortMode) {
            ExplorerSortMode.FOLDER_FIRST -> filtered.sortedWith(
                compareBy<RepoContentItem>({ it.type != "dir" }, { it.path.lowercase() })
            )
            ExplorerSortMode.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
            ExplorerSortMode.SIZE_DESC -> filtered.sortedWith(
                compareByDescending<RepoContentItem> { effectiveSize(it) }
                    .thenBy { it.name.lowercase() }
            )
            ExplorerSortMode.SIZE_ASC -> filtered.sortedWith(
                compareBy<RepoContentItem> { effectiveSize(it) }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    /**
     * Packages all staged [FileEntry] items matching [folderPrefix] (or all entries if blank)
     * into [outputStream] as a ZIP archive while emitting deterministic 0–100% progress.
     */
    fun writeStagingFolderZip(
        entries: List<FileEntry>,
        folderPrefix: String,
        outputStream: OutputStream,
        readBytes: (FileEntry) -> ByteArray,
        onProgress: (processed: Int, total: Int, percent: Int, currentPath: String) -> Unit = { _, _, _, _ -> }
    ): Int {
        val cleanFolder = folderPrefix.replace("\\", "/").trim('/')
        val matchPrefix = if (cleanFolder.isEmpty()) "" else "$cleanFolder/"
        val parentBase = if (cleanFolder.contains('/')) cleanFolder.substringBeforeLast('/') + "/" else ""

        val targetEntries = entries.filter { entry ->
            val clean = entry.path.replace("\\", "/").trimStart('/')
            if (matchPrefix.isEmpty()) clean.isNotEmpty()
            else clean.startsWith(matchPrefix) || clean == cleanFolder
        }

        if (targetEntries.isEmpty()) {
            ZipOutputStream(outputStream).use { /* empty zip */ }
            onProgress(0, 0, 100, cleanFolder)
            return 0
        }

        val total = targetEntries.size
        onProgress(0, total, 2, targetEntries.first().path)

        ZipOutputStream(outputStream).use { zos ->
            targetEntries.forEachIndexed { idx, entry ->
                val cleanPath = entry.path.replace("\\", "/").trimStart('/')
                val zipEntryPath = if (cleanFolder.isEmpty()) {
                    cleanPath
                } else if (parentBase.isNotEmpty() && cleanPath.startsWith(parentBase)) {
                    cleanPath.removePrefix(parentBase)
                } else {
                    cleanPath
                }.trimStart('/')

                if (zipEntryPath.isNotBlank()) {
                    val bytes = readBytes(entry)
                    zos.putNextEntry(ZipEntry(zipEntryPath))
                    zos.write(bytes)
                    zos.closeEntry()
                }
                val pct = ProgressMath.fractionPercent(idx + 1, total, minPct = 5, maxPct = 100)
                onProgress(idx + 1, total, pct, cleanPath)
            }
        }
        return total
    }
}
