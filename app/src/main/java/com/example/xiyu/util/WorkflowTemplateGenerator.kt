package com.example.xiyu.util

import com.example.xiyu.data.model.WorkflowTemplateOptions

object WorkflowTemplateGenerator {

    fun generateAndroidBuildWorkflow(branchName: String = "main"): String {
        return generateAndroidBuildWorkflow(WorkflowTemplateOptions(branchName = branchName))
    }

    fun generateAndroidBuildWorkflow(options: WorkflowTemplateOptions): String {
        val targetBranch = options.branchName.trim().ifBlank { "main" }
        val javaVer = if (options.javaVersion.trim() == "17") "17" else "21"
        val buildTask = if (options.buildTask.trim() == "assembleRelease") "assembleRelease" else "assembleDebug"
        val buildLabel = if (buildTask == "assembleRelease") "Release" else "Debug"
        val onBlock = buildOnBlock(options.copy(branchName = targetBranch))

        return """
name: Android CI Build & Log Monitor

$onBlock

jobs:
  build:
    name: Build $buildLabel APK & Capture Gradle Logs
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK $javaVer
        uses: actions/setup-java@v4
        with:
          java-version: '$javaVer'
          distribution: 'temurin'

      - name: Setup Gradle cache
        uses: gradle/actions/setup-gradle@v4

      - name: Grant execute permission for gradlew
        run: chmod +x gradlew || true

      - name: Build $buildLabel APK (with gradle-build.log)
        run: |
          set -o pipefail
          ./gradlew $buildTask --stacktrace 2>&1 | tee gradle-build.log

      - name: Upload APK & Error Logs (Always)
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: kruzenlab-build-output
          path: |
            app/build/outputs/apk/**/*.apk
            gradle-build.log
          if-no-files-found: warn
          retention-days: 14
        """.trimIndent() + "\n"
    }

    fun normalizeWorkflowPath(rawInput: String): String {
        var clean = rawInput.trim().replace("\\", "/").removePrefix("/")
        if (clean.isBlank()) clean = "build.yml"
        if (!clean.endsWith(".yml", ignoreCase = true) && !clean.endsWith(".yaml", ignoreCase = true)) {
            clean = "$clean.yml"
        }
        return if (clean.startsWith(".github/workflows/")) {
            clean
        } else {
            ".github/workflows/${clean.substringAfterLast('/')}"
        }
    }

    fun buildOnBlock(options: WorkflowTemplateOptions): String {
        val branch = options.branchName.trim().ifBlank { "main" }
        val cron = options.scheduleCron.trim().ifBlank { "0 0 * * *" }
        val lines = mutableListOf("on:")
        var hasAny = false

        if (options.enablePush) {
            lines.add("  push:")
            lines.add("    branches: [ $branch ]")
            hasAny = true
        }
        if (options.enablePullRequest) {
            lines.add("  pull_request:")
            lines.add("    branches: [ $branch ]")
            hasAny = true
        }
        if (options.enableWorkflowDispatch || !hasAny) {
            lines.add("  workflow_dispatch:")
        }
        if (options.enableSchedule) {
            lines.add("  schedule:")
            lines.add("    - cron: '$cron'")
        }
        return lines.joinToString("\n")
    }

