package com.tajchert.trefoil.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * User-configurable quick prompt template, surfaced as composer chips (when input is empty)
 * and as a dedicated "Template" category inside the `/` slash menu.
 */
@Serializable
data class PromptTemplate(
    val id: String,
    val title: String,
    val body: String,
    val sendImmediately: Boolean = false,
    val showInChips: Boolean = true,
    val showInSlash: Boolean = true,
)

private val ProjectVarRegex = Regex("""\{\{\s*project\s*\}\}""", RegexOption.IGNORE_CASE)
private val BranchVarRegex = Regex("""\{\{\s*branch\s*\}\}""", RegexOption.IGNORE_CASE)

/**
 * Expands `{{project}}` and `{{branch}}` placeholders inside [body].
 * Blank/null variables resolve to an empty string so no broken tokens leak into the prompt.
 */
fun renderPromptTemplate(body: String, project: String?, branch: String?): String {
    val safeProject = project?.trim().orEmpty()
    val safeBranch = branch?.trim().orEmpty()
    return body
        .replace(ProjectVarRegex) { safeProject }
        .replace(BranchVarRegex) { safeBranch }
}

/** Built-in starter templates matching the v0.29 composer quick-template design. */
fun defaultPromptTemplates(chinese: Boolean = true): List<PromptTemplate> = if (chinese) {
    listOf(
        PromptTemplate(
            id = "builtin-code-audit",
            title = "代码审计",
            body = "请对当前改动做一次全面的代码审计，重点关注边界条件、并发安全、性能隐患和可维护性，并按严重程度列出问题与修复建议。",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-release-build",
            title = "打 Release 包",
            body = "编译 {{project}} 的 Release 构建产物，确认校验无报错后给出产物路径与构建摘要。",
            sendImmediately = true,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-commit-push",
            title = "提交并推送",
            body = "检查 {{project}}（分支 {{branch}}）的当前改动，整理清晰的 commit message 后提交并推送到远端。",
            sendImmediately = true,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-unit-tests",
            title = "补单元测试",
            body = "为当前改动补充覆盖核心逻辑与边界情况的单元测试，并运行测试确认全部通过。",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-explain-error",
            title = "解释这段报错",
            body = "请结合项目代码解释下面这段报错的根本原因，并给出最小化修复方案：\n",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
    )
} else {
    listOf(
        PromptTemplate(
            id = "builtin-code-audit",
            title = "Code audit",
            body = "Review the current changes for edge cases, concurrency hazards, performance issues, and maintainability. List findings by severity with concrete fixes.",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-release-build",
            title = "Build Release",
            body = "Build the Release artifact for {{project}}, verify it succeeds cleanly, and report the output path.",
            sendImmediately = true,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-commit-push",
            title = "Commit & push",
            body = "Review the current changes in {{project}} (branch {{branch}}), write a clear commit message, commit, and push.",
            sendImmediately = true,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-unit-tests",
            title = "Add unit tests",
            body = "Write unit tests covering the core behavior and edge cases of the current changes, then run them to verify everything passes.",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
        PromptTemplate(
            id = "builtin-explain-error",
            title = "Explain error",
            body = "Explain the root cause of the following error in the context of this codebase and propose a minimal fix:\n",
            sendImmediately = false,
            showInChips = true,
            showInSlash = true,
        ),
    )
}

/** Inserts [template] if its id is new, or replaces the existing item in place. */
fun upsertPromptTemplate(list: List<PromptTemplate>, template: PromptTemplate): List<PromptTemplate> {
    val index = list.indexOfFirst { it.id == template.id }
    return if (index < 0) list + template else list.toMutableList().apply { this[index] = template }
}

/** Removes the template with [id] while preserving order. */
fun deletePromptTemplate(list: List<PromptTemplate>, id: String): List<PromptTemplate> =
    list.filterNot { it.id == id }

/** Moves the template at [fromIndex] to [toIndex]; out-of-range indices are a no-op. */
fun movePromptTemplate(list: List<PromptTemplate>, fromIndex: Int, toIndex: Int): List<PromptTemplate> {
    if (fromIndex == toIndex || fromIndex !in list.indices || toIndex !in list.indices) return list
    val next = list.toMutableList()
    val item = next.removeAt(fromIndex)
    next.add(toIndex, item)
    return next
}

/** Stable JSON serialization for persisting [PromptTemplate] lists on both Android and Desktop. */
object PromptTemplateCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val listSerializer = ListSerializer(PromptTemplate.serializer())

    fun encode(templates: List<PromptTemplate>): String =
        json.encodeToString(listSerializer, templates)

    /** Returns null when [raw] is null, blank, or malformed so callers can fall back cleanly. */
    fun decode(raw: String?): List<PromptTemplate>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(listSerializer, raw)
                .filter { it.id.isNotBlank() && it.title.isNotBlank() }
                .distinctBy { it.id }
        }.getOrNull()
    }
}
