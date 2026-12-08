package com.example.xiyu.data.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.xiyu.data.model.AccountEntity
import com.example.xiyu.data.model.AppConfigBackupPayload
import com.example.xiyu.data.model.DownloadRecord
import com.example.xiyu.data.model.RepoUpstreamEntity
import com.example.xiyu.data.model.RepoWebhookEntity
import com.example.xiyu.data.model.ThemeMode
import com.example.xiyu.data.model.ThemeSettingsEntity
import com.example.xiyu.data.model.UiDensity
import com.example.xiyu.data.model.UploadQueueItem
import com.example.xiyu.util.ConfigBackupManager
import com.example.xiyu.util.NetworkLogDescriber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class AppConfigEntity(
    val clientId: String = "Ov23lizAXWwIXYOXCLKg",
    val clientSecret: String = "1b02b712f931cc0eed574a1c98a581f63d5fadb7",
    val sessionPassword: String = "bagja_uploader_secret_session_key_32char_min",
    val githubApiUrl: String = "https://api.github.com/",
    val defaultBranch: String = "main",
    val autoReadme: Boolean = true,
    val autoLicense: String = "MIT",
    val autoGitignore: String = "Node",
    // 10 Master Feature Toggles (default active, toggleable OFF as safe fallback)
    val useFastHighSpeedEditor: Boolean = true,
    val enableZipDeepEditor: Boolean = true,
    val enableSystemNotifications: Boolean = true,
    val enableLogErrorAdvisor: Boolean = true,
    val enableBranchCompare: Boolean = true,
    val enableAutoInstallApk: Boolean = true,
    val enableSmartGitignore: Boolean = true,
    val enableRateLimitPacer: Boolean = true,
    val enableVercelWebhook: Boolean = true,
    val enableGlobalRepoSearch: Boolean = true,
    // Lightweight Theme Customization
    val themeSettings: ThemeSettingsEntity = ThemeSettingsEntity()
) {
    val effectiveClientId: String
        get() = clientId.ifBlank { "Ov23lizAXWwIXYOXCLKg" }

    val effectiveClientSecret: String
        get() = clientSecret.ifBlank { "1b02b712f931cc0eed574a1c98a581f63d5fadb7" }

    val effectiveSessionPassword: String
        get() = sessionPassword.ifBlank { "bagja_uploader_secret_session_key_32char_min" }
}