    /**
     * Surgically updates only the changed blocks (`on:`, `java-version`, and `./gradlew assemble...`)
     * inside an existing/manually-edited YAML without wiping custom steps, env vars, or comments.
     */
    fun smartPatchYaml(
        currentYaml: String,
        oldOptions: WorkflowTemplateOptions,
        newOptions: WorkflowTemplateOptions
    ): String {
        if (currentYaml.isBlank()) {
            return generateAndroidBuildWorkflow(newOptions)
        }

        var updated = currentYaml
        val normalizedBranch = newOptions.branchName.trim().ifBlank { "main" }
        val normalizedOldBranch = oldOptions.branchName.trim().ifBlank { "main" }

        val triggersChanged = oldOptions.enablePush != newOptions.enablePush ||
            oldOptions.enablePullRequest != newOptions.enablePullRequest ||
            oldOptions.enableWorkflowDispatch != newOptions.enableWorkflowDispatch ||
            oldOptions.enableSchedule != newOptions.enableSchedule ||
            normalizedOldBranch != normalizedBranch

        if (triggersChanged) {
            updated = replaceOnBlockInYaml(updated, buildOnBlock(newOptions))
        }

        if (oldOptions.javaVersion != newOptions.javaVersion) {
            val javaVer = if (newOptions.javaVersion.trim() == "17") "17" else "21"
            val javaVerRegex = Regex("""(java-version\s*:\s*['"]?)\d+(['"]?)""")
            updated = if (javaVerRegex.containsMatchIn(updated)) {
                javaVerRegex.replace(updated) { m -> "${m.groupValues[1]}$javaVer${m.groupValues[2]}" }
            } else {
                updated
            }
            updated = updated.replace(Regex("""Set up JDK (17|21)\b"""), "Set up JDK $javaVer")
        }

        if (oldOptions.buildTask != newOptions.buildTask) {
            val buildTask = if (newOptions.buildTask.trim() == "assembleRelease") "assembleRelease" else "assembleDebug"
            val buildLabel = if (buildTask == "assembleRelease") "Release" else "Debug"
            val taskRegex = Regex("""\b(assembleDebug|assembleRelease)\b""")
            updated = if (taskRegex.containsMatchIn(updated)) {
                taskRegex.replace(updated, buildTask)
            } else {
                updated
            }
            updated = updated.replace(Regex("""Build (Debug|Release) APK"""), "Build $buildLabel APK")
        }

        return updated
    }

    /**
     * Guarantees `workflow_dispatch:` exists inside the `on:` block before Commit & Run.
     * Returns Pair(patchedYaml, wasInjected).
     */
    fun ensureWorkflowDispatchInYaml(yaml: String): Pair<String, Boolean> {
        if (yaml.isBlank()) {
            val generated = generateAndroidBuildWorkflow(WorkflowTemplateOptions(enableWorkflowDispatch = true))
            return generated to true
        }

        val lines = yaml.split("\n").toMutableList()
        val onRange = findOnBlockLineRange(lines)

        if (onRange == null) {
            // No `on:` block at all — insert right before `jobs:` or at top
            val jobsIdx = lines.indexOfFirst { it.trimStart() == it && it.trim().startsWith("jobs:") }
            val insertAt = if (jobsIdx >= 0) jobsIdx else 0
            lines.add(insertAt, "on:")
            lines.add(insertAt + 1, "  workflow_dispatch:")
            if (insertAt + 2 < lines.size && lines[insertAt + 2].isNotBlank()) {
                lines.add(insertAt + 2, "")
            }
            return lines.joinToString("\n") to true
        }

        val (startIdx, endExclusive) = onRange
        val blockLines = lines.subList(startIdx, endExclusive)

        val alreadyHasDispatch = blockLines.any { line ->
            val noComment = line.substringBefore('#').trim()
            noComment.startsWith("workflow_dispatch") ||
                Regex("""\[\s*[^\]]*\bworkflow_dispatch\b""").containsMatchIn(noComment)
        }
        if (alreadyHasDispatch) {
            return yaml to false
        }

        val firstLine = lines[startIdx]
        val afterColon = firstLine.substringAfter(':').substringBefore('#').trim()
        if (afterColon.isNotEmpty()) {
            // Single-line syntax like `on: push` or `on: [push, pull_request]`
            val existingTriggers = if (afterColon.startsWith("[") && afterColon.endsWith("]")) {
                afterColon.removePrefix("[").removeSuffix("]")
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            } else {
                listOf(afterColon)
            }
            val expanded = mutableListOf("on:")
            existingTriggers.forEach { trig ->
                expanded.add("  $trig:")
            }
            expanded.add("  workflow_dispatch:")
            lines.removeAt(startIdx)
            lines.addAll(startIdx, expanded)
            return lines.joinToString("\n") to true
        }

        // Multi-line `on:` block: insert before trailing blank lines inside block
        var insertIdx = endExclusive
        while (insertIdx > startIdx + 1 && lines[insertIdx - 1].isBlank()) {
            insertIdx--
        }
        lines.add(insertIdx, "  workflow_dispatch:")
        return lines.joinToString("\n") to true
    }

