/* Presentation mapping adapted from T3 Code's orchestration V2 contracts (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.protocol.*
import kotlinx.serialization.json.*

private fun JsonObject.optionalText(key: String): String? = string(key).takeIf { it.isNotBlank() }
private fun JsonObject.optionalBoolean(key: String): Boolean? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
private fun JsonObject.ordinal(): Int? = (get("ordinal") as? JsonPrimitive)?.intOrNull

private fun providerAuthLabel(auth: JsonObject?): String? {
    if (auth == null) return null
    val email = auth.optionalText("email")
    val label = auth.optionalText("label")
    val type = auth.optionalText("type")?.let { if (it == "customEndpoint") "Custom API endpoint" else it }
    return email ?: label ?: type
}

internal fun providerInstances(config: JsonObject): List<ProviderInstance> = providerInstances(config.objects("providers"))

internal fun providerInstances(providers: List<JsonObject>): List<ProviderInstance> = providers.map { provider ->
    val instanceId = provider.string("instanceId")
    val driver = provider.string("driver")
    val auth = provider["auth"] as? JsonObject
    val versionAdvisory = provider["versionAdvisory"] as? JsonObject
    val compatibilityAdvisory = provider["compatibilityAdvisory"] as? JsonObject
    val updateState = provider["updateState"] as? JsonObject

    val installed = provider.optionalBoolean("installed")
    val availability = provider.optionalText("availability")
    val versionStatus = versionAdvisory?.optionalText("status")
    val latestVersion = versionAdvisory?.optionalText("latestVersion")
    val advisoryCanUpdate = versionAdvisory?.optionalBoolean("canUpdate") == true
    val canInstallVersion = versionAdvisory?.optionalBoolean("canInstallVersion") == true
    val compatStatus = compatibilityAdvisory?.optionalText("status")
    val latestCompatStatus = compatibilityAdvisory?.optionalText("latestVersionStatus")
    val latestIsIncompatible = latestCompatStatus == "broken" || latestCompatStatus == "unsupported"
    val recommendedVersion = compatibilityAdvisory?.optionalText("recommendedVersion")
    val compatNeedsAction = compatStatus in setOf("graceful", "unsupported", "broken")

    // Align with T3 Code's EnvironmentSections.canUpdateProvider & providerMaintenanceRunner:
    // regular latest updates require installed && available && behind_latest && canUpdate (no targetVersion);
    // targeted version install is only valid when compatibilityAdvisory recommends a version and canInstallVersion is true.
    val isAvailableHost = installed != false && availability != "unavailable"
    val canOneClickLatest =
        isAvailableHost &&
            versionStatus == "behind_latest" &&
            !latestIsIncompatible &&
            advisoryCanUpdate &&
            latestVersion != null
    val recommendedInstallVersion =
        if (isAvailableHost && compatNeedsAction && recommendedVersion != null && canInstallVersion) {
            recommendedVersion
        } else {
            null
        }
    val updateAvailable = canOneClickLatest || recommendedInstallVersion != null
    val manualUpdateRequired =
        isAvailableHost &&
            versionStatus == "behind_latest" &&
            !latestIsIncompatible &&
            !canOneClickLatest &&
            recommendedInstallVersion == null

    val updateActionLabel = when {
        recommendedInstallVersion != null -> "Install $recommendedInstallVersion"
        canOneClickLatest -> latestVersion?.let { "Update to $it" } ?: "Update now"
        else -> null
    }

    val updateCommand = if (latestIsIncompatible || versionStatus == "current" || recommendedInstallVersion != null) {
        null
    } else {
        versionAdvisory?.optionalText("updateCommand")
    }

    ProviderInstance(
        instanceId = instanceId,
        driver = driver,
        displayName = provider.optionalText("displayName"),
        accentColor = provider.optionalText("accentColor"),
        enabled = provider.optionalBoolean("enabled") != false,
        usageLimits = (provider["usageLimits"] as? JsonObject)?.let(::providerUsageLimits),
        status = provider.optionalText("status"),
        installed = installed,
        version = provider.optionalText("installedVersion") ?: provider.optionalText("version"),
        authStatus = auth?.optionalText("status"),
        authLabel = providerAuthLabel(auth),
        message = provider.optionalText("unavailableReason") ?: provider.optionalText("message"),
        checkedAt = provider.optionalText("checkedAt"),
        updateAvailable = updateAvailable,
        canUpdate = canOneClickLatest,
        recommendedInstallVersion = recommendedInstallVersion,
        manualUpdateRequired = manualUpdateRequired,
        latestVersion = latestVersion,
        updateActionLabel = updateActionLabel,
        updateCommand = updateCommand,
        updateStatus = updateState?.optionalText("status"),
        updateMessage = updateState?.optionalText("message") ?: updateState?.optionalText("error"),
        updateOutput = updateState?.optionalText("output"),
        compatibilityMessage = compatibilityAdvisory?.optionalText("message"),
        isDefault = instanceId.isNotBlank() && instanceId == driver,
    )
}

private val ACTIVITY_RUN_STATUSES = setOf("preparing", "starting", "running", "waiting")
private val PROVIDER_STARTING_RUN_STATUSES = setOf("starting", "running")

internal fun conversationRuns(projection: JsonObject): List<ConversationRun> {
    val turns = projection.objects("providerTurns")
    val sessions = projection.objects("providerSessions")
    val turnItems = projection.objects("turnItems")
    val threadId = projection.obj("thread").optionalText("id")
    val runs = projection.objects("runs")
    val presentedLatestId = usageLimitRunPresentedAsLatest(runs, turnItems, providerSessionError(projection))?.string("id")
    return runs.map { run ->
        conversationRun(run, turns, sessions, turnItems, threadId)
            .copy(presentedAsLatest = run.string("id") == presentedLatestId)
    }
}

/** T3 `latestProviderTurnForAttempt`: the active attempt's latest provider turn status. */
private fun latestRunTurnStatus(run: JsonObject, turns: List<JsonObject>): String? {
    if (run.string("status") !in ACTIVITY_RUN_STATUSES) return null
    val attemptId = run.optionalText("activeAttemptId") ?: return null
    return turns.filter { it.string("runAttemptId") == attemptId }.maxByOrNull { it.ordinal() ?: 0 }?.optionalText("status")
}

