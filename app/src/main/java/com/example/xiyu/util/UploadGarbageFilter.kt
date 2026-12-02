package com.example.xiyu.util

import com.example.xiyu.data.model.BuildGarbageScanResult
import com.example.xiyu.data.model.FileEntry

object UploadGarbageFilter {

    private val heavyGarbageSegments = setOf(
        "node_modules",
        ".gradle",
        "build",
        ".git",
        ".cxx",
        "dist",
        ".next",
        ".nuxt",
        "__pycache__",
        ".dart_tool",
        ".idea"
    )

    private val garbageFileNames = setOf(
        ".ds_store",
        "thumbs.db",
        "local.properties"
    )

    private val garbageExtensions = setOf(
        "iml",
        "hprof"
    )

    const val WARNING_FILE_BYTES = 25L * 1024L * 1024L // 25 MB advisory
    const val HTTP_422_RISK_BYTES = 50L * 1024L * 1024L // 50 MB Git Blob API risk

    fun isGarbagePath(path: String): Boolean {
        val clean = path.replace("\\", "/").trim().removePrefix("/")
        val segments = clean.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return false
        val dirs = if (segments.size > 1) segments.dropLast(1) else emptyList()
        if (dirs.any { it.lowercase() in heavyGarbageSegments }) return true
        val fileName = segments.last().lowercase()
        if (fileName in garbageFileNames) return true
        val ext = fileName.substringAfterLast('.', "")
        if (ext.isNotBlank() && ext in garbageExtensions) return true
        return false
    }

    fun scanEntries(entries: List<FileEntry>): BuildGarbageScanResult {
        val garbagePaths = mutableSetOf<String>()
        var garbageBytes = 0L
        val warningPaths = mutableSetOf<String>()
        val overLimitPaths = mutableSetOf<String>()

        entries.forEach { entry ->
            if (isGarbagePath(entry.path)) {
                garbagePaths.add(entry.path)
                garbageBytes += entry.size
            }
            if (entry.size >= HTTP_422_RISK_BYTES) {
                overLimitPaths.add(entry.path)
            } else if (entry.size >= WARNING_FILE_BYTES) {
                warningPaths.add(entry.path)
            }
        }

        return BuildGarbageScanResult(
            totalFiles = entries.size,
            garbagePaths = garbagePaths,
            garbageBytes = garbageBytes,
            oversizedWarningPaths = warningPaths,
            overLimitPaths = overLimitPaths
        )
    }
}
