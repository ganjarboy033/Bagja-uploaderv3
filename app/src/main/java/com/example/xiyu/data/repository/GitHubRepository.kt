package com.example.xiyu.data.repository

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Base64OutputStream
import com.example.xiyu.data.api.GitHubApiService
import com.example.xiyu.data.database.AppDatabaseHelper
import com.example.xiyu.data.database.CommitRecord
import com.example.xiyu.data.model.*
import com.example.xiyu.ui.components.ProgressMath
import com.example.xiyu.util.NotificationHelper
import com.example.xiyu.util.SealedBoxCrypto
import com.google.gson.Gson
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class GitHubRepository(private val context: Context) {

    val dbHelper = AppDatabaseHelper.getInstance(context)

    private var api = GitHubApiService.create(
        baseUrl = dbHelper.configState.value.githubApiUrl,
        dbHelper = dbHelper
    )
    private val httpClient = GitHubApiService.buildOkHttpClient(dbHelper)

    private val prefs = context.getSharedPreferences("kruzenlab_github_prefs", Context.MODE_PRIVATE)

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser.asStateFlow()

    private val _isDemoMode = MutableStateFlow(false)
    val isDemoMode: StateFlow<Boolean> = _isDemoMode.asStateFlow()

    private val _token = MutableStateFlow<String?>(null)
    val token: StateFlow<String?> = _token.asStateFlow()

    private val _rateLimit = MutableStateFlow<RateLimitInfo?>(null)
    val rateLimit: StateFlow<RateLimitInfo?> = _rateLimit.asStateFlow()

    private val _authRevision = MutableStateFlow(0)
    val authRevision: StateFlow<Int> = _authRevision.asStateFlow()

    private val demoSecretsByRepo = ConcurrentHashMap<String, MutableList<RepoSecretItem>>()
    private val demoCreatedRepos = mutableListOf<GitHubRepo>()

    init {
        val savedToken = prefs.getString("github_token", null)
        val isDemo = prefs.getBoolean("is_demo_mode", false)

        if (!savedToken.isNullOrBlank()) {
            _token.value = savedToken
            _isDemoMode.value = false
            _currentUser.value = UserProfile(
                login = prefs.getString("user_login", "user") ?: "user",
                name = prefs.getString("user_name", "Developer"),
                avatarUrl = prefs.getString("user_avatar", null),
                bio = "GitHub connected ⚡"
            )
        } else if (isDemo) {
            enableDemoMode()
        } else {
            enableDemoMode()
        }
    }

    fun getDownloadsDir(): File {
        val dir = File(context.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getStagingDir(): File {
        val dir = File(context.filesDir, "upload_staging")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getIntakeStagingDir(): File {
        val dir = File(context.filesDir, "draft_staging")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun resetIntakeStagingDir(): File {
        val dir = getIntakeStagingDir()
        try {
            dir.deleteRecursively()
        } catch (_: Exception) {}
        dir.mkdirs()
        return dir
    }

    fun getCiCdArtifactCacheDir(): File {
        val dir = File(context.cacheDir, "cicd_artifacts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun clearCiCdArtifactCache() {
        try {
            val dir = File(context.cacheDir, "cicd_artifacts")
            if (dir.exists()) dir.deleteRecursively()
        } catch (_: Exception) {}
    }

    fun updateApiBaseUrl(newBaseUrl: String) {
        api = GitHubApiService.create(baseUrl = newBaseUrl, dbHelper = dbHelper)
    }

    fun enableDemoMode() {
        _isDemoMode.value = true
        _token.value = null
        prefs.edit().putBoolean("is_demo_mode", true).apply()
        _currentUser.value = UserProfile(
            login = "bagja_dev",
            name = "DEV BAGJA / KruzenLab",
            avatarUrl = null,
            bio = "kruzenlab-uploader Demo Workspace ⚡"
        )
        _rateLimit.value = RateLimitInfo(limit = 5000, remaining = 4995, used = 5)
        _authRevision.value = _authRevision.value + 1
        dbHelper.addInMemoryLog("DEMO", "/auth/demo", 200, 15, "Switched to KruzenLab Demo Workspace")
    }

    suspend fun loginWithToken(inputToken: String, isOAuth: Boolean = false): Result<UserProfile> = withContext(Dispatchers.IO) {
        val cleanToken = inputToken.trim()
        if (cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Token cannot be empty"))
        }

        try {
            val authHeader = if (cleanToken.startsWith("Bearer ") || cleanToken.startsWith("token ")) {
                cleanToken
            } else {
                "Bearer $cleanToken"
            }

            val userResp = api.getCurrentUser(authHeader)
            val profile = UserProfile(
                login = userResp.login,
                name = userResp.name ?: userResp.login,
                avatarUrl = userResp.avatarUrl,
                htmlUrl = userResp.htmlUrl,
                bio = userResp.bio
            )

            prefs.edit()
                .putString("github_token", cleanToken)
                .putString("user_login", profile.login)
                .putString("user_name", profile.name)
                .putString("user_avatar", profile.avatarUrl)
                .putBoolean("is_demo_mode", false)
                .apply()

            _token.value = cleanToken
            _isDemoMode.value = false
            _currentUser.value = profile

            dbHelper.saveAccount(
                AccountEntity(
                    login = profile.login,
                    name = profile.name,
                    avatarUrl = profile.avatarUrl,
                    token = cleanToken,
                    isOAuth = isOAuth,
                    addedAt = System.currentTimeMillis()
                )
            )

            fetchRateLimitInternal(cleanToken)
            _authRevision.value = _authRevision.value + 1
            dbHelper.addInMemoryLog("AUTH", "/user", 200, 45, "User verified: @${profile.login}")
            NotificationHelper.notifyActivity(
                context,
                title = "Akun Terhubung: @${profile.login}",
                message = "Sesi GitHub aktif dan siap digunakan.",
                targetRoute = "dashboard"
            )
            Result.success(profile)
        } catch (e: Exception) {
            dbHelper.addInMemoryLog("AUTH", "/user", 401, 30, "Token verification failed: ${e.message}")
            if (dbHelper.configState.value.enableLogErrorAdvisor) {
                NotificationHelper.notifyError(
                    context,
                    title = "Autentikasi Gagal (401)",
                    message = "Token ditolak GitHub. Ketuk untuk login ulang atau ganti ke Classic PAT.",
                    targetRoute = "login"
                )
            }
            Result.failure(e)
        }
    }

    suspend fun switchAccount(account: AccountEntity): Result<UserProfile> {
        return loginWithToken(account.token, account.isOAuth)
    }

    suspend fun removeAccount(login: String) {
        dbHelper.removeAccount(login)
        if (_currentUser.value?.login == login) {
            logout()
        }
    }

    fun logout() {
        prefs.edit().clear().apply()
        _token.value = null
        _currentUser.value = null
        _isDemoMode.value = false
        _rateLimit.value = null
        _authRevision.value = _authRevision.value + 1
        dbHelper.addInMemoryLog("AUTH", "/logout", 200, 5, "Session disconnected")
    }

    /**
     * Attempts to recover an active token from SharedPreferences or SQLite saved_accounts
     * if a transient HTTP 401 occurs before forcing re-login.
     */
    fun tryRehydrateTokenFromSavedAccounts(): String? {
        val currentLogin = _currentUser.value?.login
        val fromPrefs = prefs.getString("github_token", null)
        if (!fromPrefs.isNullOrBlank() && fromPrefs != _token.value) {
            _token.value = fromPrefs
            return fromPrefs
        }
        val matchingAccount = dbHelper.savedAccounts.value.firstOrNull {
            !currentLogin.isNullOrBlank() && it.login.equals(currentLogin, ignoreCase = true) && it.token.isNotBlank()
        } ?: dbHelper.savedAccounts.value.firstOrNull { it.token.isNotBlank() }

        if (matchingAccount != null && matchingAccount.token != _token.value) {
            _token.value = matchingAccount.token
            prefs.edit().putString("github_token", matchingAccount.token).apply()
            dbHelper.addInMemoryLog("AUTH", "/rehydrate", 200, 5, "Token dipulihkan dari saved_accounts (@${matchingAccount.login})")
            return matchingAccount.token
        }
        return _token.value
    }

    suspend fun fetchRateLimit(): Result<RateLimitInfo> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val demoLimit = RateLimitInfo(5000, 4995, System.currentTimeMillis() / 1000 + 3600, 5)
            _rateLimit.value = demoLimit
            return@withContext Result.success(demoLimit)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.getRateLimit(authHeader)
            val info = RateLimitInfo(
                limit = resp.resources.core.limit,
                remaining = resp.resources.core.remaining,
                resetTimeEpochSeconds = resp.resources.core.reset,
                used = resp.resources.core.used
            )
            _rateLimit.value = info
            Result.success(info)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchRateLimitInternal(token: String) {
        try {
            val resp = api.getRateLimit("Bearer $token")
            _rateLimit.value = RateLimitInfo(
                limit = resp.resources.core.limit,
                remaining = resp.resources.core.remaining,
                resetTimeEpochSeconds = resp.resources.core.reset,
                used = resp.resources.core.used
            )
        } catch (_: Exception) {}
    }

    suspend fun getRepositories(): Result<List<GitHubRepo>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("GET", "/user/repos (demo)", 200, 12, "Loaded 3 demo repositories")
            val baseDemo = listOf(
                    GitHubRepo(
                        id = 101,
                        name = "kruzen-cloud-core",
                        fullName = "${_currentUser.value?.login ?: "bagja_dev"}/kruzen-cloud-core",
                        isPrivate = true,
                        defaultBranch = "main",
                        htmlUrl = "https://github.com/bagja_dev/kruzen-cloud-core",
                        description = "Core cloud uploader infrastructure ⚡"
                    ),
                    GitHubRepo(
                        id = 102,
                        name = "android-batch-sync",
                        fullName = "${_currentUser.value?.login ?: "bagja_dev"}/android-batch-sync",
                        isPrivate = false,
                        defaultBranch = "main",
                        htmlUrl = "https://github.com/bagja_dev/android-batch-sync",
                        description = "Git tree atomic uploader tools"
                    ),
                    GitHubRepo(
                        id = 103,
                        name = "kruzenlab-demo-project",
                        fullName = "${_currentUser.value?.login ?: "bagja_dev"}/kruzenlab-demo-project",
                        isPrivate = true,
                        defaultBranch = "main",
                        htmlUrl = "https://github.com/bagja_dev/kruzenlab-demo-project",
                        description = "Demo workspace repository by KruzenLab"
                    )
                )
            return@withContext Result.success(demoCreatedRepos + baseDemo)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val repos = api.getRepositories(authHeader)
            val result = repos.map { r ->
                GitHubRepo(
                    id = r.id,
                    name = r.name,
                    fullName = r.fullName,
                    isPrivate = r.private,
                    defaultBranch = r.defaultBranch ?: "main",
                    htmlUrl = r.htmlUrl ?: "https://github.com/${r.fullName}",
                    description = r.description
                )
            }
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createRepository(
        name: String,
        description: String?,
        isPrivate: Boolean
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val normalized = name.trim().replace("\\s+".toRegex(), "-")

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val owner = _currentUser.value?.login ?: "bagja_dev"
            val demoRepo = GitHubRepo(
                id = System.currentTimeMillis(),
                name = normalized,
                fullName = "$owner/$normalized",
                isPrivate = isPrivate,
                defaultBranch = "main",
                htmlUrl = "https://github.com/$owner/$normalized",
                description = description
            )
            demoCreatedRepos.removeAll { it.fullName.equals(demoRepo.fullName, ignoreCase = true) }
            demoCreatedRepos.add(0, demoRepo)
            dbHelper.addInMemoryLog("POST", "/user/repos (demo)", 201, 20, "Created demo repo: $normalized")
            return@withContext Result.success(demoRepo)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.createRepository(
                authHeader,
                CreateRepoRequest(
                    name = normalized,
                    description = description,
                    private = isPrivate,
                    autoInit = true
                )
            )
            val repo = GitHubRepo(
                id = resp.id,
                name = resp.name,
                fullName = resp.fullName,
                isPrivate = resp.private,
                defaultBranch = resp.defaultBranch ?: "main",
                htmlUrl = resp.htmlUrl ?: "https://github.com/${resp.fullName}",
                description = resp.description
            )
            Result.success(repo)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRepository(owner: String, repo: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo (demo)", 204, 15, "Deleted demo repo $repo")
            return@withContext Result.success(true)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.deleteRepository(authHeader, owner, repo)
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo", 204, 30, "Repository $repo deleted")
                Result.success(true)
            } else {
                Result.failure(Exception("Failed to delete repository (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Unrestricted Repository Contents CRUD
    suspend fun getContents(
        owner: String,
        repo: String,
        path: String = "",
        branch: String? = null
    ): Result<List<RepoContentItem>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val sampleItems = when (path) {
                "" -> listOf(
                    RepoContentItem(".github", ".github", "d0001", 0, "dir"),
                    RepoContentItem("app", "app", "d1234", 0, "dir"),
                    RepoContentItem("docs", "docs", "d5678", 0, "dir"),
                    RepoContentItem("README.md", "README.md", "f1111", 512, "file"),
                    RepoContentItem("package.json", "package.json", "f2222", 340, "file"),
                    RepoContentItem(".gitignore", ".gitignore", "f3333", 120, "file"),
                    RepoContentItem("Makefile", "Makefile", "f3334", 95, "file")
                )
                ".github" -> listOf(
                    RepoContentItem("workflows", ".github/workflows", "d0002", 0, "dir")
                )
                ".github/workflows" -> listOf(
                    RepoContentItem("build.yml", ".github/workflows/build.yml", "f0003", 1040, "file")
                )
                "app" -> listOf(
                    RepoContentItem("src", "app/src", "d1235", 0, "dir"),
                    RepoContentItem("build.gradle.kts", "app/build.gradle.kts", "f4444", 1220, "file")
                )
                "app/src" -> listOf(
                    RepoContentItem("MainActivity.kt", "app/src/MainActivity.kt", "f5555", 2420, "file")
                )
                else -> listOf(
                    RepoContentItem("notes.md", "$path/notes.md", "f6666", 400, "file")
                )
            }
            return@withContext Result.success(sampleItems)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val items = api.getContents(authHeader, owner, repo, path, branch)
            Result.success(items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getBranchGitTreeRecursive(
        owner: String,
        repo: String,
        branch: String
    ): Result<List<GitTreeNode>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanBranch = branch.ifBlank { "main" }
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                listOf(
                    GitTreeNode(".github", "040000", "tree", "d0001", 0),
                    GitTreeNode(".github/workflows", "040000", "tree", "d0002", 0),
                    GitTreeNode(".github/workflows/build.yml", "100644", "blob", "f0003", 1040),
                    GitTreeNode(".github/workflows/release.yml", "100644", "blob", "f0004", 980),
                    GitTreeNode("app", "040000", "tree", "d1234", 0),
                    GitTreeNode("app/src", "040000", "tree", "d1235", 0),
                    GitTreeNode("app/src/MainActivity.kt", "100644", "blob", "f5555", 2420),
                    GitTreeNode("app/build.gradle.kts", "100644", "blob", "f4444", 1220),
                    GitTreeNode("docs", "040000", "tree", "d5678", 0),
                    GitTreeNode("docs/notes.md", "100644", "blob", "f6666", 400),
                    GitTreeNode("README.md", "100644", "blob", "f1111", 512),
                    GitTreeNode("package.json", "100644", "blob", "f2222", 340),
                    GitTreeNode(".gitignore", "100644", "blob", "f3333", 120),
                    GitTreeNode("Makefile", "100644", "blob", "f3334", 95)
                )
            )
        }
        try {
            val authHeader = "Bearer $currentToken"
            val refResp = api.getBranchRef(authHeader, owner, repo, cleanBranch)
            if (!refResp.isSuccessful || refResp.body() == null) {
                return@withContext Result.failure(Exception("Branch $cleanBranch tidak ditemukan (HTTP ${refResp.code()})"))
            }
            val commitSha = refResp.body()!!.`object`.sha
            val commit = api.getCommit(authHeader, owner, repo, commitSha)
            val treeResp = api.getGitTree(authHeader, owner, repo, commit.tree.sha, recursive = 1)
            Result.success(treeResp.tree)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getSingleFileContent(
        owner: String,
        repo: String,
        path: String,
        branch: String? = null
    ): Result<RepoContentItem> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val dummyContent = when {
                path.endsWith(".json") -> "{\n  \"name\": \"kruzenlab-uploader\",\n  \"version\": \"2.0.0\",\n  \"author\": \"DEV BAGJA\"\n}"
                path.endsWith(".yml") || path.endsWith(".yaml") -> """
name: Android CI Build & Log Monitor

on:
  push:
    branches: [ main ]
  pull_request:
    branches: [ main ]
  workflow_dispatch:

jobs:
  build:
    name: Build Debug APK & Capture Gradle Logs
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4
      - name: Set up JDK 21
        uses: actions/setup-java@v4
        with:
          java-version: '21'
          distribution: 'temurin'
      - name: Build Debug APK (with gradle-build.log)
        run: |
          set -o pipefail
          ./gradlew assembleDebug --stacktrace 2>&1 | tee gradle-build.log
                """.trimIndent()
                path.endsWith(".kt") -> "package com.kruzenlab\n\nclass MainActivity {\n    fun greet() = \"Hello kruzenlab-uploader\"\n}"
                else -> "# KruzenLab Cloud Project\n\nFile: $path\nDeveloped by DEV BAGJA / KruzenLab ⚡"
            }
            val encoded = Base64.encodeToString(dummyContent.toByteArray(), Base64.NO_WRAP)
            return@withContext Result.success(
                RepoContentItem(
                    name = path.substringAfterLast('/'),
                    path = path,
                    sha = "dummy_sha_${System.currentTimeMillis()}",
                    size = dummyContent.length.toLong(),
                    type = "file",
                    content = encoded,
                    encoding = "base64"
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            val item = api.getSingleFileContent(authHeader, owner, repo, path, branch)
            Result.success(item)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createOrUpdateFile(
        owner: String,
        repo: String,
        path: String,
        contentBase64: String,
        commitMessage: String,
        sha: String? = null,
        branch: String? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanPath = path.trim().removePrefix("/")
        val cleanMsg = commitMessage.ifBlank { "Update $cleanPath" }

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("PUT", "/repos/$owner/$repo/contents/$cleanPath (demo)", 200, 30, "Saved $cleanPath")
            return@withContext Result.success(true)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.createOrUpdateFile(
                auth = authHeader,
                owner = owner,
                repo = repo,
                path = cleanPath,
                request = ContentUpdateRequest(
                    message = cleanMsg,
                    content = contentBase64,
                    sha = sha,
                    branch = branch
                )
            )
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("PUT", "/repos/$owner/$repo/contents/$cleanPath", 200, 40, "Updated $cleanPath")
                Result.success(true)
            } else {
                Result.failure(Exception("Failed to save file: HTTP ${resp.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteFile(
        owner: String,
        repo: String,
        path: String,
        sha: String,
        commitMessage: String,
        branch: String? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanPath = path.trim().removePrefix("/")
        val cleanMsg = commitMessage.ifBlank { "Delete $cleanPath" }

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo/contents/$cleanPath (demo)", 200, 25, "Deleted $cleanPath")
            return@withContext Result.success(true)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.deleteFile(
                auth = authHeader,
                owner = owner,
                repo = repo,
                path = cleanPath,
                request = ContentDeleteRequest(
                    message = cleanMsg,
                    sha = sha,
                    branch = branch
                )
            )
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo/contents/$cleanPath", 200, 40, "Deleted $cleanPath")
                Result.success(true)
            } else {
                Result.failure(Exception("Failed to delete file: HTTP ${resp.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Deletes an entire directory and all nested files in 1 single atomic Git commit
     * via Git Data API recursive tree rebuild.
     */
    suspend fun deleteDirectory(
        owner: String,
        repo: String,
        branch: String,
        folderPath: String,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): Result<CommitResult> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanPrefix = folderPath.trim().removePrefix("/").removeSuffix("/") + "/"
        onProgress("Mempersiapkan penghapusan $cleanPrefix...", 10)

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            onProgress("Membangun ulang Git tree (Demo)...", 70)
            val sha = "kzdel" + (1000..9999).random()
            dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo/git/trees (demo)", 200, 35, "Atomic delete folder $cleanPrefix")
            onProgress("Folder berhasil dihapus!", 100)
            return@withContext Result.success(
                CommitResult(
                    success = true,
                    commitSha = sha,
                    fullName = "$owner/$repo",
                    fileCount = 1
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            onProgress("Membaca referensi branch $branch...", 20)
            val refResp = api.getBranchRef(authHeader, owner, repo, branch)
            if (!refResp.isSuccessful || refResp.body() == null) {
                return@withContext Result.failure(Exception("Branch $branch not found (HTTP ${refResp.code()})"))
            }

            val parentCommitSha = refResp.body()!!.`object`.sha
            onProgress("Mengambil indeks Git tree...", 38)
            val parentCommit = api.getCommit(authHeader, owner, repo, parentCommitSha)
            val fullTree = api.getGitTree(authHeader, owner, repo, parentCommit.tree.sha, recursive = 1)

            // Keep only blobs outside the deleted folder prefix
            onProgress("Menyaring berkas yang dipertahankan...", 58)
            val remainingBlobs = fullTree.tree
                .filter { it.type == "blob" && !it.path.startsWith(cleanPrefix) }
                .map { TreeItem(path = it.path, mode = it.mode, type = "blob", sha = it.sha) }

            // Create brand new root tree without base_tree so deleted paths vanish cleanly
            onProgress("Membuat Git tree baru...", 76)
            val newTreeResp = api.createTree(
                auth = authHeader,
                owner = owner,
                repo = repo,
                request = TreeRequest(tree = remainingBlobs, baseTree = null)
            )

            onProgress("Membuat commit penghapusan...", 90)
            val commitResp = api.createCommit(
                auth = authHeader,
                owner = owner,
                repo = repo,
                request = CommitRequest(
                    message = "Delete directory $cleanPrefix via kruzenlab-uploader",
                    tree = newTreeResp.sha,
                    parents = listOf(parentCommitSha)
                )
            )

            api.updateRef(
                auth = authHeader,
                owner = owner,
                repo = repo,
                branch = branch,
                request = RefRequest(sha = commitResp.sha)
            )

            dbHelper.recordCommit(
                CommitRecord(
                    repoName = repo,
                    owner = owner,
                    commitSha = commitResp.sha,
                    branch = branch,
                    fileCount = 0,
                    commitMessage = "Delete directory $cleanPrefix",
                    htmlUrl = commitResp.htmlUrl ?: "https://github.com/$owner/$repo/commit/${commitResp.sha}"
                )
            )
            onProgress("Selesai!", 100)

            Result.success(
                CommitResult(
                    success = true,
                    commitSha = commitResp.sha,
                    htmlUrl = commitResp.htmlUrl,
                    fullName = "$owner/$repo"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createFolder(
        owner: String,
        repo: String,
        folderPath: String,
        branch: String? = null
    ): Result<Boolean> {
        val cleanFolder = folderPath.trim().removePrefix("/").removeSuffix("/")
        val targetPath = "$cleanFolder/.gitkeep"
        val emptyContent = Base64.encodeToString("".toByteArray(), Base64.NO_WRAP)
        return createOrUpdateFile(
            owner = owner,
            repo = repo,
            path = targetPath,
            contentBase64 = emptyContent,
            commitMessage = "Initialize folder $cleanFolder",
            branch = branch
        )
    }

    // Branches
    suspend fun getBranches(owner: String, repo: String): Result<List<GitHubBranch>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                listOf(
                    GitHubBranch("main", BranchCommit("c11188a90", null)),
                    GitHubBranch("dev", BranchCommit("c22244b12", null)),
                    GitHubBranch("v2.0-release", BranchCommit("c33399c77", null))
                )
            )
        }
        try {
            val authHeader = "Bearer $currentToken"
            val branches = api.getBranches(authHeader, owner, repo)
            Result.success(branches)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createBranch(
        owner: String,
        repo: String,
        newBranchName: String,
        sourceSha: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanBranch = newBranchName.trim().replace("\\s+".toRegex(), "-")
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/git/refs (demo)", 201, 20, "Created branch $cleanBranch")
            return@withContext Result.success(true)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.createRef(
                auth = authHeader,
                owner = owner,
                repo = repo,
                request = RefRequest(ref = "refs/heads/$cleanBranch", sha = sourceSha)
            )
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/git/refs", 201, 35, "Created branch $cleanBranch")
                Result.success(true)
            } else {
                Result.failure(Exception("Failed to create branch: HTTP ${resp.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Releases + Binary Asset Upload
    suspend fun getReleases(owner: String, repo: String): Result<List<GitHubRelease>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                listOf(
                    GitHubRelease(
                        id = 1,
                        tagName = "v2.0.0",
                        name = "KruzenLab Release v2.0.0",
                        body = "Includes WorkManager background push, Downloads Manager, and Multi-Mode File Editor.",
                        prerelease = false,
                        createdAt = "2026-11-18T09:00:00Z",
                        htmlUrl = "https://github.com/$owner/$repo/releases/tag/v2.0.0"
                    )
                )
            )
        }
        try {
            val authHeader = "Bearer $currentToken"
            val releases = api.getReleases(authHeader, owner, repo)
            Result.success(releases)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createReleaseWithAssets(
        owner: String,
        repo: String,
        tagName: String,
        name: String,
        body: String,
        prerelease: Boolean = false,
        assets: List<ReleaseAssetAttachment> = emptyList(),
        onProgress: (String) -> Unit = {},
        onProgressPercent: (String, Int) -> Unit = { _, _ -> }
    ): Result<GitHubRelease> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val msg = "Mempublikasikan demo release & ${assets.size} lampiran..."
            onProgress(msg)
            onProgressPercent(msg, 65)
            val demoRel = GitHubRelease(
                id = System.currentTimeMillis(),
                tagName = tagName,
                name = name,
                body = body,
                prerelease = prerelease,
                createdAt = "Baru saja",
                htmlUrl = "https://github.com/$owner/$repo/releases/tag/$tagName"
            )
            dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/releases (demo)", 201, 40, "Release $tagName + ${assets.size} assets")
            onProgressPercent("Release berhasil dipublikasikan!", 100)
            return@withContext Result.success(demoRel)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val initMsg = "Membuat release $tagName di GitHub..."
            onProgress(initMsg)
            onProgressPercent(initMsg, 15)
            val release = api.createRelease(
                auth = authHeader,
                owner = owner,
                repo = repo,
                request = CreateReleaseRequest(
                    tagName = tagName,
                    name = name,
                    body = body,
                    prerelease = prerelease
                )
            )

            val rawUploadUrl = release.uploadUrl
                ?: "https://uploads.github.com/repos/$owner/$repo/releases/${release.id}/assets"
            val baseUploadUrl = rawUploadUrl.substringBefore("{")

            assets.forEachIndexed { idx, asset ->
                val stepMsg = "Mengunggah asset ${idx + 1}/${assets.size}: ${asset.displayName}..."
                val pct = ProgressMath.fractionPercent(idx, assets.size.coerceAtLeast(1), 25, 95)
                onProgress(stepMsg)
                onProgressPercent(stepMsg, pct)
                val bytes = readAttachmentBytes(asset)
                val encodedName = URLEncoder.encode(asset.displayName, "UTF-8")
                val targetUrl = "$baseUploadUrl?name=$encodedName"
                val requestBody = bytes.toRequestBody("application/octet-stream".toMediaType())

                val req = Request.Builder()
                    .url(targetUrl)
                    .header("Authorization", authHeader)
                    .header("Accept", "application/vnd.github+json")
                    .post(requestBody)
                    .build()

                val resp = httpClient.newCall(req).execute()
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty()
                    resp.close()
                    throw Exception("Gagal unggah asset ${asset.displayName} (HTTP ${resp.code}): $errText")
                }
                resp.close()
                val donePct = ProgressMath.fractionPercent(idx + 1, assets.size.coerceAtLeast(1), 25, 98)
                onProgressPercent("Asset ${idx + 1}/${assets.size} selesai", donePct)
            }

            onProgressPercent("Release $tagName siap!", 100)
            Result.success(release)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun readAttachmentBytes(asset: ReleaseAssetAttachment): ByteArray {
        if (!asset.localFilePath.isNullOrBlank()) {
            val f = File(asset.localFilePath)
            if (f.exists()) return f.readBytes()
        }
        if (!asset.contentUriString.isNullOrBlank()) {
            val uri = Uri.parse(asset.contentUriString)
            context.contentResolver.openInputStream(uri)?.use { return it.readBytes() }
        }
        throw IllegalStateException("Berkas asset tidak ditemukan: ${asset.displayName}")
    }

    // In-memory demo run mutations so Demo Mode reflects Run / Cancel / Re-run actions
    private val demoAddedRuns = mutableListOf<WorkflowRun>()
    private val demoCancelledIds = mutableSetOf<Long>()

    // Actions Workflows, Build Logs, Jobs & Artifacts
    suspend fun getWorkflowRuns(owner: String, repo: String): Result<List<WorkflowRun>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val baseRuns = listOf(
                WorkflowRun(
                    id = 1003,
                    name = "Android CI Build & Log Monitor",
                    headBranch = "main",
                    status = "in_progress",
                    conclusion = null,
                    htmlUrl = "https://github.com/$owner/$repo/actions/runs/1003",
                    createdAt = "2026-11-19T08:20:00Z",
                    updatedAt = null
                ),
                WorkflowRun(
                    id = 1001,
                    name = "Android CI Build & Log Monitor",
                    headBranch = "main",
                    status = "completed",
                    conclusion = "success",
                    htmlUrl = "https://github.com/$owner/$repo/actions/runs/1001",
                    createdAt = "2026-11-19T08:10:00Z",
                    updatedAt = "2026-11-19T08:12:48Z"
                ),
                WorkflowRun(
                    id = 1002,
                    name = "Android CI Build & Log Monitor",
                    headBranch = "feature/folder-upload",
                    status = "completed",
                    conclusion = "failure",
                    htmlUrl = "https://github.com/$owner/$repo/actions/runs/1002",
                    createdAt = "2026-11-19T07:45:00Z",
                    updatedAt = "2026-11-19T07:46:19Z"
                )
            )
            val combined = (demoAddedRuns + baseRuns).map { r ->
                if (demoCancelledIds.contains(r.id)) {
                    r.copy(status = "completed", conclusion = "cancelled")
                } else r
            }
            return@withContext Result.success(combined)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.getWorkflowRuns(authHeader, owner, repo)
            Result.success(resp.workflowRuns)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getRepoWorkflowFiles(
        owner: String,
        repo: String,
        branch: String? = null
    ): Result<List<RepoContentItem>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                listOf(
                    RepoContentItem("build.yml", ".github/workflows/build.yml", "f0003", 1040, "file"),
                    RepoContentItem("release.yml", ".github/workflows/release.yml", "f0004", 980, "file")
                )
            )
        }
        val collected = linkedMapOf<String, RepoContentItem>()
        try {
            val contentsRes = getContents(owner, repo, ".github/workflows", branch)
            contentsRes.getOrNull()?.forEach { item ->
                if (item.type == "file" && (item.name.endsWith(".yml", true) || item.name.endsWith(".yaml", true))) {
                    collected[item.path] = item
                }
            }
        } catch (_: Exception) {}

        // Also query /actions/workflows in case branch contents missed or to enrich metadata
        try {
            val authHeader = "Bearer $currentToken"
            val wfResp = api.getRepoWorkflows(authHeader, owner, repo)
            wfResp.workflows.forEach { wf ->
                val cleanPath = wf.path.trimStart('/')
                if ((cleanPath.endsWith(".yml", true) || cleanPath.endsWith(".yaml", true)) && !collected.containsKey(cleanPath)) {
                    collected[cleanPath] = RepoContentItem(
                        name = cleanPath.substringAfterLast('/'),
                        path = cleanPath,
                        sha = "",
                        size = 0L,
                        type = "file"
                    )
                }
            }
        } catch (_: Exception) {}

        Result.success(collected.values.sortedBy { it.name.lowercase() })
    }

    suspend fun getWorkflowJobs(owner: String, repo: String, runId: Long): Result<List<WorkflowJob>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val isFail = runId == 1002L
            return@withContext Result.success(
                listOf(
                    WorkflowJob(
                        id = runId * 10 + 1,
                        runId = runId,
                        name = "Build Debug APK & Capture Gradle Logs",
                        status = "completed",
                        conclusion = if (isFail) "failure" else "success",
                        startedAt = "2026-11-19T08:10:05Z",
                        completedAt = if (isFail) "2026-11-19T08:11:20Z" else "2026-11-19T08:12:45Z",
                        steps = listOf(
                            WorkflowStep("Set up job", "completed", "success", 1),
                            WorkflowStep("Checkout repository", "completed", "success", 2),
                            WorkflowStep("Set up JDK 21", "completed", "success", 3),
                            WorkflowStep("Build Debug APK (with gradle-build.log)", "completed", if (isFail) "failure" else "success", 4),
                            WorkflowStep("Upload APK & Error Logs (Always)", "completed", "success", 5)
                        )
                    )
                )
            )
        }
        try {
            val resp = api.getWorkflowJobs("Bearer $currentToken", owner, repo, runId)
            Result.success(resp.jobs)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getJobLogs(owner: String, repo: String, jobId: Long): Result<String> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val isFailJob = (jobId / 10L) == 1002L
            val logText = if (isFailJob) {
                """
                2026-11-19T07:45:10Z > Configure project :app
                2026-11-19T07:45:24Z > Task :app:checkDebugAarMetadata UP-TO-DATE
                2026-11-19T07:45:42Z > Task :app:compileDebugKotlin
                2026-11-19T07:45:55Z e: file:///home/runner/work/$repo/app/src/main/java/com/example/App.kt:42:18 Unresolved reference 'missingSymbol'.
                2026-11-19T07:45:56Z FAILURE: Build failed with an exception.
                2026-11-19T07:45:56Z * What went wrong:
                2026-11-19T07:45:56Z Execution failed for task ':app:compileDebugKotlin'.
                2026-11-19T07:45:56Z > A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers
                2026-11-19T07:46:12Z Uploading artifact kruzenlab-build-output (if: always()) -> gradle-build.log included!
                """.trimIndent()
            } else {
                """
                2026-11-19T08:10:12Z > Configure project :app
                2026-11-19T08:10:40Z > Task :app:compileDebugKotlin
                2026-11-19T08:11:55Z > Task :app:assembleDebug
                2026-11-19T08:12:38Z BUILD SUCCESSFUL in 2m 26s
                2026-11-19T08:12:42Z Uploading app/build/outputs/apk/debug/app-debug.apk & gradle-build.log
                """.trimIndent()
            }
            return@withContext Result.success(logText)
        }
        try {
            val resp = api.downloadJobLogs("Bearer $currentToken", owner, repo, jobId)
            if (!resp.isSuccessful || resp.body() == null) {
                return@withContext Result.failure(Exception("Gagal mengambil log job (HTTP ${resp.code()})"))
            }
            val text = resp.body()!!.string()
            Result.success(text.ifBlank { "Log job #$jobId kosong." })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndExtractArtifactToCache(
        owner: String,
        repo: String,
        artifact: WorkflowArtifact,
        onProgress: (stage: String, percent: Int, detail: String?) -> Unit = { _, _, _ -> }
    ): Result<List<ExtractedArtifactFile>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cacheRoot = getCiCdArtifactCacheDir()
        val tempZip = File(cacheRoot, "artifact_${artifact.id}_${System.currentTimeMillis()}.zip")
        val extractDir = File(cacheRoot, "extracted_${artifact.id}_${System.currentTimeMillis()}").apply { mkdirs() }

        try {
            onProgress("Mengunduh artifak ${artifact.name}...", 5, null)
            if (_isDemoMode.value || currentToken.isNullOrBlank()) {
                ZipOutputStream(FileOutputStream(tempZip)).use { zos ->
                    zos.putNextEntry(ZipEntry("apk/debug/app-debug.apk"))
                    zos.write("PK\u0003\u0004KruzenLab Build APK Output for $owner/$repo (${artifact.name})".toByteArray())
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("logs/gradle-build.log"))
                    val sampleGradleLog = """
                        > Task :app:preBuild UP-TO-DATE
                        > Task :app:compileDebugKotlin
                        e: Warning demo line in MainScreen.kt:18: unchecked cast
                        > Task :app:assembleDebug
                        FAILURE: Sample highlighted line if any error occurs
                        Execution failed preview sample line
                        BUILD SUCCESSFUL in 26s
                    """.trimIndent()
                    zos.write(sampleGradleLog.toByteArray())
                    zos.closeEntry()
                }
                onProgress("Mengekstrak isi ZIP...", 65, null)
            } else {
                val resp = api.downloadArtifactZip("Bearer $currentToken", owner, repo, artifact.id)
                if (!resp.isSuccessful || resp.body() == null) {
                    return@withContext Result.failure(Exception("Gagal mengunduh artifact ZIP (HTTP ${resp.code()})"))
                }
                val body = resp.body()!!
                val totalLen = body.contentLength().takeIf { it > 0 } ?: artifact.sizeInBytes
                var bytesReadTotal = 0L
                var lastReportedPct = 5
                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buf = ByteArray(8192)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            output.write(buf, 0, n)
                            bytesReadTotal += n
                            val pct = ProgressMath.streamDownloadPercent(bytesReadTotal, totalLen, 5, 62)
                            if (pct > lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(
                                    "Mengunduh artifak ${artifact.name}...",
                                    pct,
                                    com.example.xiyu.util.ZipExtractor.formatSize(bytesReadTotal)
                                )
                            }
                        }
                    }
                }
            }

            onProgress("Mengekstrak arsip artifak...", 68, null)
            val extractedList = mutableListOf<ExtractedArtifactFile>()
            val extractRootCanonical = extractDir.canonicalPath
            val textExtensions = setOf("log", "txt", "json", "yml", "yaml", "md", "xml", "kt", "kts", "pro", "properties")
            val zipTotalBytes = tempZip.length().coerceAtLeast(1L)
            var extractedIdx = 0

            ZipInputStream(FileInputStream(tempZip)).use { zis ->
                var entry = zis.nextEntry
                val buf = ByteArray(8192)
                var extractedBytesAcc = 0L
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val relPath = entry.name.replace("\\", "/").removePrefix("/")
                        val targetFile = File(extractDir, relPath)
                        val targetCanonical = targetFile.canonicalPath
                        if (!targetCanonical.startsWith(extractRootCanonical + File.separator)) {
                            throw SecurityException("Invalid ZIP entry path: $relPath")
                        }
                        targetFile.parentFile?.mkdirs()
                        FileOutputStream(targetFile).use { fos ->
                            var n: Int
                            while (zis.read(buf).also { n = it } != -1) {
                                fos.write(buf, 0, n)
                                extractedBytesAcc += n
                            }
                        }
                        val fileName = targetFile.name
                        val ext = fileName.substringAfterLast('.', "").lowercase()
                        extractedList.add(
                            ExtractedArtifactFile(
                                name = fileName,
                                relativePath = relPath,
                                localCachePath = targetFile.absolutePath,
                                sizeBytes = targetFile.length(),
                                isApk = ext == "apk",
                                isTextLike = ext in textExtensions
                            )
                        )
                        extractedIdx++
                        val pct = ProgressMath.streamDownloadPercent(extractedBytesAcc, zipTotalBytes * 2, 70, 96)
                        onProgress("Mengekstrak ($extractedIdx berkas)...", pct, relPath)
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            // Delete temporary .zip immediately after extraction
            tempZip.delete()
            onProgress("Ekstraksi selesai!", 100, "${extractedList.size} berkas")
            dbHelper.addInMemoryLog(
                "GET",
                "/actions/artifacts/${artifact.id}/zip",
                200,
                140,
                "Extracted ${extractedList.size} files to cacheDir"
            )
            Result.success(extractedList.sortedWith(compareBy({ !it.isApk }, { it.relativePath.lowercase() })))
        } catch (e: Exception) {
            tempZip.delete()
            Result.failure(e)
        }
    }

    suspend fun rerunWorkflow(owner: String, repo: String, runId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            demoCancelledIds.remove(runId)
            dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/actions/runs/$runId/rerun (demo)", 201, 20, "Re-run triggered")
            return@withContext Result.success(true)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.rerunWorkflow(authHeader, owner, repo, runId)
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/actions/runs/$runId/rerun", resp.code(), 30, "Re-run triggered")
                Result.success(true)
            } else {
                val errBody = runCatching { resp.errorBody()?.string().orEmpty() }.getOrDefault("")
                Result.failure(Exception("Gagal re-run workflow (HTTP ${resp.code()})${if (errBody.isNotBlank()) ": $errBody" else ""}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelWorkflowRun(owner: String, repo: String, runId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            demoCancelledIds.add(runId)
            dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/actions/runs/$runId/cancel (demo)", 202, 20, "Workflow run cancelled")
            return@withContext Result.success(true)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.cancelWorkflowRun(authHeader, owner, repo, runId)
            if (resp.isSuccessful) {
                dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/actions/runs/$runId/cancel", resp.code(), 30, "Workflow run cancelled")
                Result.success(true)
            } else {
                val errBody = runCatching { resp.errorBody()?.string().orEmpty() }.getOrDefault("")
                Result.failure(Exception("Gagal membatalkan workflow (HTTP ${resp.code()})${if (errBody.isNotBlank()) ": $errBody" else ""}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun triggerWorkflowDispatch(
        owner: String,
        repo: String,
        workflowIdOrFileName: String,
        ref: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanWorkflowId = workflowIdOrFileName.trim().substringAfterLast('/')
        val cleanRef = ref.trim().ifBlank { "main" }

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val newId = System.currentTimeMillis() % 100000L + 2000L
            demoAddedRuns.add(
                0,
                WorkflowRun(
                    id = newId,
                    name = cleanWorkflowId.removeSuffix(".yml").removeSuffix(".yaml"),
                    headBranch = cleanRef,
                    status = "in_progress",
                    conclusion = null,
                    htmlUrl = "https://github.com/$owner/$repo/actions/runs/$newId",
                    createdAt = java.time.Instant.now().toString(),
                    updatedAt = null
                )
            )
            dbHelper.addInMemoryLog(
                "POST",
                "/repos/$owner/$repo/actions/workflows/$cleanWorkflowId/dispatches (demo)",
                204,
                25,
                "Triggered workflow_dispatch on $cleanRef"
            )
            NotificationHelper.notifyActivity(
                context,
                title = "Workflow Dijalankan",
                message = "$cleanWorkflowId dipicu pada branch $cleanRef (Demo).",
                targetRoute = "cicd_monitor"
            )
            return@withContext Result.success(true)
        }

        try {
            val authHeader = "Bearer $currentToken"
            // GitHub may take ~1s to register a brand-new workflow file immediately after commit
            var lastCode = 0
            var lastErr = ""
            for (attempt in 0 until 3) {
                if (attempt > 0) kotlinx.coroutines.delay(1300L)
                val resp = api.triggerWorkflowDispatch(
                    auth = authHeader,
                    owner = owner,
                    repo = repo,
                    workflowId = cleanWorkflowId,
                    request = WorkflowDispatchRequest(ref = cleanRef)
                )
                if (resp.isSuccessful) {
                    NotificationHelper.notifyActivity(
                        context,
                        title = "Workflow Dijalankan",
                        message = "$cleanWorkflowId berhasil dipicu pada branch $cleanRef.",
                        targetRoute = "cicd_monitor"
                    )
                    return@withContext Result.success(true)
                }
                lastCode = resp.code()
                lastErr = runCatching { resp.errorBody()?.string().orEmpty() }.getOrDefault("")
                if (lastCode != 404 && lastCode != 422) {
                    break
                }
            }
            Result.failure(
                Exception("Gagal memicu workflow_dispatch (HTTP $lastCode)${if (lastErr.isNotBlank()) ": $lastErr" else ""}")
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getWorkflowLogs(owner: String, repo: String, runId: Long): Result<String> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val demoLogs = """
                === Workflow Run #$runId — $owner/$repo ===
                [00:01] Setting up JDK 21 Temurin...
                [00:04] Restoring Gradle dependencies cache...
                [00:11] > Task :app:compileDebugKotlin
                [00:25] > Task :app:assembleDebug
                [00:28] BUILD SUCCESSFUL in 27s
                [00:29] Uploading artifact: app-debug.apk (8.4 MB)
            """.trimIndent()
            return@withContext Result.success(demoLogs)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.downloadWorkflowLogs(authHeader, owner, repo, runId)
            if (!resp.isSuccessful || resp.body() == null) {
                return@withContext Result.failure(Exception("Gagal mengunduh log (HTTP ${resp.code()})"))
            }

            val bytes = resp.body()!!.bytes()
            val sb = StringBuilder()
            try {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            sb.appendLine("=== ${entry.name} ===")
                            val text = zis.readBytes().toString(Charsets.UTF_8)
                            sb.appendLine(text)
                            sb.appendLine()
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (_: Exception) {
                sb.append(bytes.toString(Charsets.UTF_8))
            }

            Result.success(sb.toString().ifBlank { "Log kosong untuk run #$runId" })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getWorkflowArtifacts(owner: String, repo: String, runId: Long): Result<List<WorkflowArtifact>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                listOf(
                    WorkflowArtifact(
                        id = 9001L + runId,
                        name = "kruzenlab-debug-apk",
                        sizeInBytes = 8_420_110L,
                        expired = false,
                        createdAt = "Baru saja"
                    )
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.getWorkflowArtifacts(authHeader, owner, repo, runId)
            Result.success(resp.artifacts)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadArtifactToInternalStorage(
        owner: String,
        repo: String,
        artifact: WorkflowArtifact,
        runId: Long,
        onProgress: (stage: String, percent: Int, detail: String?) -> Unit = { _, _, _ -> }
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val fileName = "${artifact.name.replace("\\s+".toRegex(), "_")}.zip"
        val destFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$fileName")
        onProgress("Menyiapkan unduhan $fileName...", 5, null)

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            onProgress("Membuat arsip artifak (Demo)...", 60, fileName)
            java.util.zip.ZipOutputStream(FileOutputStream(destFile)).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("app-debug.apk"))
                zos.write("PK\u0003\u0004KruzenLab Demo APK Artifact for $owner/$repo Run #$runId".toByteArray())
                zos.closeEntry()
            }
            val rec = DownloadRecord(
                repoFullName = "$owner/$repo",
                fileName = fileName,
                fileType = "zip",
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = runId
            )
            val id = dbHelper.insertDownload(rec)
            onProgress("Unduhan selesai!", 100, com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes))
            return@withContext Result.success(rec.copy(id = id))
        }

        try {
            val authHeader = "Bearer $currentToken"
            val resp = api.downloadArtifactZip(authHeader, owner, repo, artifact.id)
            if (!resp.isSuccessful || resp.body() == null) {
                return@withContext Result.failure(Exception("Gagal mengunduh artifak (HTTP ${resp.code()})"))
            }

            val body = resp.body()!!
            val totalLen = body.contentLength().takeIf { it > 0 } ?: artifact.sizeInBytes
            var readTotal = 0L
            var lastPct = 5
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(8192)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        output.write(buf, 0, n)
                        readTotal += n
                        val pct = ProgressMath.streamDownloadPercent(readTotal, totalLen, 5, 96)
                        if (pct > lastPct) {
                            lastPct = pct
                            onProgress(
                                "Mengunduh $fileName...",
                                pct,
                                com.example.xiyu.util.ZipExtractor.formatSize(readTotal)
                            )
                        }
                    }
                }
            }

            val rec = DownloadRecord(
                repoFullName = "$owner/$repo",
                fileName = fileName,
                fileType = "zip",
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = runId
            )
            val id = dbHelper.insertDownload(rec)
            dbHelper.addInMemoryLog("GET", "/actions/artifacts/${artifact.id}/zip", 200, 120, "Saved $fileName")
            onProgress("Unduhan selesai!", 100, com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes))
            Result.success(rec.copy(id = id))
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            Result.failure(e)
        }
    }

    suspend fun saveLogToDownloads(
        owner: String,
        repo: String,
        runId: Long,
        logText: String
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val fileName = "${repo}_run_${runId}.log"
        val destFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$fileName")
        destFile.writeText(logText)
        val rec = DownloadRecord(
            repoFullName = "$owner/$repo",
            fileName = fileName,
            fileType = "log",
            localPath = destFile.absolutePath,
            sizeBytes = destFile.length(),
            sourceRunId = runId
        )
        val id = dbHelper.insertDownload(rec)
        Result.success(rec.copy(id = id))
    }

    suspend fun extractZipDownloadEntry(
        downloadRecord: DownloadRecord,
        onProgress: (stage: String, percent: Int) -> Unit = { _, _ -> }
    ): Result<List<DownloadRecord>> = withContext(Dispatchers.IO) {
        val srcFile = File(downloadRecord.localPath)
        if (!srcFile.exists()) return@withContext Result.failure(Exception("File tidak ditemukan di penyimpanan internal"))

        onProgress("Membaca isi ${downloadRecord.fileName}...", 10)
        val extractedRecords = mutableListOf<DownloadRecord>()
        val totalZipSize = srcFile.length().coerceAtLeast(1L)
        var outBytesAcc = 0L
        ZipInputStream(srcFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val outName = entry.name.substringAfterLast('/')
                    val outFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$outName")
                    FileOutputStream(outFile).use { out ->
                        zis.copyTo(out)
                    }
                    outBytesAcc += outFile.length()
                    val fType = when {
                        outName.endsWith(".apk", true) -> "apk"
                        outName.endsWith(".zip", true) -> "zip"
                        outName.endsWith(".log", true) || outName.endsWith(".txt", true) -> "log"
                        else -> "asset"
                    }
                    val rec = DownloadRecord(
                        repoFullName = downloadRecord.repoFullName,
                        fileName = outName,
                        fileType = fType,
                        localPath = outFile.absolutePath,
                        sizeBytes = outFile.length(),
                        sourceRunId = downloadRecord.sourceRunId
                    )
                    val id = dbHelper.insertDownload(rec)
                    extractedRecords.add(rec.copy(id = id))
                    val pct = ProgressMath.streamDownloadPercent(outBytesAcc, totalZipSize * 2, 15, 95)
                    onProgress("Mengekstrak ${extractedRecords.size}: $outName", pct)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        onProgress("Ekstraksi selesai!", 100)
        Result.success(extractedRecords)
    }

    suspend fun deleteInternalDownload(record: DownloadRecord) = withContext(Dispatchers.IO) {
        try {
            val file = File(record.localPath)
            if (file.exists()) file.delete()
        } catch (_: Exception) {}
        dbHelper.deleteDownload(record.id)
    }

    // Direct Git Data API wrappers for WorkManager resumable UploadWorker
    suspend fun createBlobWithCheckpoint(
        owner: String,
        repo: String,
        contentBase64: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success("demo_blob_${System.currentTimeMillis()}_${(100..999).random()}")
        }
        try {
            val resp = api.createBlob("Bearer $currentToken", owner, repo, BlobRequest(contentBase64, "base64"))
            Result.success(resp.sha)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Streams binary file content directly into Base64 JSON request body via OkHttp RequestBody
     * without allocating large Base64 strings in JVM heap (supports up to 100 MB per single file).
     */
    suspend fun createBlobFromFileStreaming(
        owner: String,
        repo: String,
        stagingFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success("demo_blob_${System.currentTimeMillis()}_${(100..999).random()}")
        }
        if (!stagingFile.exists()) {
            return@withContext Result.failure(IllegalStateException("Staging file tidak ditemukan: ${stagingFile.name}"))
        }
        try {
            val rawBaseUrl = dbHelper.configState.value.githubApiUrl.ifBlank { GitHubApiService.DEFAULT_BASE_URL }
            val safeBase = if (rawBaseUrl.endsWith("/")) rawBaseUrl else "$rawBaseUrl/"
            val endpointUrl = "${safeBase}repos/$owner/$repo/git/blobs"

            val streamingBody = object : RequestBody() {
                override fun contentType() = "application/json; charset=utf-8".toMediaType()

                override fun writeTo(sink: BufferedSink) {
                    val out = sink.outputStream()
                    out.write("{\"encoding\":\"base64\",\"content\":\"".toByteArray(Charsets.UTF_8))
                    val nonClosingOut = object : FilterOutputStream(out) {
                        override fun close() {
                            out.flush()
                        }
                    }
                    Base64OutputStream(nonClosingOut, Base64.NO_WRAP).use { b64Out ->
                        FileInputStream(stagingFile).use { fis ->
                            val buf = ByteArray(16 * 1024)
                            var n: Int
                            while (fis.read(buf).also { n = it } != -1) {
                                b64Out.write(buf, 0, n)
                            }
                        }
                    }
                    out.write("\"}".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }

            val req = Request.Builder()
                .url(endpointUrl)
                .header("Authorization", "Bearer $currentToken")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .post(streamingBody)
                .build()

            var resp = httpClient.newCall(req).execute()
            var bodyStr = resp.body?.string().orEmpty()
            var code = resp.code
            resp.close()

            if (code == 401) {
                val recovered = tryRehydrateTokenFromSavedAccounts()
                if (!recovered.isNullOrBlank()) {
                    val retryReq = req.newBuilder().header("Authorization", "Bearer $recovered").build()
                    resp = httpClient.newCall(retryReq).execute()
                    bodyStr = resp.body?.string().orEmpty()
                    code = resp.code
                    resp.close()
                }
            }

            if (code !in 200..299) {
                if (code == 401 && dbHelper.configState.value.enableLogErrorAdvisor) {
                    NotificationHelper.notifyError(
                        context,
                        title = "HTTP 401 saat Upload Blob",
                        message = "Token kedaluwarsa atau ditolak. Ketuk untuk login ulang dengan Classic PAT.",
                        targetRoute = "login"
                    )
                }
                return@withContext Result.failure(Exception("Gagal upload blob HTTP $code: $bodyStr"))
            }
            val parsed = Gson().fromJson(bodyStr, BlobResponse::class.java)
            Result.success(parsed.sha)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Explorer Source ZIP Download, Direct File Save, Branch Compare/Merge/Default/Delete, Global Code Search & Vercel Webhook
    suspend fun downloadSourceZipToDownloads(
        owner: String,
        repo: String,
        branch: String,
        onProgress: (stage: String, percent: Int, detail: String?) -> Unit = { _, _, _ -> }
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val safeBranch = branch.ifBlank { "main" }.replace("/", "_")
        val fileName = "$repo-$safeBranch.zip"
        val destFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$fileName")
        onProgress("Menghubungi GitHub untuk $fileName...", 5, null)

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            onProgress("Mengemas Source ZIP (Demo)...", 55, fileName)
            ZipOutputStream(FileOutputStream(destFile)).use { zos ->
                zos.putNextEntry(ZipEntry("$repo-$safeBranch/README.md"))
                zos.write("# $owner/$repo ($branch)\n\nDemo source ZIP snapshot by kruzenlab-uploader.\n".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("$repo-$safeBranch/src/Main.kt"))
                zos.write("fun main() = println(\"KruzenLab $repo@$branch\")\n".toByteArray())
                zos.closeEntry()
            }
            val rec = DownloadRecord(
                repoFullName = "$owner/$repo",
                fileName = fileName,
                fileType = "zip",
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = null
            )
            val id = dbHelper.insertDownload(rec)
            dbHelper.addInMemoryLog("GET", "/repos/$owner/$repo/zipball/$branch (demo)", 200, 25, "Saved $fileName")
            NotificationHelper.notifyActivity(
                context,
                title = "Source ZIP Tersimpan",
                message = "$fileName siap di tab Downloads.",
                targetRoute = "downloads",
                isDownload = true
            )
            onProgress("Source ZIP tersimpan!", 100, com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes))
            return@withContext Result.success(rec.copy(id = id))
        }

        try {
            val resp = api.downloadRepoZipball("Bearer $currentToken", owner, repo, branch.ifBlank { "main" })
            if (!resp.isSuccessful || resp.body() == null) {
                return@withContext Result.failure(Exception("Gagal unduh Source ZIP (HTTP ${resp.code()})"))
            }
            val body = resp.body()!!
            val totalLen = body.contentLength()
            var readTotal = 0L
            var lastPct = 5
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(8192)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        output.write(buf, 0, n)
                        readTotal += n
                        val pct = ProgressMath.streamDownloadPercent(readTotal, totalLen, 8, 96)
                        if (pct > lastPct) {
                            lastPct = pct
                            onProgress(
                                "Mengunduh $fileName...",
                                pct,
                                com.example.xiyu.util.ZipExtractor.formatSize(readTotal)
                            )
                        }
                    }
                }
            }
            val rec = DownloadRecord(
                repoFullName = "$owner/$repo",
                fileName = fileName,
                fileType = "zip",
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = null
            )
            val id = dbHelper.insertDownload(rec)
            NotificationHelper.notifyActivity(
                context,
                title = "Source ZIP Diunduh",
                message = "$fileName (${com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes)}) tersimpan di Downloads.",
                targetRoute = "downloads",
                isDownload = true
            )
            onProgress("Source ZIP selesai diunduh!", 100, com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes))
            Result.success(rec.copy(id = id))
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            Result.failure(e)
        }
    }

    /**
     * Downloads a single folder (all nested files recursively) from GitHub and packages it into a .zip file,
     * preserving the folder hierarchy and emitting deterministic 0–100% progress.
     */
    suspend fun downloadFolderAsZipToDownloads(
        owner: String,
        repo: String,
        branch: String,
        folderPath: String,
        cachedTreeNodes: List<GitTreeNode>? = null,
        onProgress: (stage: String, percent: Int, detail: String?) -> Unit = { _, _, _ -> }
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanFolder = folderPath.replace("\\", "/").trim('/')
        val cleanBranch = branch.ifBlank { "main" }
        val safeBranch = cleanBranch.replace("/", "_")
        val folderBaseName = cleanFolder.substringAfterLast('/').ifBlank { repo }
        val fileName = "${folderBaseName}-${safeBranch}.zip"
        val destFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$fileName")

        try {
            onProgress("Memindai isi folder $cleanFolder...", 4, null)
            val treeNodes = if (!cachedTreeNodes.isNullOrEmpty()) {
                cachedTreeNodes
            } else {
                getBranchGitTreeRecursive(owner, repo, cleanBranch)
                    .getOrElse { return@withContext Result.failure(it) }
            }

            val prefix = if (cleanFolder.isEmpty()) "" else "$cleanFolder/"
            val blobs = treeNodes.filter { node ->
                node.type == "blob" && (prefix.isEmpty() || node.path.startsWith(prefix) || node.path == cleanFolder)
            }
            if (blobs.isEmpty()) {
                return@withContext Result.failure(Exception("Folder \"$cleanFolder\" tidak memiliki berkas untuk dikemas ke ZIP."))
            }

            val parentBase = if (cleanFolder.contains('/')) cleanFolder.substringBeforeLast('/') + "/" else ""
            val totalFiles = blobs.size
            onProgress("Mengemas $totalFiles berkas ke $fileName...", 8, "0/$totalFiles")

            ZipOutputStream(FileOutputStream(destFile)).use { zos ->
                blobs.forEachIndexed { idx, node ->
                    val entryPath = if (cleanFolder.isEmpty()) {
                        node.path.trimStart('/')
                    } else if (parentBase.isNotEmpty() && node.path.startsWith(parentBase)) {
                        node.path.removePrefix(parentBase).trimStart('/')
                    } else {
                        node.path.trimStart('/')
                    }

                    val rawBytes: ByteArray = if (_isDemoMode.value || currentToken.isNullOrBlank()) {
                        val demoItem = getSingleFileContent(owner, repo, node.path, cleanBranch).getOrNull()
                        val b64 = demoItem?.content
                        if (!b64.isNullOrBlank()) {
                            runCatching { Base64.decode(b64.replace("\n", ""), Base64.DEFAULT) }
                                .getOrElse { b64.toByteArray(Charsets.UTF_8) }
                        } else {
                            "// Demo content for ${node.path}\n".toByteArray(Charsets.UTF_8)
                        }
                    } else {
                        val authHeader = "Bearer $currentToken"
                        val blobResp = api.getBlob(authHeader, owner, repo, node.sha)
                        if (blobResp.isSuccessful && blobResp.body() != null) {
                            val b = blobResp.body()!!
                            if (b.encoding.equals("base64", ignoreCase = true) || b.encoding.isBlank()) {
                                runCatching { Base64.decode(b.content.replace("\n", ""), Base64.DEFAULT) }
                                    .getOrElse { b.content.toByteArray(Charsets.UTF_8) }
                            } else {
                                b.content.toByteArray(Charsets.UTF_8)
                            }
                        } else {
                            val singleItem = getSingleFileContent(owner, repo, node.path, cleanBranch)
                                .getOrElse { throw Exception("Gagal mengambil berkas ${node.path} (HTTP ${blobResp.code()})") }
                            val b64 = singleItem.content.orEmpty()
                            runCatching { Base64.decode(b64.replace("\n", ""), Base64.DEFAULT) }
                                .getOrElse { b64.toByteArray(Charsets.UTF_8) }
                        }
                    }

                    if (entryPath.isNotBlank()) {
                        zos.putNextEntry(ZipEntry(entryPath))
                        zos.write(rawBytes)
                        zos.closeEntry()
                    }

                    val pct = ProgressMath.fractionPercent(idx + 1, totalFiles, 10, 96)
                    onProgress("Mengemas folder ZIP (${idx + 1}/$totalFiles)...", pct, node.path)
                }
            }

            val rec = DownloadRecord(
                repoFullName = "$owner/$repo",
                fileName = fileName,
                fileType = "zip",
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = null
            )
            val id = dbHelper.insertDownload(rec)
            dbHelper.addInMemoryLog(
                "GET",
                "/repos/$owner/$repo/folder-zip/$cleanFolder",
                200,
                120,
                "Packaged $totalFiles files -> $fileName"
            )
            NotificationHelper.notifyActivity(
                context,
                title = "Folder ZIP Tersimpan",
                message = "$fileName ($totalFiles berkas · ${com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes)}) siap di Downloads.",
                targetRoute = "downloads",
                isDownload = true
            )
            onProgress("Folder ZIP selesai!", 100, "$totalFiles berkas · ${com.example.xiyu.util.ZipExtractor.formatSize(rec.sizeBytes)}")
            Result.success(rec.copy(id = id))
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            Result.failure(e)
        }
    }

    suspend fun saveFileBytesToInternalDownloads(
        repoFullName: String,
        fileName: String,
        bytes: ByteArray,
        sourceRunId: Long? = null
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        try {
            val cleanName = fileName.substringAfterLast('/').ifBlank { "downloaded_file" }
            val destFile = File(getDownloadsDir(), "${System.currentTimeMillis()}_$cleanName")
            destFile.writeBytes(bytes)
            val fType = when {
                cleanName.endsWith(".apk", true) -> "apk"
                cleanName.endsWith(".zip", true) -> "zip"
                cleanName.endsWith(".log", true) || cleanName.endsWith(".txt", true) -> "log"
                else -> "asset"
            }
            val rec = DownloadRecord(
                repoFullName = repoFullName,
                fileName = cleanName,
                fileType = fType,
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                sourceRunId = sourceRunId
            )
            val id = dbHelper.insertDownload(rec)
            NotificationHelper.notifyActivity(
                context,
                title = "File Tersimpan ke Downloads",
                message = "$cleanName siap dibuka dari tab Downloads.",
                targetRoute = "downloads",
                isDownload = true
            )
            Result.success(rec.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun compareBranches(
        owner: String,
        repo: String,
        baseBranch: String,
        headBranch: String
    ): Result<BranchCompareResponse> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                BranchCompareResponse(
                    status = if (baseBranch == headBranch) "identical" else "ahead",
                    aheadBy = if (baseBranch == headBranch) 0 else 3,
                    behindBy = 0,
                    totalCommits = if (baseBranch == headBranch) 0 else 3,
                    htmlUrl = "https://github.com/$owner/$repo/compare/$baseBranch...$headBranch",
                    files = if (baseBranch == headBranch) emptyList() else listOf(
                        CompareFileItem("app/src/MainActivity.kt", "modified", 24, 5, 29),
                        CompareFileItem("README.md", "modified", 8, 2, 10),
                        CompareFileItem(".github/workflows/build.yml", "added", 42, 0, 42)
                    )
                )
            )
        }
        try {
            val basehead = "${URLEncoder.encode(baseBranch, "UTF-8")}...${URLEncoder.encode(headBranch, "UTF-8")}"
            val resp = api.compareBranches("Bearer $currentToken", owner, repo, basehead)
            Result.success(resp)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun mergeBranch(
        owner: String,
        repo: String,
        baseBranch: String,
        headBranch: String,
        commitMessage: String = "Merge $headBranch into $baseBranch via kruzenlab-uploader"
    ): Result<MergeBranchResponse> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("POST", "/repos/$owner/$repo/merges (demo)", 201, 20, "Merged $headBranch -> $baseBranch")
            return@withContext Result.success(
                MergeBranchResponse(sha = "demo_merge_${System.currentTimeMillis()}", merged = true, message = "Demo merge successful")
            )
        }
        try {
            val resp = api.mergeBranches(
                "Bearer $currentToken",
                owner,
                repo,
                MergeBranchRequest(base = baseBranch, head = headBranch, commitMessage = commitMessage)
            )
            if (resp.isSuccessful) {
                val body = resp.body() ?: MergeBranchResponse(merged = true, message = "Fast-forward / up to date")
                NotificationHelper.notifyActivity(
                    context,
                    title = "Merge Branch Berhasil",
                    message = "$headBranch -> $baseBranch pada $owner/$repo",
                    targetRoute = "repo_explorer"
                )
                Result.success(body)
            } else {
                Result.failure(Exception("Gagal merge branch (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setDefaultBranch(
        owner: String,
        repo: String,
        newDefaultBranch: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("PATCH", "/repos/$owner/$repo (demo)", 200, 15, "Default branch -> $newDefaultBranch")
            return@withContext Result.success(true)
        }
        try {
            val resp = api.updateRepository(
                "Bearer $currentToken",
                owner,
                repo,
                UpdateRepoRequest(defaultBranch = newDefaultBranch)
            )
            if (resp.isSuccessful) {
                Result.success(true)
            } else {
                Result.failure(Exception("Gagal ubah default branch (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteBranch(
        owner: String,
        repo: String,
        branchName: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            dbHelper.addInMemoryLog("DELETE", "/repos/$owner/$repo/git/refs/heads/$branchName (demo)", 204, 15, "Deleted branch $branchName")
            return@withContext Result.success(true)
        }
        try {
            val resp = api.deleteBranchRef("Bearer $currentToken", owner, repo, branchName)
            if (resp.isSuccessful) {
                Result.success(true)
            } else {
                Result.failure(Exception("Gagal hapus branch $branchName (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchRepoCode(
        owner: String,
        repo: String,
        query: String
    ): Result<List<GlobalCodeSearchResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext Result.success(emptyList())
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val demoCandidates = listOf(
                GlobalCodeSearchResult("MainActivity.kt", "app/src/MainActivity.kt", "f5555"),
                GlobalCodeSearchResult("build.gradle.kts", "app/build.gradle.kts", "f4444"),
                GlobalCodeSearchResult("build.yml", ".github/workflows/build.yml", "f0003"),
                GlobalCodeSearchResult("README.md", "README.md", "f1111"),
                GlobalCodeSearchResult("package.json", "package.json", "f2222")
            )
            return@withContext Result.success(
                demoCandidates.filter {
                    it.name.contains(cleanQuery, ignoreCase = true) ||
                        it.path.contains(cleanQuery, ignoreCase = true)
                }.ifEmpty { demoCandidates.take(2) }
            )
        }
        try {
            val fullQuery = "$cleanQuery repo:$owner/$repo"
            val resp = api.searchCode("Bearer $currentToken", fullQuery)
            Result.success(resp.items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun triggerVercelWebhook(
        repoFullName: String,
        hookUrl: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = hookUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("URL Deploy Hook Vercel harus diawali https://"))
        }
        if (_isDemoMode.value) {
            dbHelper.markWebhookDeployed(repoFullName)
            dbHelper.addInMemoryLog("POST", "/vercel-hook (demo)", 201, 30, "Triggered demo deploy for $repoFullName")
            NotificationHelper.notifyActivity(
                context,
                title = "Vercel Deploy Dipicu",
                message = "Webhook deployment berhasil dikirim untuk $repoFullName (Demo).",
                targetRoute = "repo_explorer"
            )
            return@withContext Result.success("Demo Vercel Deploy Hook berhasil dipicu!")
        }
        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val resp = httpClient.newCall(req).execute()
            val code = resp.code
            val body = resp.body?.string().orEmpty()
            resp.close()
            if (code in 200..299) {
                dbHelper.markWebhookDeployed(repoFullName)
                NotificationHelper.notifyActivity(
                    context,
                    title = "Vercel Deploy Dipicu",
                    message = "Deployment build dimulai untuk $repoFullName (HTTP $code).",
                    targetRoute = "repo_explorer"
                )
                Result.success("Vercel Deploy dimulai (HTTP $code)")
            } else {
                Result.failure(Exception("Vercel Hook ditolak (HTTP $code): $body"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun commitTreeAndPush(
        owner: String,
        repo: String,
        branch: String,
        message: String,
        treeItems: List<TreeItem>
    ): Result<CommitResult> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim().replace("\\s+".toRegex(), "-")
        val cleanBranch = branch.trim().ifEmpty { "main" }
        val commitMsg = message.trim().ifEmpty { "Batch upload via kruzenlab-uploader" }

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val mockSha = "kz" + (1000000..9999999).random() + "ff"
            val commitUrl = "https://github.com/$cleanOwner/$cleanRepo/commit/$mockSha"
            dbHelper.recordCommit(
                CommitRecord(
                    repoName = cleanRepo,
                    owner = cleanOwner,
                    commitSha = mockSha,
                    branch = cleanBranch,
                    fileCount = treeItems.size,
                    commitMessage = commitMsg,
                    htmlUrl = commitUrl
                )
            )
            return@withContext Result.success(
                CommitResult(
                    success = true,
                    commitSha = mockSha,
                    htmlUrl = commitUrl,
                    repoUrl = "https://github.com/$cleanOwner/$cleanRepo",
                    fullName = "$cleanOwner/$cleanRepo",
                    fileCount = treeItems.size
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            var parentCommitSha: String? = null
            var baseTreeSha: String? = null
            var isBrandNewRepo = false

            try {
                val refResp = api.getBranchRef(authHeader, cleanOwner, cleanRepo, cleanBranch)
                if (refResp.isSuccessful && refResp.body() != null) {
                    parentCommitSha = refResp.body()?.`object`?.sha
                    if (!parentCommitSha.isNullOrEmpty()) {
                        val parentCommit = api.getCommit(authHeader, cleanOwner, cleanRepo, parentCommitSha)
                        baseTreeSha = parentCommit.tree.sha
                    }
                } else if (refResp.code() == 404) {
                    isBrandNewRepo = true
                }
            } catch (_: Exception) {
                isBrandNewRepo = true
            }

            val treeResp = api.createTree(
                auth = authHeader,
                owner = cleanOwner,
                repo = cleanRepo,
                request = TreeRequest(tree = treeItems, baseTree = baseTreeSha)
            )

            val commitResp = api.createCommit(
                auth = authHeader,
                owner = cleanOwner,
                repo = cleanRepo,
                request = CommitRequest(
                    message = commitMsg,
                    tree = treeResp.sha,
                    parents = if (parentCommitSha != null) listOf(parentCommitSha) else null
                )
            )

            if (parentCommitSha != null && !isBrandNewRepo) {
                val updateResp = api.updateRef(
                    auth = authHeader,
                    owner = cleanOwner,
                    repo = cleanRepo,
                    branch = cleanBranch,
                    request = RefRequest(sha = commitResp.sha)
                )
                if (!updateResp.isSuccessful && updateResp.code() == 422) {
                    api.createRef(
                        auth = authHeader,
                        owner = cleanOwner,
                        repo = cleanRepo,
                        request = RefRequest(ref = "refs/heads/$cleanBranch", sha = commitResp.sha)
                    )
                }
            } else {
                api.createRef(
                    auth = authHeader,
                    owner = cleanOwner,
                    repo = cleanRepo,
                    request = RefRequest(ref = "refs/heads/$cleanBranch", sha = commitResp.sha)
                )
            }

            val commitUrl = commitResp.htmlUrl ?: "https://github.com/$cleanOwner/$cleanRepo/commit/${commitResp.sha}"
            dbHelper.recordCommit(
                CommitRecord(
                    repoName = cleanRepo,
                    owner = cleanOwner,
                    commitSha = commitResp.sha,
                    branch = cleanBranch,
                    fileCount = treeItems.size,
                    commitMessage = commitMsg,
                    htmlUrl = commitUrl
                )
            )
            fetchRateLimitInternal(currentToken)

            Result.success(
                CommitResult(
                    success = true,
                    commitSha = commitResp.sha,
                    htmlUrl = commitUrl,
                    repoUrl = "https://github.com/$cleanOwner/$cleanRepo",
                    fullName = "$cleanOwner/$cleanRepo",
                    fileCount = treeItems.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Legacy direct call kept compatible
    suspend fun commitAndPush(
        owner: String,
        repo: String,
        branch: String,
        message: String,
        entries: List<FileEntry>,
        onProgress: (stage: String, percent: Int) -> Unit
    ): Result<CommitResult> = withContext(Dispatchers.IO) {
        val selectedFiles = entries.filter { it.isSelected }
        if (selectedFiles.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Please select at least one file."))
        }

        val treeItems = mutableListOf<TreeItem>()
        for (i in selectedFiles.indices) {
            val file = selectedFiles[i]
            val pct = ((i + 1) * 75) / selectedFiles.size
            onProgress("Mengunggah blob ${i + 1}/${selectedFiles.size}: ${file.path}", pct)
            val blobRes = createBlobWithCheckpoint(owner, repo, file.contentBase64)
            if (blobRes.isFailure) {
                return@withContext Result.failure(blobRes.exceptionOrNull() ?: Exception("Blob upload failed"))
            }
            treeItems.add(TreeItem(path = file.path.removePrefix("/"), sha = blobRes.getOrThrow()))
        }

        onProgress("Membuat Git Tree & Commit tunggal…", 90)
        val commitRes = commitTreeAndPush(owner, repo, branch, message, treeItems)
        if (commitRes.isSuccess) {
            onProgress("Selesai!", 100)
        }
        commitRes
    }

    // ==================== GitHub Actions Secrets CRUD (SealedBox Encrypted) ====================

    suspend fun getRepoSecrets(owner: String, repo: String): Result<List<RepoSecretItem>> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val key = "$owner/$repo"
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val existing = demoSecretsByRepo.getOrPut(key) {
                mutableListOf(
                    RepoSecretItem("ANDROID_KEYSTORE_BASE64", "2026-11-18T10:00:00Z", "2026-11-20T09:15:00Z"),
                    RepoSecretItem("KEYSTORE_PASSWORD", "2026-11-18T10:02:00Z", "2026-11-20T09:15:00Z")
                )
            }
            return@withContext Result.success(existing.toList())
        }
        try {
            val resp = api.getRepoSecrets("Bearer $currentToken", owner, repo)
            if (resp.isSuccessful && resp.body() != null) {
                Result.success(resp.body()!!.secrets)
            } else {
                Result.failure(Exception("Gagal memuat secrets (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun upsertRepoSecret(
        owner: String,
        repo: String,
        secretName: String,
        secretValue: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanName = secretName.trim().uppercase().replace("[^A-Z0-9_]".toRegex(), "_")
        if (cleanName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Nama secret tidak boleh kosong"))
        }
        if (secretValue.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Nilai secret tidak boleh kosong"))
        }
        val currentToken = _token.value
        val repoKey = "$owner/$repo"
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val list = demoSecretsByRepo.getOrPut(repoKey) { mutableListOf() }
            list.removeAll { it.name.equals(cleanName, ignoreCase = true) }
            list.add(0, RepoSecretItem(cleanName, "Baru saja", "Baru saja"))
            dbHelper.addInMemoryLog("PUT", "/repos/$repoKey/actions/secrets/$cleanName (demo)", 204, 25, "Saved SealedBox secret $cleanName")
            return@withContext Result.success(true)
        }
        try {
            val authHeader = "Bearer $currentToken"
            val pubKeyResp = api.getRepoSecretsPublicKey(authHeader, owner, repo)
            if (!pubKeyResp.isSuccessful || pubKeyResp.body() == null) {
                return@withContext Result.failure(Exception("Gagal mengambil public key repo (HTTP ${pubKeyResp.code()})"))
            }
            val pubKey = pubKeyResp.body()!!
            val encryptedBase64 = SealedBoxCrypto.sealBase64(secretValue, pubKey.key)
            val upsertResp = api.upsertRepoSecret(
                auth = authHeader,
                owner = owner,
                repo = repo,
                secretName = cleanName,
                request = UpsertSecretRequest(
                    encryptedValue = encryptedBase64,
                    keyId = pubKey.keyId
                )
            )
            if (upsertResp.isSuccessful) {
                NotificationHelper.notifyActivity(
                    context,
                    title = "Secret Disimpan",
                    message = "$cleanName berhasil dienkripsi (SealedBox) ke $repoKey.",
                    targetRoute = "workflow_release"
                )
                Result.success(true)
            } else {
                Result.failure(Exception("Gagal menyimpan secret (HTTP ${upsertResp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRepoSecret(
        owner: String,
        repo: String,
        secretName: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val repoKey = "$owner/$repo"
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            demoSecretsByRepo[repoKey]?.removeAll { it.name.equals(secretName, ignoreCase = true) }
            dbHelper.addInMemoryLog("DELETE", "/repos/$repoKey/actions/secrets/$secretName (demo)", 204, 15, "Deleted secret $secretName")
            return@withContext Result.success(true)
        }
        try {
            val resp = api.deleteRepoSecret("Bearer $currentToken", owner, repo, secretName)
            if (resp.isSuccessful) {
                Result.success(true)
            } else {
                Result.failure(Exception("Gagal menghapus secret (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ==================== Repo Duplication & Upstream Sync ====================

    suspend fun getRepositoryPublicInfo(owner: String, repo: String): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim()
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                GitHubRepo(
                    id = System.currentTimeMillis(),
                    name = cleanRepo,
                    fullName = "$cleanOwner/$cleanRepo",
                    isPrivate = false,
                    defaultBranch = "main",
                    htmlUrl = "https://github.com/$cleanOwner/$cleanRepo",
                    description = "Source repository $cleanOwner/$cleanRepo"
                )
            )
        }
        try {
            val resp = api.getRepository("Bearer $currentToken", cleanOwner, cleanRepo)
            if (resp.isSuccessful && resp.body() != null) {
                val r = resp.body()!!
                Result.success(
                    GitHubRepo(
                        id = r.id,
                        name = r.name,
                        fullName = r.fullName,
                        isPrivate = r.private,
                        defaultBranch = r.defaultBranch ?: "main",
                        htmlUrl = r.htmlUrl ?: "https://github.com/${r.fullName}",
                        description = r.description
                    )
                )
            } else {
                Result.failure(Exception("Repositori $cleanOwner/$cleanRepo tidak ditemukan (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun checkRepoNameAvailable(owner: String, candidateName: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanName = candidateName.trim().replace("\\s+".toRegex(), "-")
        if (cleanName.isBlank()) return@withContext Result.success(false)
        val currentToken = _token.value
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val existing = getRepositories().getOrDefault(emptyList())
            val taken = existing.any { it.name.equals(cleanName, ignoreCase = true) }
            return@withContext Result.success(!taken)
        }
        try {
            val resp = api.getRepository("Bearer $currentToken", owner, cleanName)
            when (resp.code()) {
                404 -> Result.success(true)
                in 200..299 -> Result.success(false)
                else -> Result.failure(Exception("HTTP ${resp.code()} saat memeriksa ketersediaan nama"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun suggestAvailableCopyName(
        targetOwner: String,
        sourceRepoName: String,
        preferredSuffix: String = "-copy"
    ): String = withContext(Dispatchers.IO) {
        val base = sourceRepoName.trim().replace("\\s+".toRegex(), "-")
        val firstTry = "$base$preferredSuffix"
        if (checkRepoNameAvailable(targetOwner, firstTry).getOrDefault(false)) {
            return@withContext firstTry
        }
        for (idx in 2..15) {
            val candidate = "$firstTry-$idx"
            if (checkRepoNameAvailable(targetOwner, candidate).getOrDefault(false)) {
                return@withContext candidate
            }
        }
        "$firstTry-${(100..999).random()}"
    }

    suspend fun duplicateRepository(
        options: DuplicateRepoOptions,
        onProgress: (String) -> Unit = {},
        onProgressPercent: (String, Int) -> Unit = { _, _ -> }
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val srcOwner = options.sourceOwner.trim()
        val srcRepo = options.sourceRepo.trim()
        val destOwner = _currentUser.value?.login ?: srcOwner
        val normalizedNewName = options.newRepoName.trim().replace("\\s+".toRegex(), "-")

        if (srcOwner.isBlank() || srcRepo.isBlank() || normalizedNewName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Data repositori sumber dan nama baru harus lengkap"))
        }

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val msg = "Menyalin struktur tree & branch $srcOwner/$srcRepo..."
            onProgress(msg)
            onProgressPercent(msg, 55)
            val finalName = if (checkRepoNameAvailable(destOwner, normalizedNewName).getOrDefault(true)) {
                normalizedNewName
            } else {
                suggestAvailableCopyName(destOwner, srcRepo, "-copy")
            }
            val created = createRepository(
                name = finalName,
                description = options.description?.ifBlank { null } ?: "Copy of $srcOwner/$srcRepo",
                isPrivate = options.isPrivate
            ).getOrThrow()
            val branchStr = if (options.copyAllBranches) "main,dev,v2.0-release" else "main"
            dbHelper.saveRepoUpstream(
                RepoUpstreamEntity(
                    repoFullName = created.fullName,
                    upstreamFullName = "$srcOwner/$srcRepo",
                    copiedBranches = branchStr,
                    lastSyncedAt = System.currentTimeMillis()
                )
            )
            dbHelper.addInMemoryLog("POST", "/repos/$srcOwner/$srcRepo/duplicate (demo)", 201, 45, "Duplicated to ${created.fullName}")
            onProgressPercent("Duplikasi selesai!", 100)
            return@withContext Result.success(created)
        }

        try {
            val authHeader = "Bearer $currentToken"
            val m1 = "Memvalidasi repositori sumber $srcOwner/$srcRepo..."
            onProgress(m1)
            onProgressPercent(m1, 5)
            val srcInfo = getRepositoryPublicInfo(srcOwner, srcRepo).getOrElse { return@withContext Result.failure(it) }

            val m2 = "Memeriksa ketersediaan nama $destOwner/$normalizedNewName..."
            onProgress(m2)
            onProgressPercent(m2, 12)
            val finalRepoName = if (checkRepoNameAvailable(destOwner, normalizedNewName).getOrDefault(true)) {
                normalizedNewName
            } else {
                suggestAvailableCopyName(destOwner, normalizedNewName.removeSuffix("-copy"), "-copy")
            }

            val m3 = "Membuat repositori tujuan $finalRepoName..."
            onProgress(m3)
            onProgressPercent(m3, 18)
            val newRepo = createRepository(
                name = finalRepoName,
                description = options.description?.ifBlank { null } ?: "Mirror/Copy of $srcOwner/$srcRepo",
                isPrivate = options.isPrivate
            ).getOrElse { return@withContext Result.failure(it) }

            val srcBranches = getBranches(srcOwner, srcRepo).getOrDefault(emptyList())
            val branchesToCopy = if (options.copyAllBranches && srcBranches.isNotEmpty()) {
                val def = srcInfo.defaultBranch
                srcBranches.sortedByDescending { it.name == def }
            } else {
                val mainBranch = srcBranches.find { it.name == srcInfo.defaultBranch } ?: srcBranches.firstOrNull()
                if (mainBranch != null) listOf(mainBranch) else emptyList()
            }

            // Cache copied sourceBlobSha -> targetBlobSha across branches
            val blobShaCache = mutableMapOf<String, String>()
            val copiedBranchNames = mutableListOf<String>()

            for ((bIdx, branchObj) in branchesToCopy.withIndex()) {
                val bName = branchObj.name
                val bStart = ProgressMath.fractionPercent(bIdx, branchesToCopy.size.coerceAtLeast(1), 22, 92)
                val bEnd = ProgressMath.fractionPercent(bIdx + 1, branchesToCopy.size.coerceAtLeast(1), 22, 95)
                val bMsg = "Menyalin branch ${bIdx + 1}/${branchesToCopy.size}: $bName..."
                onProgress(bMsg)
                onProgressPercent(bMsg, bStart)
                val srcCommit = api.getCommit(authHeader, srcOwner, srcRepo, branchObj.commit.sha)
                val srcTree = api.getGitTree(authHeader, srcOwner, srcRepo, srcCommit.tree.sha, recursive = 1)
                val blobs = srcTree.tree.filter { it.type == "blob" }

                val destTreeItems = mutableListOf<TreeItem>()
                blobs.forEachIndexed { idx, node ->
                    val cachedSha = blobShaCache[node.sha]
                    val targetBlobSha = if (cachedSha != null) {
                        cachedSha
                    } else {
                        val blobMsg = "[$bName] Menyalin blob ${idx + 1}/${blobs.size}: ${node.path}"
                        val blobPct = ProgressMath.fractionPercent(idx + 1, blobs.size.coerceAtLeast(1), bStart, bEnd - 2)
                        onProgress(blobMsg)
                        onProgressPercent(blobMsg, blobPct)
                        val srcBlobResp = api.getBlob(authHeader, srcOwner, srcRepo, node.sha)
                        if (!srcBlobResp.isSuccessful || srcBlobResp.body() == null) {
                            throw Exception("Gagal membaca blob ${node.path} (HTTP ${srcBlobResp.code()})")
                        }
                        val srcBlobBody = srcBlobResp.body()!!
                        val createdBlob = api.createBlob(
                            auth = authHeader,
                            owner = destOwner,
                            repo = newRepo.name,
                            request = BlobRequest(
                                content = srcBlobBody.content.replace("\n", ""),
                                encoding = srcBlobBody.encoding.ifBlank { "base64" }
                            )
                        )
                        blobShaCache[node.sha] = createdBlob.sha
                        createdBlob.sha
                    }
                    destTreeItems.add(TreeItem(path = node.path, mode = node.mode, type = "blob", sha = targetBlobSha))
                }

                val newTree = api.createTree(
                    auth = authHeader,
                    owner = destOwner,
                    repo = newRepo.name,
                    request = TreeRequest(tree = destTreeItems, baseTree = null)
                )

                val existingDestRef = runCatching { api.getBranchRef(authHeader, destOwner, newRepo.name, bName) }.getOrNull()
                val parentSha = if (existingDestRef != null && existingDestRef.isSuccessful) {
                    existingDestRef.body()?.`object`?.sha
                } else null

                val commit = api.createCommit(
                    auth = authHeader,
                    owner = destOwner,
                    repo = newRepo.name,
                    request = CommitRequest(
                        message = "Duplicate branch '$bName' from $srcOwner/$srcRepo via kruzenlab-uploader",
                        tree = newTree.sha,
                        parents = if (parentSha != null) listOf(parentSha) else null
                    )
                )

                if (parentSha != null) {
                    api.updateRef(authHeader, destOwner, newRepo.name, bName, RefRequest(sha = commit.sha))
                } else {
                    api.createRef(authHeader, destOwner, newRepo.name, RefRequest(ref = "refs/heads/$bName", sha = commit.sha))
                }
                copiedBranchNames.add(bName)
            }

            onProgressPercent("Menyelesaikan konfigurasi repo...", 97)
            if (srcInfo.defaultBranch.isNotBlank() && srcInfo.defaultBranch != newRepo.defaultBranch && copiedBranchNames.contains(srcInfo.defaultBranch)) {
                setDefaultBranch(destOwner, newRepo.name, srcInfo.defaultBranch)
            }

            dbHelper.saveRepoUpstream(
                RepoUpstreamEntity(
                    repoFullName = newRepo.fullName,
                    upstreamFullName = "$srcOwner/$srcRepo",
                    copiedBranches = copiedBranchNames.joinToString(",").ifBlank { srcInfo.defaultBranch },
                    lastSyncedAt = System.currentTimeMillis()
                )
            )
            NotificationHelper.notifyActivity(
                context,
                title = "Repositori Berhasil Digandakan",
                message = "$srcOwner/$srcRepo -> ${newRepo.fullName} (${copiedBranchNames.size} branch)",
                targetRoute = "dashboard"
            )
            onProgressPercent("Duplikasi selesai!", 100)
            Result.success(newRepo)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun checkUpstreamDiff(
        targetOwner: String,
        targetRepo: String,
        targetBranch: String,
        upstreamOwner: String,
        upstreamRepo: String,
        upstreamBranch: String
    ): Result<UpstreamDiffResult> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val upstreamFull = "$upstreamOwner/$upstreamRepo"
        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            return@withContext Result.success(
                UpstreamDiffResult(
                    upstreamFullName = upstreamFull,
                    targetBranch = targetBranch,
                    behindBy = 2,
                    aheadBy = 0,
                    status = "behind",
                    summaryMessage = "Terdapat 2 perubahan file terbaru di upstream $upstreamFull ($upstreamBranch)."
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            val upRef = api.getBranchRef(authHeader, upstreamOwner, upstreamRepo, upstreamBranch)
            if (!upRef.isSuccessful || upRef.body() == null) {
                return@withContext Result.failure(Exception("Branch $upstreamBranch tidak ditemukan di upstream $upstreamFull"))
            }
            val upCommit = api.getCommit(authHeader, upstreamOwner, upstreamRepo, upRef.body()!!.`object`.sha)
            val upTree = api.getGitTree(authHeader, upstreamOwner, upstreamRepo, upCommit.tree.sha, recursive = 1)
                .tree.filter { it.type == "blob" }.associate { it.path to it.sha }

            val dstRef = api.getBranchRef(authHeader, targetOwner, targetRepo, targetBranch)
            if (!dstRef.isSuccessful || dstRef.body() == null) {
                return@withContext Result.success(
                    UpstreamDiffResult(
                        upstreamFullName = upstreamFull,
                        targetBranch = targetBranch,
                        behindBy = upTree.size,
                        aheadBy = 0,
                        status = "behind",
                        summaryMessage = "Branch $targetBranch belum ada di repo Anda (${upTree.size} file siap disinkronkan)."
                    )
                )
            }
            val dstCommit = api.getCommit(authHeader, targetOwner, targetRepo, dstRef.body()!!.`object`.sha)
            val dstTree = api.getGitTree(authHeader, targetOwner, targetRepo, dstCommit.tree.sha, recursive = 1)
                .tree.filter { it.type == "blob" }.associate { it.path to it.sha }

            val changedOrNewInUpstream = upTree.count { (path, sha) -> dstTree[path] != sha }
            val extraInLocal = dstTree.keys.count { !upTree.containsKey(it) }

            val status = when {
                changedOrNewInUpstream == 0 && extraInLocal == 0 -> "identical"
                changedOrNewInUpstream > 0 && extraInLocal > 0 -> "diverged"
                changedOrNewInUpstream > 0 -> "behind"
                else -> "ahead"
            }
            val msg = when (status) {
                "identical" -> "Sudah sinkron penuh dengan $upstreamFull@$upstreamBranch."
                else -> "$changedOrNewInUpstream berkas berbeda/baru di upstream, $extraInLocal berkas lokal tambahan."
            }
            Result.success(
                UpstreamDiffResult(
                    upstreamFullName = upstreamFull,
                    targetBranch = targetBranch,
                    behindBy = changedOrNewInUpstream,
                    aheadBy = extraInLocal,
                    status = status,
                    summaryMessage = msg
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun syncFromUpstream(
        targetOwner: String,
        targetRepo: String,
        targetBranch: String,
        upstreamOwner: String,
        upstreamRepo: String,
        upstreamBranch: String,
        onProgress: (String) -> Unit = {},
        onProgressPercent: (String, Int) -> Unit = { _, _ -> }
    ): Result<CommitResult> = withContext(Dispatchers.IO) {
        val currentToken = _token.value
        val upstreamFull = "$upstreamOwner/$upstreamRepo"
        val targetFull = "$targetOwner/$targetRepo"

        if (_isDemoMode.value || currentToken.isNullOrBlank()) {
            val m = "Menyinkronkan pembaruan dari $upstreamFull@$upstreamBranch..."
            onProgress(m)
            onProgressPercent(m, 60)
            dbHelper.saveRepoUpstream(
                RepoUpstreamEntity(
                    repoFullName = targetFull,
                    upstreamFullName = upstreamFull,
                    copiedBranches = targetBranch,
                    lastSyncedAt = System.currentTimeMillis()
                )
            )
            dbHelper.addInMemoryLog("POST", "/repos/$targetFull/upstream-sync (demo)", 200, 35, "Synced from $upstreamFull")
            onProgressPercent("Sinkronisasi selesai!", 100)
            return@withContext Result.success(
                CommitResult(
                    success = true,
                    commitSha = "sync" + (1000..9999).random(),
                    fullName = targetFull,
                    fileCount = 2
                )
            )
        }

        try {
            val authHeader = "Bearer $currentToken"
            val m1 = "Membaca tree terbaru dari $upstreamFull ($upstreamBranch)..."
            onProgress(m1)
            onProgressPercent(m1, 12)
            val upRef = api.getBranchRef(authHeader, upstreamOwner, upstreamRepo, upstreamBranch)
            if (!upRef.isSuccessful || upRef.body() == null) {
                return@withContext Result.failure(Exception("Branch upstream $upstreamBranch tidak ditemukan"))
            }
            val upCommit = api.getCommit(authHeader, upstreamOwner, upstreamRepo, upRef.body()!!.`object`.sha)
            val upBlobs = api.getGitTree(authHeader, upstreamOwner, upstreamRepo, upCommit.tree.sha, recursive = 1)
                .tree.filter { it.type == "blob" }

            onProgressPercent("Membandingkan tree lokal...", 26)
            val dstRef = api.getBranchRef(authHeader, targetOwner, targetRepo, targetBranch)
            val dstParentSha = if (dstRef.isSuccessful) dstRef.body()?.`object`?.sha else null
            val dstExistingTree = if (!dstParentSha.isNullOrBlank()) {
                val c = api.getCommit(authHeader, targetOwner, targetRepo, dstParentSha)
                api.getGitTree(authHeader, targetOwner, targetRepo, c.tree.sha, recursive = 1)
                    .tree.filter { it.type == "blob" }.associateBy { it.path }
            } else emptyMap()

            val changedOrNew = upBlobs.filter { upNode ->
                dstExistingTree[upNode.path]?.sha != upNode.sha
            }

            if (changedOrNew.isEmpty()) {
                dbHelper.markUpstreamSynced(targetFull)
                onProgressPercent("Sudah sinkron penuh!", 100)
                return@withContext Result.success(
                    CommitResult(success = true, commitSha = dstParentSha, fullName = targetFull, fileCount = 0)
                )
            }

            val updatedTreeItems = mutableListOf<TreeItem>()
            changedOrNew.forEachIndexed { idx, node ->
                val msg = "Sinkronisasi ${idx + 1}/${changedOrNew.size}: ${node.path}"
                val pct = ProgressMath.fractionPercent(idx + 1, changedOrNew.size, 30, 88)
                onProgress(msg)
                onProgressPercent(msg, pct)
                val blobResp = api.getBlob(authHeader, upstreamOwner, upstreamRepo, node.sha)
                if (!blobResp.isSuccessful || blobResp.body() == null) {
                    throw Exception("Gagal membaca blob upstream ${node.path}")
                }
                val b = blobResp.body()!!
                val newBlob = api.createBlob(
                    auth = authHeader,
                    owner = targetOwner,
                    repo = targetRepo,
                    request = BlobRequest(content = b.content.replace("\n", ""), encoding = b.encoding.ifBlank { "base64" })
                )
                updatedTreeItems.add(TreeItem(path = node.path, mode = node.mode, type = "blob", sha = newBlob.sha))
            }

            val commitMsg = "Membuat commit sinkronisasi upstream..."
            onProgress(commitMsg)
            onProgressPercent(commitMsg, 94)
            val baseTreeSha = if (!dstParentSha.isNullOrBlank()) {
                api.getCommit(authHeader, targetOwner, targetRepo, dstParentSha).tree.sha
            } else null

            val newTree = api.createTree(
                auth = authHeader,
                owner = targetOwner,
                repo = targetRepo,
                request = TreeRequest(tree = updatedTreeItems, baseTree = baseTreeSha)
            )
            val commit = api.createCommit(
                auth = authHeader,
                owner = targetOwner,
                repo = targetRepo,
                request = CommitRequest(
                    message = "sync: pull ${changedOrNew.size} updates from $upstreamFull@$upstreamBranch",
                    tree = newTree.sha,
                    parents = if (dstParentSha != null) listOf(dstParentSha) else null
                )
            )
            if (dstParentSha != null) {
                api.updateRef(authHeader, targetOwner, targetRepo, targetBranch, RefRequest(sha = commit.sha))
            } else {
                api.createRef(authHeader, targetOwner, targetRepo, RefRequest(ref = "refs/heads/$targetBranch", sha = commit.sha))
            }

            dbHelper.saveRepoUpstream(
                RepoUpstreamEntity(
                    repoFullName = targetFull,
                    upstreamFullName = upstreamFull,
                    copiedBranches = targetBranch,
                    lastSyncedAt = System.currentTimeMillis()
                )
            )
            dbHelper.recordCommit(
                CommitRecord(
                    repoName = targetRepo,
                    owner = targetOwner,
                    commitSha = commit.sha,
                    branch = targetBranch,
                    fileCount = changedOrNew.size,
                    commitMessage = "Upstream Sync from $upstreamFull",
                    htmlUrl = commit.htmlUrl ?: "https://github.com/$targetFull/commit/${commit.sha}"
                )
            )
            onProgressPercent("Sinkronisasi selesai!", 100)
            Result.success(
                CommitResult(
                    success = true,
                    commitSha = commit.sha,
                    htmlUrl = commit.htmlUrl,
                    fullName = targetFull,
                    fileCount = changedOrNew.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