    /**
     * Parses quick options from an existing YAML string so UI chips mirror the loaded workflow.
     */
    fun parseOptionsFromYaml(yaml: String, fallbackBranch: String): WorkflowTemplateOptions {
        val lines = yaml.split("\n")
        val onRange = findOnBlockLineRange(lines)
        val onText = if (onRange != null) {
            lines.subList(onRange.first, onRange.second)
                .joinToString("\n") { it.substringBefore('#') }
        } else ""

        val hasPush = Regex("""\bpush\b""").containsMatchIn(onText)
        val hasPr = Regex("""\bpull_request\b""").containsMatchIn(onText)
        val hasDispatch = Regex("""\bworkflow_dispatch\b""").containsMatchIn(onText)
        val hasSchedule = Regex("""\bschedule\b""").containsMatchIn(onText)

        val branchMatch = Regex("""branches\s*:\s*\[\s*([^\],\n]+)""").find(onText)
            ?: Regex("""branches\s*:\s*\n\s*-\s*([^\s#\n]+)""").find(onText)
        val detectedBranch = branchMatch?.groupValues?.getOrNull(1)
            ?.trim()?.trim('\'', '"')
            ?.takeIf { it.isNotBlank() }
            ?: fallbackBranch.ifBlank { "main" }

        val cronMatch = Regex("""cron\s*:\s*['"]([^'"]+)['"]""").find(onText)
        val detectedCron = cronMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: "0 0 * * *"

        val javaMatch = Regex("""java-version\s*:\s*['"]?(\d+)['"]?""").find(yaml)
        val detectedJava = if (javaMatch?.groupValues?.getOrNull(1) == "17") "17" else "21"

        val detectedBuild = if (Regex("""\bassembleRelease\b""").containsMatchIn(yaml)) {
            "assembleRelease"
        } else {
            "assembleDebug"
        }

        return WorkflowTemplateOptions(
            branchName = detectedBranch,
            enablePush = hasPush,
            enablePullRequest = hasPr,
            enableWorkflowDispatch = hasDispatch,
            enableSchedule = hasSchedule,
            scheduleCron = detectedCron,
            buildTask = detectedBuild,
            javaVersion = detectedJava
        )
    }

    private fun replaceOnBlockInYaml(yaml: String, newOnBlock: String): String {
        val lines = yaml.split("\n").toMutableList()
        val onRange = findOnBlockLineRange(lines)
        val newLines = newOnBlock.split("\n")

        if (onRange == null) {
            val jobsIdx = lines.indexOfFirst { it.trimStart() == it && it.trim().startsWith("jobs:") }
            val insertAt = if (jobsIdx >= 0) jobsIdx else 0
            lines.addAll(insertAt, newLines + "")
            return lines.joinToString("\n")
        }

        val (startIdx, endExclusive) = onRange
        val hadTrailingBlank = endExclusive > startIdx && lines[endExclusive - 1].isBlank()
        for (i in (endExclusive - 1) downTo startIdx) {
            lines.removeAt(i)
        }
        val replacement = if (hadTrailingBlank) newLines + "" else newLines
        lines.addAll(startIdx, replacement)
        return lines.joinToString("\n")
    }

    private fun findOnBlockLineRange(lines: List<String>): Pair<Int, Int>? {
        val onHeaderRegex = Regex("""^['"]?on['"]?\s*:.*$""")
        val startIdx = lines.indexOfFirst { line ->
            val noComment = line.substringBefore('#')
            !line.startsWith(" ") && !line.startsWith("\t") && onHeaderRegex.matches(noComment.trimEnd())
        }
        if (startIdx < 0) return null

        val afterColon = lines[startIdx].substringAfter(':').substringBefore('#').trim()
        if (afterColon.isNotEmpty()) {
            return startIdx to (startIdx + 1)
        }

        var endIdx = startIdx + 1
        while (endIdx < lines.size) {
            val line = lines[endIdx]
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("\t") && !line.trimStart().startsWith("#")) {
                break
            }
            endIdx++
        }
        return startIdx to endIdx
    }
}
