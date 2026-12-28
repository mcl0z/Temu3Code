package com.tajchert.trefoil.core.model

enum class StorageRetentionRule(val wire: String, val minimum: Int = 1) {
    Logs("logsAfterDays"),
    BrowserArtifacts("browserArtifactsAfterDays"),
    InactiveWorktrees("worktreeAfterDays"),
    SettledWorktrees("worktreeSettledAfterDays", 0);

    val range get() = minimum..3650
}

enum class WorktreeCleanupTrigger(val wire: String) {
    ThreadDeleted("worktreeOnDelete"),
    PullRequestMerged("worktreeOnMerge"),
    Unchanged("worktreeUnchanged"),
}

enum class WorktreeKeepWhen(val wire: String) {
    AnyLocalFiles("any-local-files"),
    UncommittedChanges("uncommitted-changes"),
    TrackedChanges("tracked-changes"),
}

/** An absent key is unsupported, while an explicit null age means the rule is off. */
data class StorageCleanupPolicy(
    val days: Map<StorageRetentionRule, Int?> = emptyMap(),
    val triggers: Map<WorktreeCleanupTrigger, Boolean> = emptyMap(),
    val keepWhen: WorktreeKeepWhen? = null,
) {
    fun retentionPatch(rule: StorageRetentionRule, value: Int?): Map<String, Any?> {
        require(rule in days && (value == null || value in rule.range))
        return mapOf("storageCleanup" to mapOf(rule.wire to value))
    }

    fun triggerPatch(trigger: WorktreeCleanupTrigger, value: Boolean): Map<String, Any?> {
        require(trigger in triggers)
        return mapOf("storageCleanup" to mapOf(trigger.wire to value))
    }

    fun protectionPatch(value: WorktreeKeepWhen): Map<String, Any?> {
        require(keepWhen != null)
        return mapOf("storageCleanup" to mapOf("worktreeKeepWhen" to value.wire))
    }
}
