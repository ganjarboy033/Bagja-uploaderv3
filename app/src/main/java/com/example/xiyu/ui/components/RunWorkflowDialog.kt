package com.example.xiyu.ui.components

import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.xiyu.data.model.GitHubRepo
import com.example.xiyu.data.model.RepoContentItem
import com.example.xiyu.data.model.WorkflowTemplateOptions
import com.example.xiyu.ui.theme.LocalKruzenPalette
import com.example.xiyu.ui.theme.LocalKruzenUiTokens
import com.example.xiyu.util.WorkflowTemplateGenerator
import com.example.xiyu.viewmodel.AppStateViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RunWorkflowDialog(
    appViewModel: AppStateViewModel,
    repo: GitHubRepo,
    initialBranch: String = repo.defaultBranch,
    preselectedWorkflowPath: String? = null,
    onDismiss: () -> Unit,
    onWorkflowDispatched: (workflowName: String, branch: String) -> Unit = { _, _ -> }
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val toastController = LocalToastController.current
    val repository = appViewModel.repository
    val scope = rememberCoroutineScope()
    val owner = remember(repo.fullName) { repo.fullName.substringBefore('/') }

    var selectedBranch by remember(repo.fullName, initialBranch) {
        mutableStateOf(initialBranch.ifBlank { repo.defaultBranch.ifBlank { "main" } })
    }
    var branchNames by remember(repo.fullName) {
        mutableStateOf(listOf(selectedBranch))
    }
    var workflowFiles by remember(repo.fullName) { mutableStateOf<List<RepoContentItem>>(emptyList()) }
    var selectedWorkflow by remember(repo.fullName, preselectedWorkflowPath) {
        mutableStateOf<RepoContentItem?>(
            preselectedWorkflowPath?.let { path ->
                RepoContentItem(
                    name = path.substringAfterLast('/'),
                    path = path,
                    sha = "",
                    size = 0L,
                    type = "file"
                )
            }
        )
    }

    var isLoadingList by remember { mutableStateOf(true) }
    var isLoadingYaml by remember { mutableStateOf(false) }
    var isExecuting by remember { mutableStateOf(false) }

    var loadedYaml by remember { mutableStateOf("") }
    var editedYaml by remember { mutableStateOf("") }
    var remoteSha by remember { mutableStateOf<String?>(null) }
    var hasDispatchTrigger by remember { mutableStateOf(true) }
    var showManualEditor by remember { mutableStateOf(false) }
    var commitMessage by remember { mutableStateOf("ci: enable workflow_dispatch and update workflow") }

    fun loadWorkflowContent(item: RepoContentItem?, branch: String) {
        if (item == null) {
            loadedYaml = ""
            editedYaml = ""
            remoteSha = null
            hasDispatchTrigger = true
            return
        }
        scope.launch {
            isLoadingYaml = true
            repository.getSingleFileContent(owner, repo.name, item.path, branch).fold(
                onSuccess = { fullItem ->
                    val rawBytes = if (!fullItem.content.isNullOrBlank()) {
                        runCatching {
                            Base64.decode(fullItem.content.replace("\n", ""), Base64.DEFAULT)
                        }.getOrDefault(fullItem.content.toByteArray(Charsets.UTF_8))
                    } else ByteArray(0)
                    val text = rawBytes.toString(Charsets.UTF_8)
                    val (_, wasMissing) = WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(text)
                    loadedYaml = text
                    editedYaml = text
                    remoteSha = fullItem.sha.ifBlank { item.sha.ifBlank { null } }
                    hasDispatchTrigger = !wasMissing
                    isLoadingYaml = false
                },
                onFailure = {
                    loadedYaml = ""
                    editedYaml = ""
                    remoteSha = item.sha.ifBlank { null }
                    hasDispatchTrigger = true // fallback: allow dispatch attempt via Actions API
                    isLoadingYaml = false
                }
            )
        }
    }

    fun scanWorkflowsAndBranches(branch: String) {
        scope.launch {
            isLoadingList = true
            val branchesRes = repository.getBranches(owner, repo.name)
            val bList = branchesRes.getOrNull()?.map { it.name }?.toMutableList() ?: mutableListOf()
            if (!bList.contains(branch)) bList.add(0, branch)
            branchNames = bList.distinct()

            repository.getRepoWorkflowFiles(owner, repo.name, branch).fold(
                onSuccess = { files ->
                    val merged = files.toMutableList()
                    if (!preselectedWorkflowPath.isNullOrBlank() &&
                        merged.none { it.path.equals(preselectedWorkflowPath, ignoreCase = true) }
                    ) {
                        merged.add(
                            0,
                            RepoContentItem(
                                name = preselectedWorkflowPath.substringAfterLast('/'),
                                path = preselectedWorkflowPath,
                                sha = "",
                                size = 0L,
                                type = "file"
                            )
                        )
                    }
                    workflowFiles = merged
                    val target = selectedWorkflow?.let { sel ->
                        merged.find { it.path.equals(sel.path, ignoreCase = true) }
                    } ?: preselectedWorkflowPath?.let { p ->
                        merged.find { it.path.equals(p, ignoreCase = true) }
                    } ?: merged.find { it.name.equals("build.yml", ignoreCase = true) }
                        ?: merged.firstOrNull()
                    selectedWorkflow = target
                    isLoadingList = false
                    loadWorkflowContent(target, branch)
                },
                onFailure = {
                    workflowFiles = emptyList()
                    isLoadingList = false
                }
            )
        }
    }

    LaunchedEffect(repo.fullName) {
        scanWorkflowsAndBranches(selectedBranch)
    }

    val currentEditorHasDispatch = remember(editedYaml) {
        if (editedYaml.isBlank()) hasDispatchTrigger
        else !WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(editedYaml).second
    }
    val hasManualEdits = remember(loadedYaml, editedYaml) {
        loadedYaml.isNotBlank() && editedYaml != loadedYaml
    }

    Dialog(
        onDismissRequest = { if (!isExecuting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .testTag("run_workflow_dialog"),
            shape = RoundedCornerShape(tokens.cardCornerRadius + 4.dp),
            color = palette.cream,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "JALANKAN GITHUB ACTIONS",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.rose,
                            letterSpacing = 1.1.sp
                        )
                        Text(
                            text = "Run Workflow (${repo.name})",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.dark
                        )
                        ThinHighlightText(
                            text = "Menjalankan build pada commit terbaru di branch target.",
                            color = palette.textMuted
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { scanWorkflowsAndBranches(selectedBranch) },
                            enabled = !isLoadingList && !isExecuting
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Scan Ulang Workflow", tint = palette.rose)
                        }
                        IconButton(
                            onClick = { if (!isExecuting) onDismiss() },
                            enabled = !isExecuting
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Tutup", tint = palette.dark)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Branch Selector
                    SearchableDropdownField(
                        title = "Target Branch",
                        items = branchNames,
                        selectedItem = selectedBranch,
                        selectedDisplayText = "Branch: $selectedBranch",
                        itemLabel = { it },
                        itemBadge = { if (it == repo.defaultBranch) "default" else null },
                        leadingIcon = Icons.Default.AltRoute,
                        searchPlaceholder = "🔍 Cari branch...",
                        onSelect = { b ->
                            selectedBranch = b
                            scanWorkflowsAndBranches(b)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTagName = "run_wf_branch_dropdown"
                    )

                    if (isLoadingList) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(color = palette.rose, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Memindai .github/workflows...", fontSize = 12.sp, color = palette.dark)
                            }
                        }
                    } else if (workflowFiles.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(tokens.cardCornerRadius),
                            color = palette.cardBg,
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(34.dp))
                                Text(
                                    text = "Belum ada file workflow (.yml/.yaml) di branch $selectedBranch",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = palette.dark
                                )
                                ThinHighlightText(
                                    text = "Anda dapat membuat .github/workflows/build.yml otomatis dan langsung menjalankannya.",
                                    color = palette.textMuted
                                )
                                Button(
                                    onClick = {
                                        isExecuting = true
                                        val generated = WorkflowTemplateGenerator.generateAndroidBuildWorkflow(
                                            WorkflowTemplateOptions(branchName = selectedBranch, enableWorkflowDispatch = true)
                                        )
                                        val encoded = Base64.encodeToString(generated.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                                        scope.launch {
                                            repository.createOrUpdateFile(
                                                owner = owner,
                                                repo = repo.name,
                                                path = ".github/workflows/build.yml",
                                                contentBase64 = encoded,
                                                commitMessage = "ci: add .github/workflows/build.yml",
                                                branch = selectedBranch
                                            ).fold(
                                                onSuccess = {
                                                    delay(900)
                                                    appViewModel.triggerWorkflowDispatchAndRefresh(
                                                        owner = owner,
                                                        repoName = repo.name,
                                                        workflowFileNameOrPath = "build.yml",
                                                        branch = selectedBranch,
                                                        onError = { err ->
                                                            isExecuting = false
                                                            toastController.showError(err)
                                                        },
                                                        onSuccess = {
                                                            isExecuting = false
                                                            toastController.showSuccess("build.yml dibuat & dijalankan pada branch $selectedBranch!")
                                                            onWorkflowDispatched("build.yml", selectedBranch)
                                                            onDismiss()
                                                        }
                                                    )
                                                },
                                                onFailure = { err ->
                                                    isExecuting = false
                                                    toastController.showError("Gagal membuat build.yml: ${err.localizedMessage}")
                                                }
                                            )
                                        }
                                    },
                                    enabled = !isExecuting,
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                                    shape = RoundedCornerShape(tokens.smallCornerRadius)
                                ) {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat & Run build.yml", fontSize = 12.sp)
                                }
                            }
                        }
                    } else {
                        // Workflow file selector
                        SearchableDropdownField(
                            title = "Pilih Berkas Workflow (.yml / .yaml)",
                            items = workflowFiles,
                            selectedItem = selectedWorkflow,
                            selectedDisplayText = selectedWorkflow?.path ?: "Pilih file workflow...",
                            itemLabel = { it.name },
                            itemSubtitle = { it.path },
                            leadingIcon = Icons.Default.PlayCircle,
                            searchPlaceholder = "🔍 Cari build.yml atau nama workflow lain...",
                            onSelect = { wf ->
                                selectedWorkflow = wf
                                loadWorkflowContent(wf, selectedBranch)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTagName = "run_wf_file_dropdown"
                        )

                        // Status of workflow_dispatch
                        if (isLoadingYaml) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(color = palette.rose, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                ThinHighlightText("Memeriksa pemicu workflow_dispatch pada ${selectedWorkflow?.name}...")
                            }
                        } else if (selectedWorkflow != null) {
                            if (currentEditorHasDispatch) {
                                Surface(
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    color = Color(0xFF16A34A).copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, Color(0xFF16A34A).copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(18.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Siap Dijalankan (workflow_dispatch aktif)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.dark)
                                            ThinHighlightText("Menekan Run akan memicu build terbaru di branch $selectedBranch.")
                                        }
                                        TextButton(
                                            onClick = { showManualEditor = !showManualEditor },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(if (showManualEditor) "Tutup YAML" else "Edit YAML", fontSize = 11.sp, color = palette.rose)
                                        }
                                    }
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    color = Color(0xFFF59E0B).copy(alpha = 0.15f),
                                    border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
                                            Text(
                                                text = "Belum memiliki pemicu workflow_dispatch:",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = palette.dark
                                            )
                                        }
                                        ThinHighlightText(
                                            text = "Agar berkas ${selectedWorkflow?.name} bisa dijalankan langsung dari aplikasi (dengan commit terbaru), tambahkan `workflow_dispatch:` otomatis atau edit kode YAML secara manual.",
                                            color = palette.dark
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    val (patched, _) = WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(editedYaml)
                                                    editedYaml = patched
                                                    showManualEditor = true
                                                    toastController.showSuccess("workflow_dispatch: ditambahkan ke editor!")
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(34.dp)
                                                    .testTag("run_wf_auto_inject_preview_btn")
                                            ) {
                                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = palette.rose, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Sisipkan ke YAML", fontSize = 10.5.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                            }
                                            OutlinedButton(
                                                onClick = { showManualEditor = !showManualEditor },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(34.dp)
                                                    .testTag("run_wf_manual_edit_toggle_btn")
                                            ) {
                                                Icon(Icons.Default.Code, contentDescription = null, tint = palette.dark, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(if (showManualEditor) "Sembunyikan Editor" else "Edit Kode Manual", fontSize = 10.5.sp, color = palette.dark, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Optional Manual YAML Code Editor
                        if (showManualEditor && selectedWorkflow != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Editor YAML Manual (${selectedWorkflow?.name})",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.dark
                                    )
                                    if (!currentEditorHasDispatch) {
                                        TextButton(
                                            onClick = {
                                                val (patched, _) = WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(editedYaml)
                                                editedYaml = patched
                                                toastController.showSuccess("workflow_dispatch: disisipkan!")
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text("+ workflow_dispatch", fontSize = 10.5.sp, color = palette.rose, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .background(Color(0xFF14181F), RoundedCornerShape(tokens.smallCornerRadius))
                                        .border(1.dp, palette.border, RoundedCornerShape(tokens.smallCornerRadius))
                                        .padding(10.dp)
                                ) {
                                    BasicTextField(
                                        value = editedYaml,
                                        onValueChange = { editedYaml = it },
                                        textStyle = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            color = Color(0xFFF3F4F6)
                                        ),
                                        cursorBrush = SolidColor(palette.accent),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .horizontalScroll(rememberScrollState())
                                            .testTag("run_wf_manual_yaml_editor")
                                    )
                                }

                                OutlinedTextField(
                                    value = commitMessage,
                                    onValueChange = { commitMessage = it },
                                    label = { Text("Pesan Commit Perubahan YAML", fontSize = 11.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Footer Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!isExecuting) onDismiss() },
                        enabled = !isExecuting,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        modifier = Modifier.weight(0.8f).height(44.dp)
                    ) {
                        Text("Batal", fontSize = 12.sp)
                    }

                    if (selectedWorkflow != null) {
                        val wf = selectedWorkflow!!
                        val needsCommit = !hasDispatchTrigger || hasManualEdits
                        val buttonText = when {
                            isExecuting -> "Memproses..."
                            !hasDispatchTrigger && !hasManualEdits -> "Auto-Patch & Run"
                            needsCommit -> "Simpan YAML & Run"
                            else -> "Run Workflow"
                        }
                        Button(
                            onClick = {
                                isExecuting = true
                                scope.launch {
                                    if (needsCommit && editedYaml.isNotBlank()) {
                                        val (finalYaml, injected) = WorkflowTemplateGenerator.ensureWorkflowDispatchInYaml(editedYaml)
                                        val encoded = Base64.encodeToString(finalYaml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                                        val msg = commitMessage.ifBlank { "ci: enable workflow_dispatch on ${wf.name}" }
                                        val commitRes = repository.createOrUpdateFile(
                                            owner = owner,
                                            repo = repo.name,
                                            path = wf.path,
                                            contentBase64 = encoded,
                                            commitMessage = msg,
                                            sha = remoteSha,
                                            branch = selectedBranch
                                        )
                                        if (commitRes.isFailure) {
                                            isExecuting = false
                                            toastController.showError("Gagal commit YAML: ${commitRes.exceptionOrNull()?.localizedMessage}")
                                            return@launch
                                        }
                                        if (injected) {
                                            editedYaml = finalYaml
                                        }
                                        delay(900)
                                    }

                                    appViewModel.triggerWorkflowDispatchAndRefresh(
                                        owner = owner,
                                        repoName = repo.name,
                                        workflowFileNameOrPath = wf.name,
                                        branch = selectedBranch,
                                        onError = { err ->
                                            isExecuting = false
                                            toastController.showError(err)
                                        },
                                        onSuccess = {
                                            isExecuting = false
                                            toastController.showSuccess("Workflow ${wf.name} dijalankan pada branch $selectedBranch!")
                                            onWorkflowDispatched(wf.name, selectedBranch)
                                            onDismiss()
                                        }
                                    )
                                }
                            },
                            enabled = !isExecuting && !isLoadingYaml && !isLoadingList,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.dark, contentColor = palette.cream),
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            modifier = Modifier
                                .weight(1.5f)
                                .height(44.dp)
                                .testTag("confirm_run_workflow_btn")
                        ) {
                            if (isExecuting) {
                                CircularProgressIndicator(color = palette.cream, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(buttonText, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}
