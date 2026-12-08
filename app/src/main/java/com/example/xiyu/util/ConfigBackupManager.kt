package com.example.xiyu.util

import com.example.xiyu.data.database.AppConfigEntity
import com.example.xiyu.data.model.AppConfigBackupPayload
import com.example.xiyu.data.model.RepoWebhookEntity
import com.google.gson.GsonBuilder

object ConfigBackupManager {

    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun exportToJson(
        config: AppConfigEntity,
        webhooks: List<RepoWebhookEntity>
    ): String {
        val payload = AppConfigBackupPayload(
            version = 1,
            exportedAt = System.currentTimeMillis(),
            githubApiUrl = config.githubApiUrl,
            defaultBranch = config.defaultBranch,
            autoReadme = config.autoReadme,
            autoLicense = config.autoLicense,
            autoGitignore = config.autoGitignore,
            useFastHighSpeedEditor = config.useFastHighSpeedEditor,
            enableZipDeepEditor = config.enableZipDeepEditor,
            enableSystemNotifications = config.enableSystemNotifications,
            enableLogErrorAdvisor = config.enableLogErrorAdvisor,
            enableBranchCompare = config.enableBranchCompare,
            enableAutoInstallApk = config.enableAutoInstallApk,
            enableSmartGitignore = config.enableSmartGitignore,
            enableRateLimitPacer = config.enableRateLimitPacer,
            enableVercelWebhook = config.enableVercelWebhook,
            enableGlobalRepoSearch = config.enableGlobalRepoSearch,
            themeSettings = config.themeSettings,
            webhooks = webhooks
        )
        return gson.toJson(payload)
    }

    fun parseBackupJson(jsonText: String): Result<AppConfigBackupPayload> {
        return runCatching {
            val cleaned = jsonText.trim()
            require(cleaned.startsWith("{")) { "Format file JSON backup tidak valid." }
            val parsed = gson.fromJson(cleaned, AppConfigBackupPayload::class.java)
                ?: throw IllegalArgumentException("Gagal membaca isi konfigurasi JSON.")
            val ts = parsed.themeSettings
            parsed.copy(
                githubApiUrl = parsed.githubApiUrl.ifBlank { "https://api.github.com/" },
                defaultBranch = parsed.defaultBranch.ifBlank { "main" },
                themeSettings = ts.copy(
                    fontScale = ts.fontScale.coerceIn(0.8f, 1.4f),
                    cornerRadiusDp = ts.cornerRadiusDp.coerceIn(6, 30),
                    nexoraThemeId = ts.nexoraThemeId.ifBlank { "LIQUID" },
                    nexoraDarkMode = ts.nexoraDarkMode.ifBlank { "SYSTEM" },
                    nexoraMotionLevel = ts.nexoraMotionLevel.ifBlank { "PREMIUM" },
                    nexoraCardAlpha = if (ts.nexoraCardAlpha <= 0f) 0.62f else ts.nexoraCardAlpha.coerceIn(0.30f, 0.95f),
                    nexoraGridColumns = if (ts.nexoraGridColumns <= 0) 3 else ts.nexoraGridColumns.coerceIn(2, 5)
                )
            )
        }
    }

    fun mergeBackupIntoConfig(
        current: AppConfigEntity,
        backup: AppConfigBackupPayload
    ): AppConfigEntity {
        return current.copy(
            githubApiUrl = backup.githubApiUrl,
            defaultBranch = backup.defaultBranch,
            autoReadme = backup.autoReadme,
            autoLicense = backup.autoLicense,
            autoGitignore = backup.autoGitignore,
            useFastHighSpeedEditor = backup.useFastHighSpeedEditor,
            enableZipDeepEditor = backup.enableZipDeepEditor,
            enableSystemNotifications = backup.enableSystemNotifications,
            enableLogErrorAdvisor = backup.enableLogErrorAdvisor,
            enableBranchCompare = backup.enableBranchCompare,
            enableAutoInstallApk = backup.enableAutoInstallApk,
            enableSmartGitignore = backup.enableSmartGitignore,
            enableRateLimitPacer = backup.enableRateLimitPacer,
            enableVercelWebhook = backup.enableVercelWebhook,
            enableGlobalRepoSearch = backup.enableGlobalRepoSearch,
            themeSettings = backup.themeSettings
        )
    }
}
