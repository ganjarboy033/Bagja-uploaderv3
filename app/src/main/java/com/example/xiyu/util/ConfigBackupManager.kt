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
            parsed.copy(
                githubApiUrl = parsed.githubApiUrl.ifBlank { "https://api.github.com/" },
                defaultBranch = parsed.defaultBranch.ifBlank { "main" },
                themeSettings = parsed.themeSettings.copy(
                    fontScale = parsed.themeSettings.fontScale.coerceIn(0.8f, 1.4f),
                    cornerRadiusDp = parsed.themeSettings.cornerRadiusDp.coerceIn(6, 28)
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