private fun conversationRun(
    run: JsonObject,
    turns: List<JsonObject>,
    sessions: List<JsonObject>,
    turnItems: List<JsonObject>,
    threadId: String?,
): ConversationRun {
    val runId = run.string("id")
    val runStatus = run.string("status")
    val providerInstanceId = run.optionalText("providerInstanceId")
    val turnStatus = latestRunTurnStatus(run, turns)
    val turnEnded = turnStatus != null && turnStatus != "pending" && turnStatus != "running"
    val session = providerInstanceId?.let { instanceId ->
        sessions.lastOrNull { it.optionalText("providerInstanceId") == instanceId }
    }
    val startupPhase = session?.let { candidate ->
        val phaseThreadId = candidate.optionalText("startupPhaseThreadId")
        if (phaseThreadId == null || phaseThreadId == threadId) candidate.optionalText("startupPhase") else null
    }
    val isProviderStarting = when {
        turnStatus == null -> runStatus in PROVIDER_STARTING_RUN_STATUSES
        turnStatus == "pending" || turnStatus == "running" -> startupPhase != null && turnItems.none { item ->
            item.optionalText("runId") == runId &&
                item.optionalText("providerTurnId") != null &&
                item.string("type") != "user_message"
        }
        else -> false
    }
    return ConversationRun(
        id = runId, status = runStatus, ordinal = run.ordinal(),
        requestedAt = run.optionalText("requestedAt"), startedAt = run.optionalText("startedAt"),
        completedAt = run.optionalText("completedAt"), workStartedAt = run.optionalText("workStartedAt"),
        activeAttemptId = run.optionalText("activeAttemptId"), userMessageId = run.optionalText("userMessageId"),
        providerInstanceId = providerInstanceId,
        modelInstanceId = run.obj("modelSelection").optionalText("instanceId") ?: run.obj("modelSelection").optionalText("provider"),
        model = run.obj("modelSelection").optionalText("model"),
        turnEnded = turnEnded,
        queueHeld = (run["queueHeld"] as? JsonPrimitive)?.booleanOrNull == true,
        providerStarting = isProviderStarting,
        providerStartupPhase = if (isProviderStarting) startupPhase else null,
        providerStartingDriver = if (isProviderStarting) session?.optionalText("driver") else null,
    )
}

internal fun runAttempts(projection: JsonObject): List<RunAttempt> = projection.objects("attempts").map { attempt ->
    RunAttempt(
        id = attempt.string("id"), runId = attempt.string("runId"), status = attempt.string("status"),
        attemptOrdinal = (attempt["attemptOrdinal"] as? JsonPrimitive)?.intOrNull, reason = attempt.optionalText("reason"),
        startedAt = attempt.optionalText("startedAt"), completedAt = attempt.optionalText("completedAt"),
        rootNodeId = attempt.optionalText("rootNodeId"), providerInstanceId = attempt.optionalText("providerInstanceId"),
        providerTurnId = attempt.optionalText("providerTurnId"),
    )
}

/**
 * T3 `OrchestrationV2SubagentJson` records from the parent projection, in wire order. Statuses stay
 * raw; records without an id are dropped. Workflow member timestamps (epoch millis) are not kept.
 */