data class CommitRecord(
    val id: Long = 0,
    val repoName: String,
    val owner: String,
    val commitSha: String,
    val branch: String,
    val fileCount: Int,
    val commitMessage: String,
    val htmlUrl: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class NetworkLogRecord(
    val id: Long = 0,
    val method: String,
    val url: String,
    val statusCode: Int,
    val durationMs: Long,
    val summary: String,
    val actionSummary: String = "",
    val rawApiMessage: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

class AppDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        const val DATABASE_NAME = "kruzenlab_backend.db"
        const val DATABASE_VERSION = 8

        private const val TABLE_CONFIG = "app_config"
        private const val COL_ID = "id"
        private const val COL_CLIENT_ID = "client_id"
        private const val COL_CLIENT_SECRET = "client_secret"
        private const val COL_SESSION_PASSWORD = "session_password"
        private const val COL_API_URL = "github_api_url"
        private const val COL_DEFAULT_BRANCH = "default_branch"
        private const val COL_AUTO_README = "auto_readme"
        private const val COL_AUTO_LICENSE = "auto_license"
        private const val COL_AUTO_GITIGNORE = "auto_gitignore"
        // v4 feature toggle & theme columns
        private const val COL_FAST_EDITOR = "use_fast_high_speed_editor"
        private const val COL_ZIP_DEEP_EDITOR = "enable_zip_deep_editor"
        private const val COL_SYS_NOTIF = "enable_system_notifications"
        private const val COL_LOG_ADVISOR = "enable_log_error_advisor"
        private const val COL_BRANCH_COMPARE = "enable_branch_compare"
        private const val COL_AUTO_INSTALL_APK = "enable_auto_install_apk"
        private const val COL_SMART_GITIGNORE = "enable_smart_gitignore"
        private const val COL_RATE_PACER = "enable_rate_limit_pacer"
        private const val COL_VERCEL_HOOK = "enable_vercel_webhook"
        private const val COL_GLOBAL_SEARCH = "enable_global_repo_search"
        private const val COL_THEME_MODE = "theme_mode"
        private const val COL_FONT_SCALE = "font_scale"
        private const val COL_CORNER_RADIUS_DP = "corner_radius_dp"
        private const val COL_UI_DENSITY = "ui_density"
        private const val COL_HEX_PRIMARY = "custom_primary_hex"
        private const val COL_HEX_SECONDARY = "custom_secondary_hex"
        private const val COL_HEX_ACCENT = "custom_accent_hex"
        private const val COL_HEX_TEXT = "custom_text_hex"
        // v8 Nexora theme columns
        private const val COL_NEXORA_ENABLED = "nexora_enabled"
        private const val COL_NEXORA_THEME_ID = "nexora_theme_id"
        private const val COL_NEXORA_DARK_MODE = "nexora_dark_mode"
        private const val COL_NEXORA_MOTION = "nexora_motion_level"
        private const val COL_NEXORA_ANIMATED_BG = "nexora_animated_bg"
        private const val COL_NEXORA_CARD_ALPHA = "nexora_card_alpha"
        private const val COL_NEXORA_GRID_COLS = "nexora_grid_columns"
        private const val COL_NEXORA_NAV_LABELS = "nexora_nav_labels"

        private const val TABLE_ACCOUNTS = "saved_accounts"
        private const val COL_ACC_LOGIN = "login"
        private const val COL_ACC_NAME = "name"
        private const val COL_ACC_AVATAR = "avatar_url"
        private const val COL_ACC_TOKEN = "token"
        private const val COL_ACC_IS_OAUTH = "is_oauth"
        private const val COL_ACC_ADDED_AT = "added_at"

        private const val TABLE_COMMITS = "commit_history"
        private const val COL_REPO_NAME = "repo_name"
        private const val COL_OWNER = "owner"
        private const val COL_COMMIT_SHA = "commit_sha"
        private const val COL_BRANCH = "branch"
        private const val COL_FILE_COUNT = "file_count"
        private const val COL_MESSAGE = "commit_message"
        private const val COL_HTML_URL = "html_url"
        private const val COL_TIMESTAMP = "timestamp"

        private const val TABLE_LOGS = "network_logs"
        private const val COL_METHOD = "method"
        private const val COL_URL = "url"
        private const val COL_STATUS_CODE = "status_code"
        private const val COL_DURATION_MS = "duration_ms"
        private const val COL_SUMMARY = "summary"
        private const val COL_ACTION_SUMMARY = "action_summary"
        private const val COL_RAW_API_MESSAGE = "raw_api_message"

        private const val TABLE_DOWNLOADS = "downloads"
        private const val COL_DL_REPO = "repo_full_name"
        private const val COL_DL_FILENAME = "file_name"
        private const val COL_DL_TYPE = "file_type"
        private const val COL_DL_LOCAL_PATH = "local_path"
        private const val COL_DL_SIZE = "size_bytes"
        private const val COL_DL_RUN_ID = "source_run_id"
        private const val COL_DL_CREATED_AT = "created_at"

        private const val TABLE_UPLOAD_QUEUE = "upload_queue"
        private const val COL_UQ_BATCH_ID = "batch_id"
        private const val COL_UQ_OWNER = "owner"
        private const val COL_UQ_REPO = "repo"
        private const val COL_UQ_BRANCH = "branch"
        private const val COL_UQ_MSG = "commit_message"
        private const val COL_UQ_MODE = "upload_mode"
        private const val COL_UQ_FILE_PATH = "file_path"
        private const val COL_UQ_LOCAL_PATH = "local_staging_path"
        private const val COL_UQ_SIZE = "size_bytes"
        private const val COL_UQ_BLOB_SHA = "blob_sha"
        private const val COL_UQ_STATUS = "status"
        private const val COL_UQ_UPDATED_AT = "updated_at"

        private const val TABLE_WEBHOOKS = "repo_webhooks"
        private const val COL_WH_REPO = "repo_full_name"
        private const val COL_WH_URL = "vercel_hook_url"
        private const val COL_WH_LAST_AT = "last_deployed_at"

        private const val TABLE_UPSTREAMS = "repo_upstreams"
        private const val COL_UP_REPO = "repo_full_name"
        private const val COL_UP_SOURCE = "upstream_full_name"
        private const val COL_UP_BRANCHES = "copied_branches"
        private const val COL_UP_SYNCED_AT = "last_synced_at"

        private const val TABLE_STAGING_FILES = "staging_files"
        private const val COL_ST_PATH = "path"
        private const val COL_ST_RAW_PATH = "raw_relative_path"
        private const val COL_ST_LOCAL_PATH = "local_staging_path"
        private const val COL_ST_CONTENT_B64 = "content_base64"
        private const val COL_ST_SIZE = "size_bytes"
        private const val COL_ST_SELECTED = "is_selected"
        private const val COL_ST_MODIFIED = "is_modified"
        private const val COL_ST_UPDATED_AT = "updated_at"

        @Volatile
        private var instance: AppDatabaseHelper? = null

        fun getInstance(context: Context): AppDatabaseHelper {
            return instance ?: synchronized(this) {
                instance ?: AppDatabaseHelper(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext: Context = context.applicationContext
    private val stagingDbLock = Any()

    private val _configState = MutableStateFlow(AppConfigEntity())
    val configState: StateFlow<AppConfigEntity> = _configState.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<NetworkLogRecord>>(emptyList())
    val recentLogs: StateFlow<List<NetworkLogRecord>> = _recentLogs.asStateFlow()

    private val _latestHttpError = MutableStateFlow<NetworkLogRecord?>(null)
    val latestHttpError: StateFlow<NetworkLogRecord?> = _latestHttpError.asStateFlow()

    private val _commitHistory = MutableStateFlow<List<CommitRecord>>(emptyList())
    val commitHistory: StateFlow<List<CommitRecord>> = _commitHistory.asStateFlow()

    private val _savedAccounts = MutableStateFlow<List<AccountEntity>>(emptyList())
    val savedAccounts: StateFlow<List<AccountEntity>> = _savedAccounts.asStateFlow()

    private val _downloads = MutableStateFlow<List<DownloadRecord>>(emptyList())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    private val _uploadQueue = MutableStateFlow<List<UploadQueueItem>>(emptyList())
    val uploadQueue: StateFlow<List<UploadQueueItem>> = _uploadQueue.asStateFlow()

    private val _repoWebhooks = MutableStateFlow<List<RepoWebhookEntity>>(emptyList())
    val repoWebhooks: StateFlow<List<RepoWebhookEntity>> = _repoWebhooks.asStateFlow()

    private val _repoUpstreams = MutableStateFlow<List<RepoUpstreamEntity>>(emptyList())
    val repoUpstreams: StateFlow<List<RepoUpstreamEntity>> = _repoUpstreams.asStateFlow()

    private val _stagedFiles = MutableStateFlow<List<com.example.xiyu.data.model.FileEntry>>(emptyList())
    val stagedFiles: StateFlow<List<com.example.xiyu.data.model.FileEntry>> = _stagedFiles.asStateFlow()

    private val _modifiedStagedPaths = MutableStateFlow<Set<String>>(emptySet())
    val modifiedStagedPaths: StateFlow<Set<String>> = _modifiedStagedPaths.asStateFlow()

    init {
        loadConfigSynchronously()
        refreshLogsSynchronously()
        refreshCommitsSynchronously()
        refreshAccountsSynchronously()
        refreshDownloadsSynchronously()
        refreshUploadQueueSynchronously()
        refreshWebhooksSynchronously()
        refreshUpstreamsSynchronously()
        refreshStagedFilesSynchronously()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CONFIG (
                $COL_ID INTEGER PRIMARY KEY,
                $COL_CLIENT_ID TEXT,
                $COL_CLIENT_SECRET TEXT,
                $COL_SESSION_PASSWORD TEXT,
                $COL_API_URL TEXT,
                $COL_DEFAULT_BRANCH TEXT,
                $COL_AUTO_README INTEGER,
                $COL_AUTO_LICENSE TEXT,
                $COL_AUTO_GITIGNORE TEXT,
                $COL_FAST_EDITOR INTEGER DEFAULT 1,
                $COL_ZIP_DEEP_EDITOR INTEGER DEFAULT 1,
                $COL_SYS_NOTIF INTEGER DEFAULT 1,
                $COL_LOG_ADVISOR INTEGER DEFAULT 1,
                $COL_BRANCH_COMPARE INTEGER DEFAULT 1,
                $COL_AUTO_INSTALL_APK INTEGER DEFAULT 1,
                $COL_SMART_GITIGNORE INTEGER DEFAULT 1,
                $COL_RATE_PACER INTEGER DEFAULT 1,
                $COL_VERCEL_HOOK INTEGER DEFAULT 1,
                $COL_GLOBAL_SEARCH INTEGER DEFAULT 1,
                $COL_THEME_MODE TEXT DEFAULT 'DEFAULT_BRAND',
                $COL_FONT_SCALE REAL DEFAULT 1.0,
                $COL_CORNER_RADIUS_DP INTEGER DEFAULT 16,
                $COL_UI_DENSITY TEXT DEFAULT 'NYAMAN',
                $COL_HEX_PRIMARY TEXT DEFAULT '',
                $COL_HEX_SECONDARY TEXT DEFAULT '',
                $COL_HEX_ACCENT TEXT DEFAULT '',
                $COL_HEX_TEXT TEXT DEFAULT '',
                $COL_NEXORA_ENABLED INTEGER DEFAULT 1,
                $COL_NEXORA_THEME_ID TEXT DEFAULT 'LIQUID',
                $COL_NEXORA_DARK_MODE TEXT DEFAULT 'SYSTEM',
                $COL_NEXORA_MOTION TEXT DEFAULT 'PREMIUM',
                $COL_NEXORA_ANIMATED_BG INTEGER DEFAULT 1,
                $COL_NEXORA_CARD_ALPHA REAL DEFAULT 0.62,
                $COL_NEXORA_GRID_COLS INTEGER DEFAULT 3,
                $COL_NEXORA_NAV_LABELS INTEGER DEFAULT 1
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ACCOUNTS (
                $COL_ACC_LOGIN TEXT PRIMARY KEY,
                $COL_ACC_NAME TEXT,
                $COL_ACC_AVATAR TEXT,
                $COL_ACC_TOKEN TEXT,
                $COL_ACC_IS_OAUTH INTEGER,
                $COL_ACC_ADDED_AT INTEGER
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_COMMITS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_REPO_NAME TEXT,
                $COL_OWNER TEXT,
                $COL_COMMIT_SHA TEXT,
                $COL_BRANCH TEXT,
                $COL_FILE_COUNT INTEGER,
                $COL_MESSAGE TEXT,
                $COL_HTML_URL TEXT,
                $COL_TIMESTAMP INTEGER
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_LOGS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_METHOD TEXT,
                $COL_URL TEXT,
                $COL_STATUS_CODE INTEGER,
                $COL_DURATION_MS INTEGER,
                $COL_SUMMARY TEXT,
                $COL_ACTION_SUMMARY TEXT DEFAULT '',
                $COL_RAW_API_MESSAGE TEXT DEFAULT '',
                $COL_TIMESTAMP INTEGER
            )
            """.trimIndent()
        )

        createDownloadsAndQueueTables(db)
        createWebhooksTable(db)
        createUpstreamsTable(db)
        createStagingFilesTable(db)

        val initialValues = ContentValues().apply {
            put(COL_ID, 1)
            put(COL_CLIENT_ID, "Ov23lizAXWwIXYOXCLKg")
            put(COL_CLIENT_SECRET, "1b02b712f931cc0eed574a1c98a581f63d5fadb7")
            put(COL_SESSION_PASSWORD, "bagja_uploader_secret_session_key_32char_min")
            put(COL_API_URL, "https://api.github.com/")
            put(COL_DEFAULT_BRANCH, "main")
            put(COL_AUTO_README, 1)
            put(COL_AUTO_LICENSE, "MIT")
            put(COL_AUTO_GITIGNORE, "Node")
            put(COL_FAST_EDITOR, 1)
            put(COL_ZIP_DEEP_EDITOR, 1)
            put(COL_SYS_NOTIF, 1)
            put(COL_LOG_ADVISOR, 1)
            put(COL_BRANCH_COMPARE, 1)
            put(COL_AUTO_INSTALL_APK, 1)
            put(COL_SMART_GITIGNORE, 1)
            put(COL_RATE_PACER, 1)
            put(COL_VERCEL_HOOK, 1)
            put(COL_GLOBAL_SEARCH, 1)
            put(COL_THEME_MODE, ThemeMode.DEFAULT_BRAND.name)
            put(COL_FONT_SCALE, 1.0f)
            put(COL_CORNER_RADIUS_DP, 16)
            put(COL_UI_DENSITY, UiDensity.NYAMAN.name)
            put(COL_HEX_PRIMARY, "")
            put(COL_HEX_SECONDARY, "")
            put(COL_HEX_ACCENT, "")
            put(COL_HEX_TEXT, "")
            put(COL_NEXORA_ENABLED, 1)
            put(COL_NEXORA_THEME_ID, "LIQUID")
            put(COL_NEXORA_DARK_MODE, "SYSTEM")
            put(COL_NEXORA_MOTION, "PREMIUM")
            put(COL_NEXORA_ANIMATED_BG, 1)
            put(COL_NEXORA_CARD_ALPHA, 0.62f)
            put(COL_NEXORA_GRID_COLS, 3)
            put(COL_NEXORA_NAV_LABELS, 1)
        }
        db.insertWithOnConflict(TABLE_CONFIG, null, initialValues, SQLiteDatabase.CONFLICT_IGNORE)
    }

    private fun createDownloadsAndQueueTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_DOWNLOADS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_DL_REPO TEXT,
                $COL_DL_FILENAME TEXT,
                $COL_DL_TYPE TEXT,
                $COL_DL_LOCAL_PATH TEXT,
                $COL_DL_SIZE INTEGER,
                $COL_DL_RUN_ID INTEGER,
                $COL_DL_CREATED_AT INTEGER
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_UPLOAD_QUEUE (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_UQ_BATCH_ID TEXT,
                $COL_UQ_OWNER TEXT,
                $COL_UQ_REPO TEXT,
                $COL_UQ_BRANCH TEXT,
                $COL_UQ_MSG TEXT,
                $COL_UQ_MODE TEXT,
                $COL_UQ_FILE_PATH TEXT,
                $COL_UQ_LOCAL_PATH TEXT,
                $COL_UQ_SIZE INTEGER,
                $COL_UQ_BLOB_SHA TEXT,
                $COL_UQ_STATUS TEXT,
                $COL_UQ_UPDATED_AT INTEGER
            )
            """.trimIndent()
        )
    }

    private fun createWebhooksTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_WEBHOOKS (
                $COL_WH_REPO TEXT PRIMARY KEY,
                $COL_WH_URL TEXT,
                $COL_WH_LAST_AT INTEGER DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createUpstreamsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_UPSTREAMS (
                $COL_UP_REPO TEXT PRIMARY KEY,
                $COL_UP_SOURCE TEXT,
                $COL_UP_BRANCHES TEXT DEFAULT 'main',
                $COL_UP_SYNCED_AT INTEGER DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createStagingFilesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_STAGING_FILES (
                $COL_ST_PATH TEXT PRIMARY KEY,
                $COL_ST_RAW_PATH TEXT,
                $COL_ST_LOCAL_PATH TEXT,
                $COL_ST_CONTENT_B64 TEXT,
                $COL_ST_SIZE INTEGER DEFAULT 0,
                $COL_ST_SELECTED INTEGER DEFAULT 1,
                $COL_ST_MODIFIED INTEGER DEFAULT 0,
                $COL_ST_UPDATED_AT INTEGER DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun ensureTableColumn(db: SQLiteDatabase, tableName: String, columnName: String, definition: String) {
        val existingCols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) existingCols.add(cursor.getString(nameIdx))
            }
        }
        if (!existingCols.contains(columnName)) {
            db.execSQL("ALTER TABLE $tableName ADD COLUMN $columnName $definition")
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            createDownloadsAndQueueTables(db)
            db.execSQL(
                "UPDATE $TABLE_CONFIG SET $COL_CLIENT_ID = 'Ov23lizAXWwIXYOXCLKg' WHERE $COL_CLIENT_ID IS NULL OR $COL_CLIENT_ID = ''"
            )
            db.execSQL(
                "UPDATE $TABLE_CONFIG SET $COL_CLIENT_SECRET = '1b02b712f931cc0eed574a1c98a581f63d5fadb7' WHERE $COL_CLIENT_SECRET IS NULL OR $COL_CLIENT_SECRET = ''"
            )
        }
        if (oldVersion < 4) {
            // Non-destructive upgrade preserving 100% of existing accounts, credentials, commits, downloads & queue
            ensureTableColumn(db, TABLE_CONFIG, COL_FAST_EDITOR, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_ZIP_DEEP_EDITOR, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_SYS_NOTIF, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_LOG_ADVISOR, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_BRANCH_COMPARE, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_AUTO_INSTALL_APK, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_SMART_GITIGNORE, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_RATE_PACER, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_VERCEL_HOOK, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_GLOBAL_SEARCH, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_THEME_MODE, "TEXT DEFAULT 'DEFAULT_BRAND'")
            ensureTableColumn(db, TABLE_CONFIG, COL_FONT_SCALE, "REAL DEFAULT 1.0")
            ensureTableColumn(db, TABLE_CONFIG, COL_HEX_PRIMARY, "TEXT DEFAULT ''")
            ensureTableColumn(db, TABLE_CONFIG, COL_HEX_SECONDARY, "TEXT DEFAULT ''")
            ensureTableColumn(db, TABLE_CONFIG, COL_HEX_ACCENT, "TEXT DEFAULT ''")
            ensureTableColumn(db, TABLE_CONFIG, COL_HEX_TEXT, "TEXT DEFAULT ''")
            createWebhooksTable(db)
        }
        if (oldVersion < 5) {
            ensureTableColumn(db, TABLE_CONFIG, COL_CORNER_RADIUS_DP, "INTEGER DEFAULT 16")
            ensureTableColumn(db, TABLE_CONFIG, COL_UI_DENSITY, "TEXT DEFAULT 'NYAMAN'")
            ensureTableColumn(db, TABLE_LOGS, COL_ACTION_SUMMARY, "TEXT DEFAULT ''")
            ensureTableColumn(db, TABLE_LOGS, COL_RAW_API_MESSAGE, "TEXT DEFAULT ''")
        }
        if (oldVersion < 6) {
            createUpstreamsTable(db)
        }
        if (oldVersion < 7) {
            createStagingFilesTable(db)
        }
        if (oldVersion < 8) {
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_ENABLED, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_THEME_ID, "TEXT DEFAULT 'LIQUID'")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_DARK_MODE, "TEXT DEFAULT 'SYSTEM'")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_MOTION, "TEXT DEFAULT 'PREMIUM'")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_ANIMATED_BG, "INTEGER DEFAULT 1")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_CARD_ALPHA, "REAL DEFAULT 0.62")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_GRID_COLS, "INTEGER DEFAULT 3")
            ensureTableColumn(db, TABLE_CONFIG, COL_NEXORA_NAV_LABELS, "INTEGER DEFAULT 1")
        }
    }

    private fun android.database.Cursor.getIntOrDefault(col: String, default: Int): Int {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else default
    }

    private fun android.database.Cursor.getFloatOrDefault(col: String, default: Float): Float {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getFloat(idx) else default
    }

    private fun android.database.Cursor.getStringOrDefault(col: String, default: String): String {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getString(idx) ?: default else default
    }

    private fun loadConfigSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_CONFIG WHERE $COL_ID = 1", null)
            if (cursor.moveToFirst()) {
                val rawCid = cursor.getStringOrDefault(COL_CLIENT_ID, "")
                val rawCsec = cursor.getStringOrDefault(COL_CLIENT_SECRET, "")
                val themeModeRaw = cursor.getStringOrDefault(COL_THEME_MODE, ThemeMode.DEFAULT_BRAND.name)
                val themeMode = runCatching { ThemeMode.valueOf(themeModeRaw) }.getOrDefault(ThemeMode.DEFAULT_BRAND)
                val densityRaw = cursor.getStringOrDefault(COL_UI_DENSITY, UiDensity.NYAMAN.name)
                val uiDensity = runCatching { UiDensity.valueOf(densityRaw) }.getOrDefault(UiDensity.NYAMAN)

                val entity = AppConfigEntity(
                    clientId = rawCid.ifBlank { "Ov23lizAXWwIXYOXCLKg" },
                    clientSecret = rawCsec.ifBlank { "1b02b712f931cc0eed574a1c98a581f63d5fadb7" },
                    sessionPassword = cursor.getStringOrDefault(COL_SESSION_PASSWORD, "")
                        .ifBlank { "bagja_uploader_secret_session_key_32char_min" },
                    githubApiUrl = cursor.getStringOrDefault(COL_API_URL, "")
                        .ifBlank { "https://api.github.com/" },
                    defaultBranch = cursor.getStringOrDefault(COL_DEFAULT_BRANCH, "")
                        .ifBlank { "main" },
                    autoReadme = cursor.getIntOrDefault(COL_AUTO_README, 1) == 1,
                    autoLicense = cursor.getStringOrDefault(COL_AUTO_LICENSE, "MIT"),
                    autoGitignore = cursor.getStringOrDefault(COL_AUTO_GITIGNORE, "Node"),
                    useFastHighSpeedEditor = cursor.getIntOrDefault(COL_FAST_EDITOR, 1) == 1,
                    enableZipDeepEditor = cursor.getIntOrDefault(COL_ZIP_DEEP_EDITOR, 1) == 1,
                    enableSystemNotifications = cursor.getIntOrDefault(COL_SYS_NOTIF, 1) == 1,
                    enableLogErrorAdvisor = cursor.getIntOrDefault(COL_LOG_ADVISOR, 1) == 1,
                    enableBranchCompare = cursor.getIntOrDefault(COL_BRANCH_COMPARE, 1) == 1,
                    enableAutoInstallApk = cursor.getIntOrDefault(COL_AUTO_INSTALL_APK, 1) == 1,
                    enableSmartGitignore = cursor.getIntOrDefault(COL_SMART_GITIGNORE, 1) == 1,
                    enableRateLimitPacer = cursor.getIntOrDefault(COL_RATE_PACER, 1) == 1,
                    enableVercelWebhook = cursor.getIntOrDefault(COL_VERCEL_HOOK, 1) == 1,
                    enableGlobalRepoSearch = cursor.getIntOrDefault(COL_GLOBAL_SEARCH, 1) == 1,
                    themeSettings = ThemeSettingsEntity(
                        themeMode = themeMode,
                        fontScale = cursor.getFloatOrDefault(COL_FONT_SCALE, 1.0f).coerceIn(0.8f, 1.4f),
                        cornerRadiusDp = cursor.getIntOrDefault(COL_CORNER_RADIUS_DP, 16).coerceIn(6, 28),
                        uiDensity = uiDensity,
                        customPrimaryHex = cursor.getStringOrDefault(COL_HEX_PRIMARY, ""),
                        customSecondaryHex = cursor.getStringOrDefault(COL_HEX_SECONDARY, ""),
                        customAccentHex = cursor.getStringOrDefault(COL_HEX_ACCENT, ""),
                        customTextHex = cursor.getStringOrDefault(COL_HEX_TEXT, ""),
                        nexoraEnabled = cursor.getIntOrDefault(COL_NEXORA_ENABLED, 1) == 1,
                        nexoraThemeId = cursor.getStringOrDefault(COL_NEXORA_THEME_ID, "LIQUID").ifBlank { "LIQUID" },
                        nexoraDarkMode = cursor.getStringOrDefault(COL_NEXORA_DARK_MODE, "SYSTEM").ifBlank { "SYSTEM" },
                        nexoraMotionLevel = cursor.getStringOrDefault(COL_NEXORA_MOTION, "PREMIUM").ifBlank { "PREMIUM" },
                        nexoraAnimatedBg = cursor.getIntOrDefault(COL_NEXORA_ANIMATED_BG, 1) == 1,
                        nexoraCardAlpha = cursor.getFloatOrDefault(COL_NEXORA_CARD_ALPHA, 0.62f).coerceIn(0.30f, 0.95f),
                        nexoraGridColumns = cursor.getIntOrDefault(COL_NEXORA_GRID_COLS, 3).coerceIn(2, 5),
                        nexoraNavLabels = cursor.getIntOrDefault(COL_NEXORA_NAV_LABELS, 1) == 1
                    )
                )
                _configState.value = entity
            }
            cursor.close()
        } catch (_: Exception) {}
    }

    suspend fun saveConfig(config: AppConfigEntity) = withContext(Dispatchers.IO) {
        val normalized = config.copy(
            clientId = config.clientId.trim().ifEmpty { "Ov23lizAXWwIXYOXCLKg" },
            clientSecret = config.clientSecret.trim().ifEmpty { "1b02b712f931cc0eed574a1c98a581f63d5fadb7" },
            sessionPassword = config.sessionPassword.trim().ifEmpty { "bagja_uploader_secret_session_key_32char_min" },
            githubApiUrl = config.githubApiUrl.trim().ifEmpty { "https://api.github.com/" },
            defaultBranch = config.defaultBranch.trim().ifEmpty { "main" }
        )
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_CLIENT_ID, normalized.clientId)
            put(COL_CLIENT_SECRET, normalized.clientSecret)
            put(COL_SESSION_PASSWORD, normalized.sessionPassword)
            put(COL_API_URL, normalized.githubApiUrl)
            put(COL_DEFAULT_BRANCH, normalized.defaultBranch)
            put(COL_AUTO_README, if (normalized.autoReadme) 1 else 0)
            put(COL_AUTO_LICENSE, normalized.autoLicense.trim())
            put(COL_AUTO_GITIGNORE, normalized.autoGitignore.trim())
            put(COL_FAST_EDITOR, if (normalized.useFastHighSpeedEditor) 1 else 0)
            put(COL_ZIP_DEEP_EDITOR, if (normalized.enableZipDeepEditor) 1 else 0)
            put(COL_SYS_NOTIF, if (normalized.enableSystemNotifications) 1 else 0)
            put(COL_LOG_ADVISOR, if (normalized.enableLogErrorAdvisor) 1 else 0)
            put(COL_BRANCH_COMPARE, if (normalized.enableBranchCompare) 1 else 0)
            put(COL_AUTO_INSTALL_APK, if (normalized.enableAutoInstallApk) 1 else 0)
            put(COL_SMART_GITIGNORE, if (normalized.enableSmartGitignore) 1 else 0)
            put(COL_RATE_PACER, if (normalized.enableRateLimitPacer) 1 else 0)
            put(COL_VERCEL_HOOK, if (normalized.enableVercelWebhook) 1 else 0)
            put(COL_GLOBAL_SEARCH, if (normalized.enableGlobalRepoSearch) 1 else 0)
            put(COL_THEME_MODE, normalized.themeSettings.themeMode.name)
            put(COL_FONT_SCALE, normalized.themeSettings.fontScale)
            put(COL_CORNER_RADIUS_DP, normalized.themeSettings.cornerRadiusDp)
            put(COL_UI_DENSITY, normalized.themeSettings.uiDensity.name)
            put(COL_HEX_PRIMARY, normalized.themeSettings.customPrimaryHex.trim())
            put(COL_HEX_SECONDARY, normalized.themeSettings.customSecondaryHex.trim())
            put(COL_HEX_ACCENT, normalized.themeSettings.customAccentHex.trim())
            put(COL_HEX_TEXT, normalized.themeSettings.customTextHex.trim())
            put(COL_NEXORA_ENABLED, if (normalized.themeSettings.nexoraEnabled) 1 else 0)
            put(COL_NEXORA_THEME_ID, normalized.themeSettings.nexoraThemeId.ifBlank { "LIQUID" })
            put(COL_NEXORA_DARK_MODE, normalized.themeSettings.nexoraDarkMode.ifBlank { "SYSTEM" })
            put(COL_NEXORA_MOTION, normalized.themeSettings.nexoraMotionLevel.ifBlank { "PREMIUM" })
            put(COL_NEXORA_ANIMATED_BG, if (normalized.themeSettings.nexoraAnimatedBg) 1 else 0)
            put(COL_NEXORA_CARD_ALPHA, normalized.themeSettings.nexoraCardAlpha.coerceIn(0.30f, 0.95f))
            put(COL_NEXORA_GRID_COLS, normalized.themeSettings.nexoraGridColumns.coerceIn(2, 5))
            put(COL_NEXORA_NAV_LABELS, if (normalized.themeSettings.nexoraNavLabels) 1 else 0)
        }
        val rows = db.update(TABLE_CONFIG, values, "$COL_ID = 1", null)
        if (rows == 0) {
            values.put(COL_ID, 1)
            db.insertWithOnConflict(TABLE_CONFIG, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
        _configState.value = normalized
    }

    // Repo Vercel Webhooks CRUD
    suspend fun saveRepoWebhook(repoFullName: String, url: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) {
            db.delete(TABLE_WEBHOOKS, "$COL_WH_REPO = ?", arrayOf(repoFullName))
        } else {
            val values = ContentValues().apply {
                put(COL_WH_REPO, repoFullName)
                put(COL_WH_URL, cleanUrl)
                put(COL_WH_LAST_AT, 0L)
            }
            db.insertWithOnConflict(TABLE_WEBHOOKS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
        refreshWebhooksSynchronously()
    }

    suspend fun markWebhookDeployed(repoFullName: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_WH_LAST_AT, System.currentTimeMillis())
        }
        db.update(TABLE_WEBHOOKS, values, "$COL_WH_REPO = ?", arrayOf(repoFullName))
        refreshWebhooksSynchronously()
    }

    suspend fun deleteRepoWebhook(repoFullName: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.delete(TABLE_WEBHOOKS, "$COL_WH_REPO = ?", arrayOf(repoFullName))
        refreshWebhooksSynchronously()
    }

    fun getWebhookForRepo(repoFullName: String): RepoWebhookEntity? {
        return _repoWebhooks.value.firstOrNull { it.repoFullName == repoFullName }
    }

    private fun refreshWebhooksSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_WEBHOOKS ORDER BY $COL_WH_REPO ASC", null)
            val list = mutableListOf<RepoWebhookEntity>()
            while (cursor.moveToNext()) {
                list.add(
                    RepoWebhookEntity(
                        repoFullName = cursor.getString(cursor.getColumnIndexOrThrow(COL_WH_REPO)) ?: "",
                        vercelHookUrl = cursor.getString(cursor.getColumnIndexOrThrow(COL_WH_URL)) ?: "",
                        lastDeployedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_WH_LAST_AT))
                    )
                )
            }
            cursor.close()
            _repoWebhooks.value = list
        } catch (_: Exception) {}
    }

    // Duplicate & Upstream Repo Relation CRUD
    suspend fun saveRepoUpstream(entity: RepoUpstreamEntity) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_UP_REPO, entity.repoFullName)
            put(COL_UP_SOURCE, entity.upstreamFullName)
            put(COL_UP_BRANCHES, entity.copiedBranches)
            put(COL_UP_SYNCED_AT, entity.lastSyncedAt)
        }
        db.insertWithOnConflict(TABLE_UPSTREAMS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        refreshUpstreamsSynchronously()
    }

    suspend fun markUpstreamSynced(repoFullName: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_UP_SYNCED_AT, System.currentTimeMillis())
        }
        db.update(TABLE_UPSTREAMS, values, "$COL_UP_REPO = ?", arrayOf(repoFullName))
        refreshUpstreamsSynchronously()
    }

    fun getUpstreamForRepo(repoFullName: String): RepoUpstreamEntity? {
        return _repoUpstreams.value.firstOrNull { it.repoFullName.equals(repoFullName, ignoreCase = true) }
    }

    private fun refreshUpstreamsSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_UPSTREAMS ORDER BY $COL_UP_SYNCED_AT DESC", null)
            val list = mutableListOf<RepoUpstreamEntity>()
            while (cursor.moveToNext()) {
                list.add(
                    RepoUpstreamEntity(
                        repoFullName = cursor.getStringOrDefault(COL_UP_REPO, ""),
                        upstreamFullName = cursor.getStringOrDefault(COL_UP_SOURCE, ""),
                        copiedBranches = cursor.getStringOrDefault(COL_UP_BRANCHES, "main"),
                        lastSyncedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UP_SYNCED_AT))
                    )
                )
            }
            cursor.close()
            _repoUpstreams.value = list
        } catch (_: Exception) {}
    }

    fun exportConfigBackupJson(): String {
        return ConfigBackupManager.exportToJson(_configState.value, _repoWebhooks.value)
    }

    suspend fun importConfigBackupJson(jsonText: String): Result<AppConfigBackupPayload> = withContext(Dispatchers.IO) {
        val parsed = ConfigBackupManager.parseBackupJson(jsonText)
        if (parsed.isFailure) return@withContext Result.failure(parsed.exceptionOrNull()!!)
        val payload = parsed.getOrThrow()
        val mergedConfig = ConfigBackupManager.mergeBackupIntoConfig(_configState.value, payload)
        saveConfig(mergedConfig)
        payload.webhooks.forEach { wh ->
            if (wh.repoFullName.isNotBlank() && wh.vercelHookUrl.isNotBlank()) {
                saveRepoWebhook(wh.repoFullName, wh.vercelHookUrl)
            }
        }
        Result.success(payload)
    }

    // Downloads CRUD
    suspend fun insertDownload(record: DownloadRecord): Long = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_DL_REPO, record.repoFullName)
            put(COL_DL_FILENAME, record.fileName)
            put(COL_DL_TYPE, record.fileType)
            put(COL_DL_LOCAL_PATH, record.localPath)
            put(COL_DL_SIZE, record.sizeBytes)
            if (record.sourceRunId != null) put(COL_DL_RUN_ID, record.sourceRunId) else putNull(COL_DL_RUN_ID)
            put(COL_DL_CREATED_AT, record.createdAt)
        }
        val id = db.insert(TABLE_DOWNLOADS, null, values)
        refreshDownloadsSynchronously()
        id
    }

    suspend fun deleteDownload(id: Long) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.delete(TABLE_DOWNLOADS, "$COL_ID = ?", arrayOf(id.toString()))
        refreshDownloadsSynchronously()
    }

    fun refreshDownloads() {
        refreshDownloadsSynchronously()
    }

    private fun refreshDownloadsSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_DOWNLOADS ORDER BY $COL_DL_CREATED_AT DESC", null)
            val list = mutableListOf<DownloadRecord>()
            while (cursor.moveToNext()) {
                val runIdIdx = cursor.getColumnIndexOrThrow(COL_DL_RUN_ID)
                list.add(
                    DownloadRecord(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                        repoFullName = cursor.getString(cursor.getColumnIndexOrThrow(COL_DL_REPO)) ?: "",
                        fileName = cursor.getString(cursor.getColumnIndexOrThrow(COL_DL_FILENAME)) ?: "",
                        fileType = cursor.getString(cursor.getColumnIndexOrThrow(COL_DL_TYPE)) ?: "asset",
                        localPath = cursor.getString(cursor.getColumnIndexOrThrow(COL_DL_LOCAL_PATH)) ?: "",
                        sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DL_SIZE)),
                        sourceRunId = if (cursor.isNull(runIdIdx)) null else cursor.getLong(runIdIdx),
                        createdAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DL_CREATED_AT))
                    )
                )
            }
            cursor.close()
            _downloads.value = list
        } catch (_: Exception) {}
    }

    // Background Upload Queue Checkpointing
    suspend fun enqueueUploadBatch(items: List<UploadQueueItem>) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { item ->
                val values = ContentValues().apply {
                    put(COL_UQ_BATCH_ID, item.batchId)
                    put(COL_UQ_OWNER, item.owner)
                    put(COL_UQ_REPO, item.repo)
                    put(COL_UQ_BRANCH, item.branch)
                    put(COL_UQ_MSG, item.commitMessage)
                    put(COL_UQ_MODE, item.uploadMode)
                    put(COL_UQ_FILE_PATH, item.filePath)
                    put(COL_UQ_LOCAL_PATH, item.localStagingPath)
                    put(COL_UQ_SIZE, item.sizeBytes)
                    put(COL_UQ_BLOB_SHA, item.blobSha)
                    put(COL_UQ_STATUS, item.status)
                    put(COL_UQ_UPDATED_AT, item.updatedAt)
                }
                db.insert(TABLE_UPLOAD_QUEUE, null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshUploadQueueSynchronously()
    }

    fun getBatchItemsSync(batchId: String): List<UploadQueueItem> {
        val list = mutableListOf<UploadQueueItem>()
        try {
            val db = readableDatabase
            val cursor = db.rawQuery(
                "SELECT * FROM $TABLE_UPLOAD_QUEUE WHERE $COL_UQ_BATCH_ID = ? ORDER BY $COL_ID ASC",
                arrayOf(batchId)
            )
            while (cursor.moveToNext()) {
                list.add(
                    UploadQueueItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                        batchId = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BATCH_ID)),
                        owner = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_OWNER)),
                        repo = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_REPO)),
                        branch = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BRANCH)),
                        commitMessage = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_MSG)),
                        uploadMode = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_MODE)),
                        filePath = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_FILE_PATH)),
                        localStagingPath = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_LOCAL_PATH)),
                        sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UQ_SIZE)),
                        blobSha = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BLOB_SHA)),
                        status = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_STATUS)),
                        updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UQ_UPDATED_AT))
                    )
                )
            }
            cursor.close()
        } catch (_: Exception) {}
        return list
    }

    fun updateQueueItemCheckpointSync(itemId: Long, blobSha: String?, status: String) {
        try {
            val db = writableDatabase
            val values = ContentValues().apply {
                if (blobSha != null) put(COL_UQ_BLOB_SHA, blobSha)
                put(COL_UQ_STATUS, status)
                put(COL_UQ_UPDATED_AT, System.currentTimeMillis())
            }
            db.update(TABLE_UPLOAD_QUEUE, values, "$COL_ID = ?", arrayOf(itemId.toString()))
            refreshUploadQueueSynchronously()
        } catch (_: Exception) {}
    }

    fun markBatchDoneSync(batchId: String) {
        try {
            val db = writableDatabase
            val values = ContentValues().apply {
                put(COL_UQ_STATUS, "DONE")
                put(COL_UQ_UPDATED_AT, System.currentTimeMillis())
            }
            db.update(TABLE_UPLOAD_QUEUE, values, "$COL_UQ_BATCH_ID = ?", arrayOf(batchId))
            refreshUploadQueueSynchronously()
        } catch (_: Exception) {}
    }

    private fun refreshUploadQueueSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_UPLOAD_QUEUE ORDER BY $COL_ID DESC LIMIT 100", null)
            val list = mutableListOf<UploadQueueItem>()
            while (cursor.moveToNext()) {
                list.add(
                    UploadQueueItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                        batchId = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BATCH_ID)),
                        owner = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_OWNER)),
                        repo = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_REPO)),
                        branch = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BRANCH)),
                        commitMessage = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_MSG)),
                        uploadMode = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_MODE)),
                        filePath = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_FILE_PATH)),
                        localStagingPath = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_LOCAL_PATH)),
                        sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UQ_SIZE)),
                        blobSha = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_BLOB_SHA)),
                        status = cursor.getString(cursor.getColumnIndexOrThrow(COL_UQ_STATUS)),
                        updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UQ_UPDATED_AT))
                    )
                )
            }
            cursor.close()
            _uploadQueue.value = list
        } catch (_: Exception) {}
    }

    suspend fun saveAccount(account: AccountEntity) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_ACC_LOGIN, account.login)
            put(COL_ACC_NAME, account.name)
            put(COL_ACC_AVATAR, account.avatarUrl)
            put(COL_ACC_TOKEN, account.token)
            put(COL_ACC_IS_OAUTH, if (account.isOAuth) 1 else 0)
            put(COL_ACC_ADDED_AT, account.addedAt)
        }
        db.insertWithOnConflict(TABLE_ACCOUNTS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        refreshAccountsSynchronously()
    }

    suspend fun removeAccount(login: String) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.delete(TABLE_ACCOUNTS, "$COL_ACC_LOGIN = ?", arrayOf(login))
        refreshAccountsSynchronously()
    }

    private fun refreshAccountsSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_ACCOUNTS ORDER BY $COL_ACC_ADDED_AT DESC", null)
            val list = mutableListOf<AccountEntity>()
            while (cursor.moveToNext()) {
                list.add(
                    AccountEntity(
                        login = cursor.getString(cursor.getColumnIndexOrThrow(COL_ACC_LOGIN)),
                        name = cursor.getString(cursor.getColumnIndexOrThrow(COL_ACC_NAME)),
                        avatarUrl = cursor.getString(cursor.getColumnIndexOrThrow(COL_ACC_AVATAR)),
                        token = cursor.getString(cursor.getColumnIndexOrThrow(COL_ACC_TOKEN)),
                        isOAuth = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ACC_IS_OAUTH)) == 1,
                        addedAt = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ACC_ADDED_AT))
                    )
                )
            }
            cursor.close()
            _savedAccounts.value = list
        } catch (_: Exception) {}
    }

    suspend fun recordCommit(record: CommitRecord) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_REPO_NAME, record.repoName)
            put(COL_OWNER, record.owner)
            put(COL_COMMIT_SHA, record.commitSha)
            put(COL_BRANCH, record.branch)
            put(COL_FILE_COUNT, record.fileCount)
            put(COL_MESSAGE, record.commitMessage)
            put(COL_HTML_URL, record.htmlUrl)
            put(COL_TIMESTAMP, record.timestamp)
        }
        db.insert(TABLE_COMMITS, null, values)
        refreshCommitsSynchronously()
    }

    fun refreshAllSynchronously() {
        loadConfigSynchronously()
        refreshLogsSynchronously()
        refreshCommitsSynchronously()
        refreshAccountsSynchronously()
        refreshDownloadsSynchronously()
        refreshUploadQueueSynchronously()
        refreshWebhooksSynchronously()
        refreshUpstreamsSynchronously()
    }

    private fun refreshCommitsSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_COMMITS ORDER BY $COL_TIMESTAMP DESC LIMIT 50", null)
            val list = mutableListOf<CommitRecord>()
            while (cursor.moveToNext()) {
                list.add(
                    CommitRecord(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                        repoName = cursor.getString(cursor.getColumnIndexOrThrow(COL_REPO_NAME)),
                        owner = cursor.getString(cursor.getColumnIndexOrThrow(COL_OWNER)),
                        commitSha = cursor.getString(cursor.getColumnIndexOrThrow(COL_COMMIT_SHA)),
                        branch = cursor.getString(cursor.getColumnIndexOrThrow(COL_BRANCH)),
                        fileCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_FILE_COUNT)),
                        commitMessage = cursor.getString(cursor.getColumnIndexOrThrow(COL_MESSAGE)),
                        htmlUrl = cursor.getString(cursor.getColumnIndexOrThrow(COL_HTML_URL)),
                        timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP))
                    )
                )
            }
            cursor.close()
            _commitHistory.value = list
        } catch (_: Exception) {}
    }

    fun addInMemoryLog(
        method: String,
        url: String,
        statusCode: Int,
        durationMs: Long,
        summary: String,
        actionSummary: String = NetworkLogDescriber.describeAction(method, url),
        rawApiMessage: String = ""
    ) {
        try {
            val resolvedAction = actionSummary.ifBlank { NetworkLogDescriber.describeAction(method, url) }
            val record = NetworkLogRecord(
                id = System.currentTimeMillis(),
                method = method,
                url = url,
                statusCode = statusCode,
                durationMs = durationMs,
                summary = summary,
                actionSummary = resolvedAction,
                rawApiMessage = rawApiMessage
            )
            val current = _recentLogs.value.toMutableList()
            current.add(0, record)
            _recentLogs.value = current.take(100)
            if (statusCode == 0 || statusCode >= 400) {
                _latestHttpError.value = record
            }

            val db = writableDatabase
            val values = ContentValues().apply {
                put(COL_METHOD, method)
                put(COL_URL, url)
                put(COL_STATUS_CODE, statusCode)
                put(COL_DURATION_MS, durationMs)
                put(COL_SUMMARY, summary)
                put(COL_ACTION_SUMMARY, resolvedAction)
                put(COL_RAW_API_MESSAGE, rawApiMessage)
                put(COL_TIMESTAMP, record.timestamp)
            }
            db.insert(TABLE_LOGS, null, values)
        } catch (_: Exception) {}
    }

    fun dismissLatestHttpError() {
        _latestHttpError.value = null
    }

    private fun refreshLogsSynchronously() {
        try {
            val db = readableDatabase
            val cursor = db.rawQuery("SELECT * FROM $TABLE_LOGS ORDER BY $COL_TIMESTAMP DESC LIMIT 100", null)
            val list = mutableListOf<NetworkLogRecord>()
            while (cursor.moveToNext()) {
                val methodVal = cursor.getStringOrDefault(COL_METHOD, "GET")
                val urlVal = cursor.getStringOrDefault(COL_URL, "")
                val storedAction = cursor.getStringOrDefault(COL_ACTION_SUMMARY, "")
                list.add(
                    NetworkLogRecord(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                        method = methodVal,
                        url = urlVal,
                        statusCode = cursor.getInt(cursor.getColumnIndexOrThrow(COL_STATUS_CODE)),
                        durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DURATION_MS)),
                        summary = cursor.getStringOrDefault(COL_SUMMARY, ""),
                        actionSummary = storedAction.ifBlank { NetworkLogDescriber.describeAction(methodVal, urlVal) },
                        rawApiMessage = cursor.getStringOrDefault(COL_RAW_API_MESSAGE, ""),
                        timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP))
                    )
                )
            }
            cursor.close()
            _recentLogs.value = list
        } catch (_: Exception) {}
    }

    suspend fun clearLogs() = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.delete(TABLE_LOGS, null, null)
        _recentLogs.value = emptyList()
        _latestHttpError.value = null
    }

    suspend fun resetDatabase() = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.delete(TABLE_COMMITS, null, null)
        db.delete(TABLE_LOGS, null, null)
        db.delete(TABLE_UPLOAD_QUEUE, null, null)
        db.delete(TABLE_STAGING_FILES, null, null)
        val resetConfig = AppConfigEntity()
        saveConfig(resetConfig)
        _commitHistory.value = emptyList()
        _recentLogs.value = emptyList()
        _latestHttpError.value = null
        _uploadQueue.value = emptyList()
        _stagedFiles.value = emptyList()
        _modifiedStagedPaths.value = emptySet()
    }

    // --- Shared Staging Files (Single Source of Truth between UploadScreen & StagingFilesActivity) ---

    private fun stagingWorkspaceDir(): java.io.File {
        return java.io.File(appContext.filesDir, "kruzen_staging_workspace").apply {
            if (!exists()) mkdirs()
        }
    }

    private fun normalizeEntryForSqlite(entry: com.example.xiyu.data.model.FileEntry): com.example.xiyu.data.model.FileEntry {
        // Offload large base64 payloads (>32KB) onto disk so SQLite never exceeds CursorWindow limits
        if (entry.localStagingPath.isNullOrBlank() && entry.contentBase64.length > 32768) {
            return try {
                val bytes = android.util.Base64.decode(entry.contentBase64, android.util.Base64.DEFAULT)
                val safeName = java.util.UUID.randomUUID().toString() + "_" +
                    entry.path.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40)
                val outFile = java.io.File(stagingWorkspaceDir(), safeName)
                outFile.writeBytes(bytes)
                entry.copy(
                    contentBase64 = "",
                    localStagingPath = outFile.absolutePath,
                    size = bytes.size.toLong()
                )
            } catch (_: Exception) {
                entry
            }
        }
        return entry
    }

    fun refreshStagedFilesSynchronously() {
        synchronized(stagingDbLock) {
            try {
                val db = readableDatabase
                val list = mutableListOf<com.example.xiyu.data.model.FileEntry>()
                val modSet = mutableSetOf<String>()
                db.rawQuery("SELECT * FROM $TABLE_STAGING_FILES ORDER BY $COL_ST_PATH ASC", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val path = cursor.getStringOrDefault(COL_ST_PATH, "")
                        if (path.isBlank()) continue
                        val rawPath = cursor.getStringOrDefault(COL_ST_RAW_PATH, path).ifBlank { path }
                        val localPath = cursor.getStringOrDefault(COL_ST_LOCAL_PATH, "").ifBlank { null }
                        val b64 = cursor.getStringOrDefault(COL_ST_CONTENT_B64, "")
                        val sizeIdx = cursor.getColumnIndex(COL_ST_SIZE)
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val selected = cursor.getIntOrDefault(COL_ST_SELECTED, 1) == 1
                        val modified = cursor.getIntOrDefault(COL_ST_MODIFIED, 0) == 1
                        if (modified) modSet.add(path)
                        list.add(
                            com.example.xiyu.data.model.FileEntry(
                                path = path,
                                contentBase64 = b64,
                                size = size,
                                isSelected = selected,
                                rawRelativePath = rawPath,
                                localStagingPath = localPath
                            )
                        )
                    }
                }
                _stagedFiles.value = list
                _modifiedStagedPaths.value = modSet
            } catch (_: Exception) {}
        }
    }

    fun replaceAllStagedFiles(
        entries: List<com.example.xiyu.data.model.FileEntry>,
        modifiedPaths: Set<String> = _modifiedStagedPaths.value
    ) {
        synchronized(stagingDbLock) {
            val normalized = entries.map { normalizeEntryForSqlite(it) }
            val validModified = modifiedPaths.intersect(normalized.map { it.path }.toSet())
            _stagedFiles.value = normalized
            _modifiedStagedPaths.value = validModified
            try {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    db.delete(TABLE_STAGING_FILES, null, null)
                    val now = System.currentTimeMillis()
                    normalized.forEach { entry ->
                        val values = ContentValues().apply {
                            put(COL_ST_PATH, entry.path)
                            put(COL_ST_RAW_PATH, entry.rawRelativePath)
                            put(COL_ST_LOCAL_PATH, entry.localStagingPath ?: "")
                            put(COL_ST_CONTENT_B64, if (entry.localStagingPath.isNullOrBlank()) entry.contentBase64 else "")
                            put(COL_ST_SIZE, entry.size)
                            put(COL_ST_SELECTED, if (entry.isSelected) 1 else 0)
                            put(COL_ST_MODIFIED, if (entry.path in validModified) 1 else 0)
                            put(COL_ST_UPDATED_AT, now)
                        }
                        db.insertWithOnConflict(TABLE_STAGING_FILES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (_: Exception) {}
        }
    }

    fun updateStagedFileContent(path: String, updatedBytes: ByteArray) {
        synchronized(stagingDbLock) {
            val existing = _stagedFiles.value.firstOrNull { it.path == path } ?: return
            val targetLocalFile = if (!existing.localStagingPath.isNullOrBlank()) {
                java.io.File(existing.localStagingPath).apply { parentFile?.mkdirs() }
            } else {
                val safeName = java.util.UUID.randomUUID().toString() + "_" +
                    path.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40)
                java.io.File(stagingWorkspaceDir(), safeName)
            }
            runCatching { targetLocalFile.writeBytes(updatedBytes) }
            val updatedEntry = existing.copy(
                contentBase64 = "",
                localStagingPath = targetLocalFile.absolutePath,
                size = updatedBytes.size.toLong()
            )
            val nextList = _stagedFiles.value.map { if (it.path == path) updatedEntry else it }
            val nextModified = _modifiedStagedPaths.value + path
            replaceAllStagedFiles(nextList, nextModified)
        }
    }

    fun markStagedPathModified(path: String) {
        synchronized(stagingDbLock) {
            val nextMod = _modifiedStagedPaths.value + path
            _modifiedStagedPaths.value = nextMod
            try {
                val db = writableDatabase
                val values = ContentValues().apply {
                    put(COL_ST_MODIFIED, 1)
                    put(COL_ST_UPDATED_AT, System.currentTimeMillis())
                }
                db.update(TABLE_STAGING_FILES, values, "$COL_ST_PATH = ?", arrayOf(path))
            } catch (_: Exception) {}
        }
    }

    fun clearStagedWorkspaceFiles() {
        synchronized(stagingDbLock) {
            runCatching { stagingWorkspaceDir().deleteRecursively() }
            replaceAllStagedFiles(emptyList(), emptySet())
        }
    }
}