internal fun subagents(projection: JsonObject): List<Subagent> = projection.objects("subagents").mapNotNull { value ->
    val id = value.optionalText("id") ?: return@mapNotNull null
    val selection = value.obj("modelSelection")
    val remote = value["remoteChild"] as? JsonObject
    val nativeRef = value["nativeTaskRef"] as? JsonObject
    val workflow = value["workflow"] as? JsonObject
    Subagent(
        id = id, threadId = value.string("threadId"), runId = value.optionalText("runId"),
        origin = value.string("origin"), driver = value.string("driver"),
        providerInstanceId = value.optionalText("providerInstanceId"), childThreadId = value.optionalText("childThreadId"),
        remoteChild = remote?.let { child ->
            val environmentId = child.optionalText("environmentId"); val threadId = child.optionalText("threadId")
            if (environmentId == null || threadId == null) null
            else SubagentRemoteChild(environmentId, threadId, child.string("label"), child.optionalText("title"))
        },
        nativeTaskRef = nativeRef?.let { SubagentNativeTaskRef(it.optionalText("nativeId"), it.optionalText("strength") ?: "none") },
        prompt = value.string("prompt"), title = value.optionalText("title"), model = value.optionalText("model"),
        selectionInstanceId = selection.optionalText("instanceId"), selectionModel = selection.optionalText("model"),
        selectionOptions = selection.objects("options").mapNotNull { option ->
            val optionId = option.optionalText("id") ?: return@mapNotNull null
            val optionValue = (option["value"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            optionId to optionValue
        }.toMap(),
        status = value.string("status"), progress = value.optionalText("progress"), result = value.optionalText("result"),
        startedAt = value.optionalText("startedAt"), completedAt = value.optionalText("completedAt"), updatedAt = value.optionalText("updatedAt"),
        workflow = workflow?.let { flow ->
            SubagentWorkflow(flow.optionalText("name"), flow.objects("agents").mapIndexed { position, agent ->
                SubagentWorkflowAgent(
                    index = (agent["index"] as? JsonPrimitive)?.intOrNull ?: position, label = agent.string("label"),
                    state = agent.string("state"), childThreadId = agent.optionalText("childThreadId"),
                    model = agent.optionalText("model"), phaseTitle = agent.optionalText("phaseTitle"),
                )
            })
        },
    )
}

internal fun threadSummary(value: JsonObject, archived: Boolean = false): ThreadSummary {
    val backgroundTasks = value.objects("pendingBackgroundTasks")
    val userActionTasks = pendingBackgroundUserActionTasks(backgroundTasks)
    val hasPendingMonitor = backgroundTasks.any(::pendingMonitorHoldsWake)
    val latestRunBackgroundWake = value.jsonLiteralTrue("latestRunBackgroundWake")
    return ThreadSummary(
        id = value.string("id"), projectId = value.string("projectId"), title = value.string("title"),
        status = value.optionalText("status") ?: value.obj("runSummary").optionalText("status") ?: "idle",
        createdAt = value.optionalText("createdAt"), updatedAt = value.optionalText("updatedAt"),
        latestUserMessageAt = value.optionalText("latestUserMessageAt"),
        latestUserAuthoredMessageAt = value.optionalText("latestUserAuthoredMessageAt"),
        archivedAt = value.optionalText("archivedAt"), archived = archived || value.optionalText("archivedAt") != null,
        pinnedAt = value.optionalText("pinnedAt"), settledAt = value.optionalText("settledAt"),
        settledOverride = value.optionalText("settledOverride"), activeOrderKey = value.optionalText("activeOrderKey"),
        pinOrderKey = value.optionalText("pinOrderKey"),
        pendingRequestKind = value.obj("pendingRuntimeRequest").optionalText("kind"),
        latestMessage = value.obj("latestVisibleMessage").string("text"),
        branch = value.optionalText("branch"), model = value.obj("modelSelection").optionalText("model"),
        blockedOnThreadWait = (value["blockedOnThreadWait"] as? JsonPrimitive)?.booleanOrNull,
        activityRunStatus = value.optionalText("activityRunStatus"),
        snoozedUntil = value.optionalText("snoozedUntil"), unsettledAt = value.optionalText("unsettledAt"),
        latestRunRequestedAt = value.optionalText("latestRunRequestedAt"),
        latestRunCompletedAt = if ("latestRunCompletedAt" in value) value.optionalText("latestRunCompletedAt")
            else value.optionalText("updatedAt")?.takeIf {
                value.optionalText("latestRunId") != null &&
                    value.string("status") in setOf("idle", "completed", "interrupted", "failed", "cancelled", "rolled_back")
            },
        lastVisitedAt = value.optionalText("lastVisitedAt") ?: value.optionalText("visitedAt"),
        latestRunStartedAt = value.optionalText("latestRunStartedAt"),
        activityRunStartedAt = value.optionalText("activityRunStartedAt"),
        activityRunStartedAtPresent = "activityRunStartedAt" in value,
        latestRunId = value.optionalText("latestRunId"), activeRunId = value.optionalText("activeRunId"),
        providerInstanceId = value.optionalText("providerInstanceId"),
        modelInstanceId = value.obj("modelSelection").optionalText("instanceId") ?: value.obj("modelSelection").optionalText("provider"),
        providerInstanceHistory = (value["providerInstanceHistory"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) },
        parentThreadId = value.obj("lineage").optionalText("parentThreadId"),
        relationshipToParent = value.obj("lineage").optionalText("relationshipToParent"),
        sideChat = (value.obj("lineage")["sideChat"] as? JsonPrimitive)?.booleanOrNull == true,
        creationSource = value.optionalText("creationSource"), deletedAt = value.optionalText("deletedAt"),
        activeProviderThreadId = value.optionalText("activeProviderThreadId"),
        activityRunStatusPresent = "activityRunStatus" in value,
        snoozedAt = value.optionalText("snoozedAt"),
        pendingRequestId = value.obj("pendingRuntimeRequest").optionalText("id"),
        pendingRequestCreatedAt = value.obj("pendingRuntimeRequest").optionalText("createdAt"),
        pendingRequestBlocking = (value.obj("pendingRuntimeRequest")["blocking"] as? JsonPrimitive)?.booleanOrNull,
        pendingGuestMessageCount = (value["pendingGuestMessageCount"] as? JsonPrimitive)?.intOrNull ?: 0,
        interactionMode = value.optionalText("interactionMode"),
        hasActionableProposedPlan = (value["hasActionableProposedPlan"] as? JsonPrimitive)?.booleanOrNull == true,
        latestUserAuthoredMessageAtPresent = "latestUserAuthoredMessageAt" in value,
        completionHeldBackgroundWork = pendingBackgroundWorkHoldsCompletion(backgroundTasks),
        latestRunStopRequested = value.jsonLiteralTrue("latestRunStopRequested"),
        handoff = threadHandoff(value["handoff"]),
        latestRunBackgroundWake = latestRunBackgroundWake,
        pendingRequestUserOnly = value.obj("pendingRuntimeRequest").jsonLiteralTrue("userOnly"),
        workflowStep = value.obj("lineage").jsonLiteralTrue("workflowStep"),
        monitorHoldsWakeCompletion = latestRunBackgroundWake && hasPendingMonitor,
        issues = threadIssueLinks(value["issues"]),
        worktreePath = value.optionalText("worktreePath")?.takeIf(String::isNotBlank),
        lastError = (value["lastError"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: (value.obj("runtime")["lastError"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
        linkOrigin = threadLinkOrigin(value["linkOrigin"]),
        delegatedFrom = threadDelegatedFrom(value["delegatedFrom"]),
        backgroundWorkNeedsUserAction = userActionTasks.isNotEmpty(),
        backgroundWorkUserActionAt = backgroundWorkUserActionAt(userActionTasks),
        backgroundWorkUserWaitId = backgroundWorkUserWaitId(userActionTasks),
        hasPendingMonitor = hasPendingMonitor,
        group = threadGroup(value["group"]),
    )
}

/**
 * Applies a sparse `thread.patched` payload (`OrchestrationV2ThreadShellPatch`) onto [existing],
 * leaving omitted keys unchanged and returning [existing] by identity when no modeled field changes.
 */
internal fun applyThreadSummaryPatch(existing: ThreadSummary, patch: JsonObject): ThreadSummary {
    if (patch.isEmpty()) return existing
    val hasPendingRequest = "pendingRuntimeRequest" in patch
    val pendingRequest = if (hasPendingRequest) patch.obj("pendingRuntimeRequest") else null
    val hasModelSelection = "modelSelection" in patch
    val modelSelection = if (hasModelSelection) patch.obj("modelSelection") else null
    val hasLineage = "lineage" in patch
    val lineage = if (hasLineage) patch.obj("lineage") else null
    val hasBackgroundTasks = "pendingBackgroundTasks" in patch
    val backgroundTasks = if (hasBackgroundTasks) patch.objects("pendingBackgroundTasks") else null
    val userActionTasks = backgroundTasks?.let(::pendingBackgroundUserActionTasks)

    val archivedAt = if ("archivedAt" in patch) patch.optionalText("archivedAt") else existing.archivedAt
    val latestRunBackgroundWake = if ("latestRunBackgroundWake" in patch) patch.jsonLiteralTrue("latestRunBackgroundWake") else existing.latestRunBackgroundWake
    val hasPendingMonitor = backgroundTasks?.any(::pendingMonitorHoldsWake) ?: existing.hasPendingMonitor

    val next = existing.copy(
        projectId = if ("projectId" in patch) patch.string("projectId") else existing.projectId,
        title = if ("title" in patch) patch.string("title") else existing.title,
        status = if ("status" in patch) patch.optionalText("status") ?: "idle" else existing.status,
        createdAt = if ("createdAt" in patch) patch.optionalText("createdAt") else existing.createdAt,
        updatedAt = if ("updatedAt" in patch) patch.optionalText("updatedAt") else existing.updatedAt,
        latestUserMessageAt = if ("latestUserMessageAt" in patch) patch.optionalText("latestUserMessageAt") else existing.latestUserMessageAt,
        latestUserAuthoredMessageAt = if ("latestUserAuthoredMessageAt" in patch) patch.optionalText("latestUserAuthoredMessageAt") else existing.latestUserAuthoredMessageAt,
        latestUserAuthoredMessageAtPresent = if ("latestUserAuthoredMessageAt" in patch) true else existing.latestUserAuthoredMessageAtPresent,
        archivedAt = archivedAt,
        archived = if ("archivedAt" in patch) archivedAt != null else existing.archived,
        pinnedAt = if ("pinnedAt" in patch) patch.optionalText("pinnedAt") else existing.pinnedAt,
        settledAt = if ("settledAt" in patch) patch.optionalText("settledAt") else existing.settledAt,
        settledOverride = if ("settledOverride" in patch) patch.optionalText("settledOverride") else existing.settledOverride,
        activeOrderKey = if ("activeOrderKey" in patch) patch.optionalText("activeOrderKey") else existing.activeOrderKey,
        pinOrderKey = if ("pinOrderKey" in patch) patch.optionalText("pinOrderKey") else existing.pinOrderKey,
        pendingRequestKind = if (hasPendingRequest) pendingRequest!!.optionalText("kind") else existing.pendingRequestKind,
        pendingRequestId = if (hasPendingRequest) pendingRequest!!.optionalText("id") else existing.pendingRequestId,
        pendingRequestCreatedAt = if (hasPendingRequest) pendingRequest!!.optionalText("createdAt") else existing.pendingRequestCreatedAt,
        pendingRequestBlocking = if (hasPendingRequest) (pendingRequest!!["blocking"] as? JsonPrimitive)?.booleanOrNull else existing.pendingRequestBlocking,
        pendingRequestUserOnly = if (hasPendingRequest) pendingRequest!!.jsonLiteralTrue("userOnly") else existing.pendingRequestUserOnly,
        latestMessage = if ("latestVisibleMessage" in patch) patch.obj("latestVisibleMessage").string("text") else existing.latestMessage,
        branch = if ("branch" in patch) patch.optionalText("branch") else existing.branch,
        model = if (hasModelSelection) modelSelection!!.optionalText("model") else existing.model,
        modelInstanceId = if (hasModelSelection) (modelSelection!!.optionalText("instanceId") ?: modelSelection.optionalText("provider")) else existing.modelInstanceId,
        blockedOnThreadWait = if ("blockedOnThreadWait" in patch) (patch["blockedOnThreadWait"] as? JsonPrimitive)?.booleanOrNull else existing.blockedOnThreadWait,
        activityRunStatus = if ("activityRunStatus" in patch) patch.optionalText("activityRunStatus") else existing.activityRunStatus,
        activityRunStatusPresent = if ("activityRunStatus" in patch) true else existing.activityRunStatusPresent,
        snoozedUntil = if ("snoozedUntil" in patch) patch.optionalText("snoozedUntil") else existing.snoozedUntil,
        unsettledAt = if ("unsettledAt" in patch) patch.optionalText("unsettledAt") else existing.unsettledAt,
        latestRunRequestedAt = if ("latestRunRequestedAt" in patch) patch.optionalText("latestRunRequestedAt") else existing.latestRunRequestedAt,
        latestRunCompletedAt = if ("latestRunCompletedAt" in patch) patch.optionalText("latestRunCompletedAt") else existing.latestRunCompletedAt,
        lastVisitedAt = if ("lastVisitedAt" in patch || "visitedAt" in patch) patch.optionalText("lastVisitedAt") ?: patch.optionalText("visitedAt") else existing.lastVisitedAt,
        latestRunStartedAt = if ("latestRunStartedAt" in patch) patch.optionalText("latestRunStartedAt") else existing.latestRunStartedAt,
        activityRunStartedAt = if ("activityRunStartedAt" in patch) patch.optionalText("activityRunStartedAt") else existing.activityRunStartedAt,
        activityRunStartedAtPresent = if ("activityRunStartedAt" in patch) true else existing.activityRunStartedAtPresent,
        latestRunId = if ("latestRunId" in patch) patch.optionalText("latestRunId") else existing.latestRunId,
        activeRunId = if ("activeRunId" in patch) patch.optionalText("activeRunId") else existing.activeRunId,
        providerInstanceId = if ("providerInstanceId" in patch) patch.optionalText("providerInstanceId") else existing.providerInstanceId,
        providerInstanceHistory = if ("providerInstanceHistory" in patch) {
            (patch["providerInstanceHistory"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
        } else existing.providerInstanceHistory,
        parentThreadId = if (hasLineage) lineage!!.optionalText("parentThreadId") else existing.parentThreadId,
        relationshipToParent = if (hasLineage) lineage!!.optionalText("relationshipToParent") else existing.relationshipToParent,
        sideChat = if (hasLineage) (lineage!!["sideChat"] as? JsonPrimitive)?.booleanOrNull == true else existing.sideChat,
        workflowStep = if (hasLineage) lineage!!.jsonLiteralTrue("workflowStep") else existing.workflowStep,
        creationSource = if ("creationSource" in patch) patch.optionalText("creationSource") else existing.creationSource,
        deletedAt = if ("deletedAt" in patch) patch.optionalText("deletedAt") else existing.deletedAt,
        activeProviderThreadId = if ("activeProviderThreadId" in patch) patch.optionalText("activeProviderThreadId") else existing.activeProviderThreadId,
        snoozedAt = if ("snoozedAt" in patch) patch.optionalText("snoozedAt") else existing.snoozedAt,
        pendingGuestMessageCount = if ("pendingGuestMessageCount" in patch) (patch["pendingGuestMessageCount"] as? JsonPrimitive)?.intOrNull ?: 0 else existing.pendingGuestMessageCount,
        interactionMode = if ("interactionMode" in patch) patch.optionalText("interactionMode") else existing.interactionMode,
        hasActionableProposedPlan = if ("hasActionableProposedPlan" in patch) (patch["hasActionableProposedPlan"] as? JsonPrimitive)?.booleanOrNull == true else existing.hasActionableProposedPlan,
        completionHeldBackgroundWork = if (hasBackgroundTasks) pendingBackgroundWorkHoldsCompletion(backgroundTasks!!) else existing.completionHeldBackgroundWork,
        latestRunStopRequested = if ("latestRunStopRequested" in patch) patch.jsonLiteralTrue("latestRunStopRequested") else existing.latestRunStopRequested,
        handoff = if ("handoff" in patch) threadHandoff(patch["handoff"]) else existing.handoff,
        latestRunBackgroundWake = latestRunBackgroundWake,
        monitorHoldsWakeCompletion = latestRunBackgroundWake && hasPendingMonitor,
        issues = if ("issues" in patch) threadIssueLinks(patch["issues"]) else existing.issues,
        worktreePath = if ("worktreePath" in patch) patch.optionalText("worktreePath")?.takeIf(String::isNotBlank) else existing.worktreePath,
        lastError = if ("lastError" in patch) (patch["lastError"] as? JsonPrimitive)?.takeIf { it.isString }?.content else existing.lastError,
        linkOrigin = if ("linkOrigin" in patch) threadLinkOrigin(patch["linkOrigin"]) else existing.linkOrigin,
        delegatedFrom = if ("delegatedFrom" in patch) threadDelegatedFrom(patch["delegatedFrom"]) else existing.delegatedFrom,
        backgroundWorkNeedsUserAction = if (userActionTasks != null) userActionTasks.isNotEmpty() else existing.backgroundWorkNeedsUserAction,
        backgroundWorkUserActionAt = if (userActionTasks != null) backgroundWorkUserActionAt(userActionTasks) else existing.backgroundWorkUserActionAt,
        backgroundWorkUserWaitId = if (userActionTasks != null) backgroundWorkUserWaitId(userActionTasks) else existing.backgroundWorkUserWaitId,
        hasPendingMonitor = hasPendingMonitor,
        group = if ("group" in patch) threadGroup(patch["group"]) else existing.group,
    )
    return if (next == existing) existing else next
}

private val THREAD_GROUP_ID = Regex("^[a-zA-Z0-9_-]+$")

/** T3 `ThreadGroup` (`{id, name}`); null when absent, null, or outside the contract's bounds. */
internal fun threadGroup(value: JsonElement?): ThreadGroup? {
    val group = value as? JsonObject ?: return null
    val id = group.trimmedString("id")?.takeIf { it.length <= 64 && THREAD_GROUP_ID.matches(it) } ?: return null
    val name = group.trimmedString("name")?.takeIf { it.length <= 80 && it.none(Char::isISOControl) } ?: return null
    return ThreadGroup(id, name)
}

/** Only a JSON `true` literal; a quoted "true" or any other type reads as absent. */
internal fun JsonObject.jsonLiteralTrue(key: String): Boolean = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true

internal fun JsonObject.trimmedString(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun pendingBackgroundUserActionTasks(tasks: List<JsonObject>): List<PendingBackgroundTask> = tasks.mapNotNull { task ->
    if (!task.jsonLiteralTrue("needsUserAction")) return@mapNotNull null
    val taskId = task.trimmedString("taskId") ?: return@mapNotNull null
    PendingBackgroundTask(
        taskId = taskId,
        needsUserAction = true,
        needsUserActionAt = task.trimmedString("needsUserActionAt"),
    )
}

/**
 * T3 `monitorHoldsWakeCompletion` task test: a monitor that is not a pull request watch (those wake only on news).
 * T3 requires a non-empty `taskId`; a task without one is malformed and holds nothing.
 */
private fun pendingMonitorHoldsWake(task: JsonObject): Boolean {
    val taskId = (task["taskId"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: return false
    return task.optionalText("kind") == "monitor" && !taskId.startsWith("pull-request-watch:")
}

/** T3's contract decodes absent and unknown kinds as background_task before checking completion. */
private fun pendingBackgroundWorkHoldsCompletion(tasks: List<JsonObject>): Boolean = tasks.any { task ->
    (task["awaited"] as? JsonPrimitive)?.booleanOrNull == true ||
        task.optionalText("kind") !in setOf("command", "monitor")
}

/** Projected position spans inherited and local items; native ordinals do not. */
internal fun presentationItems(projection: JsonObject): List<JsonObject> {
    if (projection["visibleTurnItems"] !is JsonArray) return projection.objects("turnItems")
    return projection.objects("visibleTurnItems")
        .sortedBy { (it["position"] as? JsonPrimitive)?.intOrNull ?: Int.MAX_VALUE }
        .mapNotNull { row ->
            val item = row["item"] as? JsonObject ?: return@mapNotNull null
            JsonObject(item + listOfNotNull(
                row["position"]?.let { "ordinal" to it },
                row["sourceThreadId"]?.let { "sourceThreadId" to it },
                row["sourceItemId"]?.let { "sourceItemId" to it },
                row["visibility"]?.let { "_trefoilVisibility" to it },
                item["id"]?.let { "id" to it } ?: row["sourceItemId"]?.let { "id" to it },
            ).toMap())
        }
}

private fun JsonObject.detailsLoaded() = (this["_trefoilDetailsLoaded"] as? JsonPrimitive)?.booleanOrNull == true

/**
 * T3 `turnItemNeedsDetailFetch` for `notification` items (client-runtime `work-log/itemDetail.ts`): the snapshot cut a
 * command notification's detail (`detailTruncated: true`, JSON true only), or left it blank on a run's single-command
 * summary whose command is shortened (`Command "…" finished`). A body already read with `orchestration.getTurnItem` is final.
 */
internal fun notificationDetailTruncated(item: JsonObject): Boolean = item.string("type") == "notification" && !item.detailsLoaded() &&
    (item.jsonLiteralTrue("detailTruncated") ||
        (item.optionalText("detail") == null && item.optionalText("runId") != null && truncatedCommandNotificationPrefix(item) != null))

/** T3 shared `truncatedCommandNotificationPrefix`: the shortened command of a single-command background notification. */
internal fun truncatedCommandNotificationPrefix(item: JsonObject): String? {
    if ((item["source"] as? JsonObject)?.string("kind") != "command") return null
    return truncatedCommandSummary.matchEntire(item.string("summary"))?.groupValues?.get(1)
}
private val truncatedCommandSummary = Regex("""^Command "(.+)…" (?:finished|failed|was stopped|updated)(?: \(exit -?\d+\))?$""")

/** A detail read is needed: omitted command/tool output, stripped file bodies, or a truncated notification. */
internal fun activityDetailsOmitted(item: JsonObject): Boolean =
    (item["outputOmitted"] as? JsonPrimitive)?.booleanOrNull == true || fileDetailsOmitted(item) || notificationDetailTruncated(item)

/** Replace only the fetched body; position, execution identity and current lifecycle remain authoritative. */
internal fun hydrateActivityProjection(projection: JsonObject, itemId: String, fullItem: JsonObject): JsonObject {
    val metadata = setOf("id", "threadId", "runId", "nodeId", "providerThreadId", "providerTurnId", "nativeItemRef",
        "parentItemId", "ordinal", "status", "title", "startedAt", "completedAt", "updatedAt", "sourceThreadId", "sourceItemId")
    fun hydrate(item: JsonObject): JsonObject {
        // Detail reads expand summarized input; retain its wire identity, including absent vs null.
        val compactInput = item["_trefoilCompactInput"] as? JsonObject ?: JsonObject(item.filterKeys { it == "input" })
        // The full read is untruncated; drop the snapshot's flag unless the reply repeats it.
        return JsonObject(item.filterKeys { it != "detailTruncated" } + fullItem.filterKeys { it !in metadata } + mapOf(
            "outputOmitted" to JsonPrimitive(false), "_trefoilDetailsLoaded" to JsonPrimitive(true),
            "_trefoilCompactInput" to compactInput,
        ))
    }
    return JsonObject(projection + buildMap {
        (projection["visibleTurnItems"] as? JsonArray)?.let { rows ->
            put("visibleTurnItems", JsonArray(rows.map { element ->
                val row = element as? JsonObject ?: return@map element
                val item = row["item"] as? JsonObject ?: return@map row
                if (item.string("id") == itemId) JsonObject(row + ("item" to hydrate(item))) else row
            }))
        }
        (projection["turnItems"] as? JsonArray)?.let { items ->
            put("turnItems", JsonArray(items.map { element ->
                val item = element as? JsonObject ?: return@map element
                if (item.string("id") == itemId) hydrate(item) else item
            }))
        }
    })
}

/** File bodies are stripped without a wire omission flag; a local marker remembers explicit reads. */
internal fun fileDetailsOmitted(item: JsonObject): Boolean = item.string("type") == "file_change" &&
    (item["_trefoilDetailsLoaded"] as? JsonPrimitive)?.booleanOrNull != true &&
    listOf("diffStr", "oldStr", "newStr").none { item[it] is JsonPrimitive && item[it] != JsonNull } &&
    item.objects("changes").none { change -> listOf("diffStr", "oldStr", "newStr").any { change[it] is JsonPrimitive && change[it] != JsonNull } }

/** Keep fetched bodies while the server repeats the same stripped revision, never after an update. */
internal fun retainHydratedActivities(incoming: JsonObject, previous: JsonObject): JsonObject {
    var next = incoming
    // Most refreshes have no fetched bodies to keep: a raw scan skips rebuilding either projection's rows then.
    val rawRows = (previous["visibleTurnItems"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("item") as? JsonObject } ?: previous.objects("turnItems")
    if (rawRows.none { it.detailsLoaded() }) return incoming
    val loaded = presentationItems(previous).filter { it.detailsLoaded() }
    val incomingItems = presentationItems(incoming).associateBy { it.string("id") }
    val identity = listOf("type", "sourceThreadId", "sourceItemId", "runId", "nodeId", "providerTurnId", "status", "startedAt", "completedAt", "updatedAt", "input", "fileName", "outputRevision", "revision", "viewedImagePath", "toolName")
    loaded.forEach { old ->
        val current = incomingItems[old.string("id")]
        val compactInput = old["_trefoilCompactInput"] as? JsonObject ?: old
        if (current != null && identity.all { (if (it == "input") compactInput else old)[it] == current[it] } &&
            activityDetailsOmitted(current)) {
            next = hydrateActivityProjection(next, current.string("id"), old)
        }
    }
    return next
}

/** Match mobile's node ancestry resolution; native provider turns also carry an explicit attempt link. */
private fun attemptResolver(projection: JsonObject): (JsonObject) -> String? {
    val attempts = projection.objects("attempts")
    val byRootNode = attempts.filter { it.optionalText("rootNodeId") != null }.associateBy { it.string("rootNodeId") }
    val byId = attempts.associateBy { it.string("id") }
    val nodes = projection.objects("nodes").associateBy { it.string("id") }
    val turns = projection.objects("providerTurns").associateBy { it.string("id") }
    return resolve@{ item ->
        val runId = item.optionalText("runId") ?: return@resolve null
        var nodeId = item.optionalText("nodeId")
        val visited = mutableSetOf<String>()
        while (nodeId != null && visited.add(nodeId)) {
            byRootNode[nodeId]?.takeIf { it.string("runId") == runId }?.let { return@resolve it.optionalText("id") }
            val node = nodes[nodeId] ?: break
            byRootNode[node.string("rootNodeId")]?.takeIf { it.string("runId") == runId }
                ?.let { return@resolve it.optionalText("id") }
            nodeId = node.optionalText("parentNodeId")
        }
        val attemptId = turns[item.string("providerTurnId")]?.optionalText("runAttemptId")
        attemptId?.takeIf { byId[it]?.string("runId") == runId }
    }
}

/** [items] is [presentationItems] of [projection], passed in when the caller already built it. */
internal fun conversationMessages(projection: JsonObject, items: List<JsonObject> = presentationItems(projection)): List<ConversationMessage> {
    val resolveAttempt = attemptResolver(projection)
    val messageItems = items.filter { it.optionalText("messageId") != null }.associateBy { it.string("messageId") }
    val runs = projection.objects("runs")
    val runsById = runs.associateBy { it.string("id") }
    val runsByUserMessageId = runs.filter { it.optionalText("userMessageId") != null }.associateBy { it.string("userMessageId") }
    val messages = projection.objects("messages")
    val orderedMessages = if (projection["visibleTurnItems"] is JsonArray) {
        val byId = messages.associateBy { it.string("id") }
        items.filter { it.string("type") in setOf("user_message", "assistant_message") }.map { item ->
            byId[item.string("messageId")] ?: buildJsonObject {
                put("id", item.string("messageId").ifBlank { item.string("id") })
                put("role", if (item.string("type") == "user_message") "user" else "assistant")
                put("text", item.string("text"))
                item["streaming"]?.let { put("streaming", it) }
                item["startedAt"]?.let { put("createdAt", it) }
                item["updatedAt"]?.let { put("updatedAt", it) }
                item["runId"]?.let { put("runId", it) }
                item["attachments"]?.let { put("attachments", it) }
                item["linkedSender"]?.let { put("linkedSender", it) }
                item["freshContext"]?.let { put("freshContext", it) }
                item["createdBy"]?.let { put("createdBy", it) }
                item["workflowScript"]?.let { put("workflowScript", it) }
                item["notification"]?.let { put("notification", it) }
            }
        }
    } else messages
    return orderedMessages.map { message ->
        val messageId = message.string("id")
        val role = message.string("role")
        val item = messageItems[messageId]
        val runId = message.optionalText("runId") ?: item?.optionalText("runId")
        val matchedRun = runsByUserMessageId[messageId]
            ?: runId?.let { runsById[it] }?.takeIf { it.optionalText("userMessageId").let { uid -> uid == null || uid == messageId } }
        val freshContext = role == "user" && (
            (message["freshContext"] as? JsonPrimitive)?.booleanOrNull == true ||
                (item?.get("freshContext") as? JsonPrimitive)?.booleanOrNull == true ||
                (matchedRun?.get("freshContext") as? JsonPrimitive)?.booleanOrNull == true
            )
        val notification = (message["notification"] as? JsonObject) ?: (item?.get("notification") as? JsonObject)
        val resolvedText = message.string("text")
            .ifBlank { item?.string("text").orEmpty() }
            .ifBlank {
                listOfNotNull(notification?.optionalText("summary"), notification?.optionalText("detail"))
                    .joinToString("\n\n")
            }
        ConversationMessage(
            id = messageId, role = role, text = resolvedText,
            streaming = (message["streaming"] as? JsonPrimitive)?.booleanOrNull == true,
            createdAt = message.optionalText("createdAt"), updatedAt = message.optionalText("updatedAt"),
            runId = runId, ordinal = item?.ordinal(),
            nodeId = item?.optionalText("nodeId"), providerTurnId = item?.optionalText("providerTurnId"),
            runAttemptId = item?.let(resolveAttempt),
            inputIntent = message.optionalText("inputIntent") ?: item?.optionalText("inputIntent"),
            status = item?.optionalText("status") ?: message.optionalText("status"),
            linkedSender = message["linkedSender"] is JsonObject || item?.get("linkedSender") is JsonObject,
            linkedSenderEnvironmentId = ((message["linkedSender"] ?: item?.get("linkedSender")) as? JsonObject)?.optionalText("environmentId"),
            freshContext = freshContext,
            createdBy = message.optionalText("createdBy") ?: item?.optionalText("createdBy"),
            workflowScript = (message["workflowScript"] as? JsonPrimitive)?.booleanOrNull
                ?: (item?.get("workflowScript") as? JsonPrimitive)?.booleanOrNull,
            attachments = ((message["attachments"] as? JsonArray) ?: (item?.get("attachments") as? JsonArray)).orEmpty().mapNotNull { element ->
                val attachment = element as? JsonObject ?: return@mapNotNull null
                val id = attachment.optionalText("id") ?: return@mapNotNull null
                val name = attachment.optionalText("name") ?: return@mapNotNull null
                RemoteFileReference(attachmentId = id, fileName = name, mimeType = attachment.optionalText("mimeType"), sizeBytes = (attachment["sizeBytes"] as? JsonPrimitive)?.longOrNull)
            },
        )
    }
}

/** Dynamic tools permit arbitrary JSON values instead of strings. */
private fun JsonObject.detailText(key: String): String? = when (val value = get(key)?.let(::withoutImageData)) {
    null, JsonNull -> null
    is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
    else -> value.toString()
}

/** Image bytes are fetched only through assets, including when a provider sends full raw output. */
private fun withoutImageData(value: JsonElement): JsonElement = when (value) {
    is JsonArray -> JsonArray(value.map(::withoutImageData))
    is JsonObject -> if (value.string("type") == "image") buildJsonObject {
        put("type", "image")
        imageBlockMime(value)?.let { put("mimeType", it) }
    } else JsonObject(value.mapValues { withoutImageData(it.value) })
    else -> value
}

private val toolImageMimes = setOf("image/jpeg", "image/png", "image/gif", "image/webp")
private const val maxToolImages = 8

private fun imageBlockMime(block: JsonObject): String? {
    if (block.string("type") != "image") return null
    // JS Predicate.isObject includes arrays: an array source cannot be a base64 source.
    if (block["source"] is JsonArray) return null
    val source = block["source"] as? JsonObject
    if (source != null && source.string("type") != "base64") return null
    val mime = (if (source == null) block["mimeType"] else source["media_type"]) as? JsonPrimitive
    return mime?.takeIf { it.isString }?.content?.lowercase()?.takeIf { it in toolImageMimes }
}

/** Matches shared toolOutput.ts: image blocks, base64 source or direct MIME; raster only, first 8. */
private fun toolImageMimes(value: JsonElement?): List<String> {
    val blocks = when (value) {
        is JsonArray -> value
        is JsonObject -> value["content"] as? JsonArray ?: JsonArray(listOf(value))
        null -> JsonArray(emptyList())
        else -> JsonArray(listOf(value))
    }
    return blocks.asSequence().mapNotNull { (it as? JsonObject)?.let(::imageBlockMime) }.take(maxToolImages).toList()
}

/** Timestamps are the normal wire revision; hashing the body also handles unversioned updates. */
private fun toolImageRevision(item: JsonObject): String {
    val fields = listOf("status", "startedAt", "completedAt", "updatedAt", "input", "viewedImagePath", "output", "outputRevision", "revision")
    val body = JsonObject(fields.mapNotNull { key -> item[key]?.let { key to it } }.toMap()).toString()
    return java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** [items] is [presentationItems] of [projection], passed in when the caller already built it. */
internal fun toolActivities(projection: JsonObject, items: List<JsonObject> = presentationItems(projection)): List<ToolActivity> {
    val resolveAttempt = attemptResolver(projection)
    return items
    .filter { item ->
        val type = item.string("type")
        when (type) {
            "message", "user_message", "assistant_message", "approval_request" -> false
            "user_input_request" -> item["questionAnswer"] is JsonObject
            else -> true
        }
    }
    .map { item ->
        val kind = item.string("type")
        // A rendered page is shown by its own card; its input (the HTML) and output envelope never become text.
        val htmlRender = htmlRenderFromToolItem(kind, item.string("status"), item.optionalText("toolName"), item["output"])
        // T3 notifications carry their body as `detail` (the label is `summary`).
        val primary = if (htmlRender != null) "" else (listOf("input", "text", "markdown", "fileName", "pattern", "patterns", "message", "reason") +
            if (kind == "notification") listOf("detail") else emptyList())
            .firstNotNullOfOrNull { item.detailText(it) }.orEmpty()
        val output = when {
            htmlRender != null -> null
            kind == "subagent" -> item.detailText("output") ?: item.detailText("result") ?: item.detailText("progress")
            else -> item.detailText("output")
        }
        val sourceThreadId = item.optionalText("sourceThreadId") ?: projection.obj("thread").optionalText("id")
        val sourceItemId = item.optionalText("sourceItemId") ?: item.optionalText("id")
        val imageMimes = if (kind == "dynamic_tool") toolImageMimes(item["output"]) else emptyList()
        val viewedPath = if (kind == "dynamic_tool") (item["viewedImagePath"] as? JsonPrimitive)?.contentOrNull?.let(::normalizeViewedImagePath) else null
        val imageRevision = if (viewedPath != null || imageMimes.isNotEmpty()) toolImageRevision(item) else null
        val images = buildList {
            if (viewedPath != null) add(RemoteFileReference(path = viewedPath, fileName = viewedPath.substringAfterLast('/'), mimeType = imageMime(viewedPath), sourceThreadId = sourceThreadId, revision = imageRevision))
            imageMimes.forEachIndexed { index, mime -> add(RemoteFileReference(
                fileName = "tool-output-${index + 1}.${mime.substringAfter('/')}", mimeType = mime,
                toolOutputItemId = sourceItemId, toolOutputIndex = index, revision = imageRevision, sourceThreadId = sourceThreadId,
            )) }
        }
        val failure = (item["failure"] as? JsonObject)?.optionalText("message") ?: item.detailText("failure")
        val diff = item.detailText("diffStr") ?: listOfNotNull(item.detailText("oldStr"), item.detailText("newStr"))
            .joinToString("\n\n").takeIf { it.isNotBlank() }
        val compactionInfo = if (kind == "compaction") parseCompactionInfo(item) else null
        ToolActivity(
            id = item.string("id"), title = item.optionalText("title") ?: item.optionalText("toolName")
                ?: (if (kind == "notification") item.optionalText("summary") else null)
                ?: (if (kind == "secret_request") item.optionalText("label") else null)
                ?: (if (kind == "link_request") item.optionalText("label") ?: item.optionalText("url") else null)
                ?: (if (kind == "feedback_request") (item["preview"] as? JsonObject)?.optionalText("subject") else null)
                ?: kind.replace('_', ' '),
            detail = listOfNotNull(primary.takeIf { it.isNotBlank() }, output, diff, item.detailText("changes"),
                item.detailText("results"), failure).distinct().joinToString("\n\n"),
            kind = kind, status = compactionInfo?.status ?: item.string("status"), startedAt = item.optionalText("startedAt"),
            completedAt = item.optionalText("completedAt"), runId = item.optionalText("runId"), ordinal = item.ordinal(),
            runAttemptId = resolveAttempt(item), nodeId = item.optionalText("nodeId"), providerTurnId = item.optionalText("providerTurnId"),
            parentItemId = item.optionalText("parentItemId"),
            input = when {
                htmlRender != null -> null
                kind == "subagent" -> item.detailText("input") ?: item.detailText("prompt")
                else -> item.detailText("input") ?: item.detailText("pattern") ?: item.detailText("patterns")
            },
            output = output, exitCode = (item["exitCode"] as? JsonPrimitive)?.intOrNull,
            outputIndicatesFailure = (item["outputIndicatesFailure"] as? JsonPrimitive)?.booleanOrNull,
            outputOmitted = (item["outputOmitted"] as? JsonPrimitive)?.booleanOrNull == true,
            detailsOmitted = fileDetailsOmitted(item),
            fileName = item.optionalText("fileName"), diffStr = item.detailText("diffStr") ?: item.objects("changes").mapNotNull { it.detailText("diffStr") }.takeIf { it.isNotEmpty() }?.joinToString("\n\n"),
            oldStr = item.detailText("oldStr"), newStr = item.detailText("newStr"),
            searchResults = item.detailText("results"), failure = failure,
            sourceThreadId = item.optionalText("sourceThreadId"), sourceItemId = item.optionalText("sourceItemId"),
            images = images, htmlRender = htmlRender,
            subagentId = if (kind == "subagent") item.optionalText("subagentId") else null,
            subagentDriver = if (kind == "subagent") item.optionalText("driver") else null,
            subagentChildThreadId = if (kind == "subagent") item.optionalText("childThreadId") else null,
            updatedAt = item.optionalText("updatedAt"),
            noticeLevel = if (kind == "system_notice") item.optionalText("level") else null,
            detailTruncated = notificationDetailTruncated(item),
            mcpSignIn = mcpSignInTarget(kind, item, projection.obj("thread").optionalText("id")),
            handoffRequest = if (kind == "handoff_request") handoffRequest(item, projection.obj("thread").string("id"), item.optionalText("_trefoilVisibility")) else null,
            secretRequest = if (kind == "secret_request") secretRequest(item, projection.obj("thread").string("id"), item.optionalText("_trefoilVisibility")) else null,
            linkRequest = if (kind == "link_request") linkRequest(item, projection.obj("thread").string("id"), item.optionalText("_trefoilVisibility")) else null,
            feedbackRequest = if (kind == "feedback_request") feedbackRequest(item, projection.obj("thread").string("id"), item.optionalText("_trefoilVisibility")) else null,
            answeredUserInput = if (kind == "user_input_request") answeredUserInput(item) else null,
            todoList = if (kind == "todo_list") parseTodoListItem(item) else null,
            structuredFailure = if (kind == "error") parseStructuredFailure(item) else null,
            compactionInfo = compactionInfo,
            contextHandoff = if (kind == "handoff") parseContextHandoffInfo(item) else null,
            threadJump = if (kind == "thread_created" || kind == "fork") parseThreadJumpInfo(kind, item) else null,
            unresponsiveAt = if (kind == "run_interrupt_request") item.optionalText("unresponsiveAt") else null,
        )
    }
}

private fun parseTodoListItem(item: JsonObject): TodoListItem? {
    val steps = item.objects("steps").mapNotNull { step ->
        val text = step.optionalText("text") ?: return@mapNotNull null
        val id = step.optionalText("id") ?: text
        val status = step.optionalText("status") ?: "pending"
        val durationMs = (step["durationMs"] as? JsonPrimitive)?.longOrNull
        TodoStep(id = id, text = text, status = status, durationMs = durationMs)
    }
    if (steps.isEmpty()) return null
    return TodoListItem(
        planId = item.optionalText("planId") ?: item.string("id"),
        steps = steps,
        explanation = item.optionalText("explanation"),
    )
}

private fun parseStructuredFailure(item: JsonObject): StructuredFailure? {
    val failureObj = item["failure"] as? JsonObject ?: return null
    val message = failureObj.optionalText("message") ?: return null
    val retryObj = item["retry"] as? JsonObject
    return StructuredFailure(
        failureClass = failureObj.optionalText("class") ?: "unknown",
        message = message,
        code = failureObj.optionalText("code"),
        retryable = (failureObj["retryable"] as? JsonPrimitive)?.booleanOrNull,
        resetAt = failureObj.optionalText("resetAt"),
        verificationUrl = failureObj.optionalText("verificationUrl"),
        retryAttempt = (retryObj?.get("attempt") as? JsonPrimitive)?.intOrNull,
        retryMaxAttempts = (retryObj?.get("maxAttempts") as? JsonPrimitive)?.intOrNull,
        retryDelayMs = (retryObj?.get("retryDelayMs") as? JsonPrimitive)?.longOrNull,
    )
}

private fun parseCompactionStatus(item: JsonObject): String {
    val raw = item.optionalText("status")?.trim()?.lowercase()
    return when {
        raw == "running" || raw == "in_progress" || raw == "in-progress" -> "running"
        !raw.isNullOrEmpty() -> raw
        item.optionalBoolean("isRunning") == true -> "running"
        else -> "completed"
    }
}

private fun parseCompactionInfo(item: JsonObject): CompactionInfo {
    val summary = item.optionalText("summary")
        ?: item.optionalText("detail")
        ?: (item["error"] as? JsonObject)?.optionalText("message")
        ?: item.detailText("error")
        ?: item.optionalText("message")
        ?: (item["failure"] as? JsonObject)?.optionalText("message")
        ?: item.detailText("failure")
    return CompactionInfo(
        driver = item.optionalText("driver"),
        summary = summary,
        beforeTokenCount = (item["beforeTokenCount"] as? JsonPrimitive)?.intOrNull,
        afterTokenCount = (item["afterTokenCount"] as? JsonPrimitive)?.intOrNull,
        status = parseCompactionStatus(item),
        title = item.optionalText("title"),
    )
}

private fun parseContextHandoffInfo(item: JsonObject): ContextHandoffInfo = ContextHandoffInfo(
    toModel = item.optionalText("toModel"),
    strategy = item.optionalText("strategy"),
    summary = item.optionalText("summary"),
)

private fun parseThreadJumpInfo(kind: String, item: JsonObject): ThreadJumpInfo? {
    val targetThreadId = item.optionalText("targetThreadId") ?: return null
    return ThreadJumpInfo(
        targetThreadId = targetThreadId,
        targetModel = item.optionalText("targetModel"),
        isFork = kind == "fork",
    )
}

private fun normalizeViewedImagePath(raw: String): String? {
    val value = raw.trim()
    val path = try {
        if (value.startsWith("file:", ignoreCase = true)) java.net.URI(value).takeIf { it.scheme.equals("file", ignoreCase = true) && it.rawAuthority == null && it.rawQuery == null && it.rawFragment == null }?.path
        else value
    } catch (_: Exception) { null } ?: return null
    if (!path.startsWith('/') || path.startsWith("//") || path.length > 1024 || path.any { it.isISOControl() || it == '\\' } || path.split('/').any { it == "." || it == ".." } || imageMime(path) == null) return null
    return path
}

private fun imageMime(path: String): String? = when (path.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"; else -> null
}
