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

private val COMPAT_ACTION_STATUSES = setOf("graceful", "unsupported", "broken")
private val TERMINAL_THREAD_STATUSES = setOf("idle", "completed", "interrupted", "failed", "cancelled", "rolled_back")
private val NON_HOLDING_BACKGROUND_KINDS = setOf("command", "monitor")
private val HYDRATE_METADATA_KEYS = setOf(
    "id", "threadId", "runId", "nodeId", "providerThreadId", "providerTurnId", "nativeItemRef",
    "parentItemId", "ordinal", "status", "title", "startedAt", "completedAt", "updatedAt", "sourceThreadId", "sourceItemId",
)
private val HYDRATE_IDENTITY_KEYS = listOf(
    "type", "sourceThreadId", "sourceItemId", "runId", "nodeId", "providerTurnId", "status",
    "startedAt", "completedAt", "updatedAt", "input", "fileName", "outputRevision", "revision", "viewedImagePath", "toolName",
)
private val FILE_DETAIL_KEYS = listOf("diffStr", "oldStr", "newStr")
private val MESSAGE_ITEM_TYPES = setOf("user_message", "assistant_message")
private val TOOL_IMAGE_REVISION_FIELDS = listOf(
    "status", "startedAt", "completedAt", "updatedAt", "input", "viewedImagePath", "output", "outputRevision", "revision",
)
private val TOOL_PRIMARY_KEYS = listOf("input", "text", "markdown", "fileName", "pattern", "patterns", "message", "reason")
private val NOTIFICATION_PRIMARY_KEYS = TOOL_PRIMARY_KEYS + "detail"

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
    val compatNeedsAction = compatStatus in COMPAT_ACTION_STATUSES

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
        versionAdvisory = providerVersionAdvisory(provider["versionAdvisory"]),
        updateState = providerUpdateState(provider["updateState"]),
        latestVersionCompatibility = ((provider["compatibilityAdvisory"] as? JsonObject)?.get("latestVersionStatus") as? JsonPrimitive)
            ?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() },
        status = provider.optionalText("status"),
        installed = installed,
        availability = availability,
        canListNativeSessions = (provider["nativeSessions"] as? JsonObject)?.optionalBoolean("canList") == true,
        canConfigureAcp = provider.optionalBoolean("configurableProviders") == true,
        canLogoutAcp = auth?.optionalBoolean("canLogout") == true && driver == "acpRegistry" && (provider["setup"] as? JsonObject)?.optionalBoolean("canAuthenticate") != true,
        pendingAcpLoginId = (auth?.get("action") as? JsonObject)?.optionalText("elicitationId"),
        supportsTextGeneration = provider.optionalBoolean("supportsTextGeneration") != false,
        investigatesCheckout = provider.optionalBoolean("investigatesCheckout") != false,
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

    // Pre-index turns by runAttemptId (matching maxByOrNull tie-breaking: first max ordinal wins).
    val latestTurnByAttempt = HashMap<String, Pair<Int, String?>>(turns.size * 2)
    for (turn in turns) {
        val attemptId = turn.string("runAttemptId")
        val ord = turn.ordinal() ?: 0
        val existing = latestTurnByAttempt[attemptId]
        if (existing == null || ord > existing.first) {
            latestTurnByAttempt[attemptId] = ord to turn.optionalText("status")
        }
    }
    // Pre-index sessions by providerInstanceId (matching lastOrNull: last wins).
    val lastSessionByInstanceId = HashMap<String, JsonObject>(sessions.size * 2)
    for (session in sessions) {
        val instanceId = session.optionalText("providerInstanceId") ?: continue
        lastSessionByInstanceId[instanceId] = session
    }
    // Pre-index runs that already emitted a non-user provider turn item.
    val runsWithNonUserTurnItem = HashSet<String>(runs.size * 2)
    for (item in turnItems) {
        val runId = item.optionalText("runId") ?: continue
        if (item.optionalText("providerTurnId") != null && item.string("type") != "user_message") {
            runsWithNonUserTurnItem.add(runId)
        }
    }

    return runs.map { run ->
        conversationRun(run, latestTurnByAttempt, lastSessionByInstanceId, runsWithNonUserTurnItem, threadId)
            .copy(presentedAsLatest = run.string("id") == presentedLatestId)
    }
}

private fun conversationRun(
    run: JsonObject,
    latestTurnByAttempt: Map<String, Pair<Int, String?>>,
    lastSessionByInstanceId: Map<String, JsonObject>,
    runsWithNonUserTurnItem: Set<String>,
    threadId: String?,
): ConversationRun {
    val runId = run.string("id")
    val runStatus = run.string("status")
    val providerInstanceId = run.optionalText("providerInstanceId")
    val turnStatus = if (runStatus in ACTIVITY_RUN_STATUSES) {
        run.optionalText("activeAttemptId")?.let { latestTurnByAttempt[it]?.second }
    } else null
    val turnEnded = turnStatus != null && turnStatus != "pending" && turnStatus != "running"
    val session = providerInstanceId?.let { lastSessionByInstanceId[it] }
    val startupPhase = session?.let { candidate ->
        val phaseThreadId = candidate.optionalText("startupPhaseThreadId")
        if (phaseThreadId == null || phaseThreadId == threadId) candidate.optionalText("startupPhase") else null
    }
    val isProviderStarting = when {
        turnStatus == null -> runStatus in PROVIDER_STARTING_RUN_STATUSES
        turnStatus == "pending" || turnStatus == "running" -> startupPhase != null && runId !in runsWithNonUserTurnItem
        else -> false
    }
    val modelSelection = run.obj("modelSelection")
    return ConversationRun(
        id = runId, status = runStatus, ordinal = run.ordinal(),
        requestedAt = run.optionalText("requestedAt"), startedAt = run.optionalText("startedAt"),
        completedAt = run.optionalText("completedAt"), workStartedAt = run.optionalText("workStartedAt"),
        activeAttemptId = run.optionalText("activeAttemptId"), userMessageId = run.optionalText("userMessageId"),
        providerInstanceId = providerInstanceId,
        modelInstanceId = modelSelection.optionalText("instanceId") ?: modelSelection.optionalText("provider"),
        model = modelSelection.optionalText("model"),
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
        selectionOptions = selectionOptions(selection),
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

/** `modelSelection.options` by option id; malformed entries are dropped. */
private fun selectionOptions(selection: JsonObject): Map<String, String> = selection.objects("options").mapNotNull { option ->
    val id = option.optionalText("id") ?: return@mapNotNull null
    val value = (option["value"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    id to value
}.toMap()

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
                    value.string("status") in TERMINAL_THREAD_STATUSES
            },
        lastVisitedAt = value.optionalText("lastVisitedAt") ?: value.optionalText("visitedAt"),
        lastVisitedAtPresent = "lastVisitedAt" in value,
        latestRunQuiet = value.jsonLiteralTrue("latestRunQuiet"),
        lastResultAt = value.optionalText("lastResultAt"),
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
        modelOptions = selectionOptions(value.obj("modelSelection")),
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
        modelOptions = if (hasModelSelection) selectionOptions(modelSelection!!) else existing.modelOptions,
        modelInstanceId = if (hasModelSelection) (modelSelection!!.optionalText("instanceId") ?: modelSelection.optionalText("provider")) else existing.modelInstanceId,
        blockedOnThreadWait = if ("blockedOnThreadWait" in patch) (patch["blockedOnThreadWait"] as? JsonPrimitive)?.booleanOrNull else existing.blockedOnThreadWait,
        activityRunStatus = if ("activityRunStatus" in patch) patch.optionalText("activityRunStatus") else existing.activityRunStatus,
        activityRunStatusPresent = if ("activityRunStatus" in patch) true else existing.activityRunStatusPresent,
        snoozedUntil = if ("snoozedUntil" in patch) patch.optionalText("snoozedUntil") else existing.snoozedUntil,
        unsettledAt = if ("unsettledAt" in patch) patch.optionalText("unsettledAt") else existing.unsettledAt,
        latestRunRequestedAt = if ("latestRunRequestedAt" in patch) patch.optionalText("latestRunRequestedAt") else existing.latestRunRequestedAt,
        latestRunCompletedAt = if ("latestRunCompletedAt" in patch) patch.optionalText("latestRunCompletedAt") else existing.latestRunCompletedAt,
        lastVisitedAt = if ("lastVisitedAt" in patch || "visitedAt" in patch) patch.optionalText("lastVisitedAt") ?: patch.optionalText("visitedAt") else existing.lastVisitedAt,
        lastVisitedAtPresent = if ("lastVisitedAt" in patch) true else existing.lastVisitedAtPresent,
        latestRunQuiet = if ("latestRunQuiet" in patch) patch.jsonLiteralTrue("latestRunQuiet") else existing.latestRunQuiet,
        lastResultAt = if ("lastResultAt" in patch) patch.optionalText("lastResultAt") else existing.lastResultAt,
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
private val PROJECT_LUCIDE_ICON_NAME = Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$")

/** Parses T3 `ProjectIconOverride` (`emoji` | `lucide` | `monogram`); returns null when invalid. */
internal fun threadGroupIcon(value: JsonElement?): ThreadGroupIcon? {
    val obj = value as? JsonObject ?: return null
    return when (obj.trimmedString("kind")) {
        "emoji" -> {
            val emoji = obj.trimmedString("emoji")?.takeIf { it.length <= 32 } ?: return null
            ThreadGroupIcon(kind = "emoji", emoji = emoji)
        }
        "lucide" -> {
            val color = obj.trimmedString("color")?.takeIf { it in THREAD_GROUP_ICON_COLOR_SET } ?: return null
            // Legacy monogram carried on lucide objects migrates to kind="monogram" (mirrors T3 `fromLegacyMonogram`).
            val legacyMonogram = (obj.trimmedString("monogramText") ?: obj.trimmedString("monogram"))?.takeIf { it.length <= 32 }
            if (legacyMonogram != null) {
                return ThreadGroupIcon(kind = "monogram", text = legacyMonogram, color = color)
            }
            val name = obj.trimmedString("name")?.takeIf { it.length <= 64 && PROJECT_LUCIDE_ICON_NAME.matches(it) } ?: return null
            ThreadGroupIcon(kind = "lucide", name = name, color = color)
        }
        "monogram" -> {
            val text = obj.trimmedString("text")?.takeIf { it.length <= 32 } ?: return null
            val color = obj.trimmedString("color")?.takeIf { it in THREAD_GROUP_ICON_COLOR_SET } ?: return null
            ThreadGroupIcon(kind = "monogram", text = text, color = color)
        }
        else -> null
    }
}

/** T3 `ThreadGroup` (`{id, name, icon?}`); null when absent, null, or outside the contract's bounds. */
internal fun threadGroup(value: JsonElement?): ThreadGroup? {
    val group = value as? JsonObject ?: return null
    val id = group.trimmedString("id")?.takeIf { it.length <= 64 && THREAD_GROUP_ID.matches(it) } ?: return null
    val name = group.trimmedString("name")?.takeIf { it.length <= 80 && it.none(Char::isISOControl) } ?: return null
    return ThreadGroup(id = id, name = name, icon = threadGroupIcon(group["icon"]))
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
        task.optionalText("kind") !in NON_HOLDING_BACKGROUND_KINDS
}

internal fun rowPosition(row: JsonObject): Int = (row["position"] as? JsonPrimitive)?.intOrNull ?: Int.MAX_VALUE

/** One `visibleTurnItems` row as [presentationItems] shows it; null for a row without an item. */
internal fun presentationItem(row: JsonObject): JsonObject? = presentationItemFromVisibleRow(row)

internal fun presentationItemFromVisibleRow(row: JsonObject): JsonObject? {
    val item = row["item"] as? JsonObject ?: return null
    return JsonObject(item + listOfNotNull(
        row["position"]?.let { "ordinal" to it },
        row["sourceThreadId"]?.let { "sourceThreadId" to it },
        row["sourceItemId"]?.let { "sourceItemId" to it },
        row["visibility"]?.let { "_trefoilVisibility" to it },
        item["id"]?.let { "id" to it } ?: row["sourceItemId"]?.let { "id" to it },
    ).toMap())
}

/** Projected position spans inherited and local items; native ordinals do not. */
internal fun presentationItems(projection: JsonObject): List<JsonObject> {
    if (projection["visibleTurnItems"] !is JsonArray) return projection.objects("turnItems")
    return projection.objects("visibleTurnItems")
        .sortedBy(::rowPosition)
        .mapNotNull(::presentationItem)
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
internal fun activityDetailsOmitted(item: JsonObject): Boolean = !item.jsonLiteralTrue("outputExpired") && detailsWithheld(item)

private fun detailsWithheld(item: JsonObject): Boolean =
    (item["outputOmitted"] as? JsonPrimitive)?.booleanOrNull == true || fileDetailsOmitted(item) || notificationDetailTruncated(item)

private fun hydrateActivityItem(item: JsonObject, fullItem: JsonObject): JsonObject {
    // Detail reads expand summarized input; retain its wire identity, including absent vs null.
    val compactInput = item["_trefoilCompactInput"] as? JsonObject ?: JsonObject(item.filterKeys { it == "input" })
    // The full read is untruncated; drop the snapshot's flag unless the reply repeats it.
    // The item as the stream sent it, so a persisted window drops the fetched body ([withoutFetchedDetails]).
    val base = item["_trefoilBase"] as? JsonObject ?: item
    return JsonObject(item.filterKeys { it != "detailTruncated" && it != "outputExpired" } + fullItem.filterKeys { it !in HYDRATE_METADATA_KEYS } + mapOf(
        "outputOmitted" to JsonPrimitive(false), "_trefoilDetailsLoaded" to JsonPrimitive(true),
        "_trefoilCompactInput" to compactInput, "_trefoilBase" to base,
    ))
}

/** Replace only the fetched body; position, execution identity and current lifecycle remain authoritative. */
internal fun hydrateActivityProjection(projection: JsonObject, itemId: String, fullItem: JsonObject): JsonObject {
    return JsonObject(projection + buildMap {
        (projection["visibleTurnItems"] as? JsonArray)?.let { rows ->
            put("visibleTurnItems", JsonArray(rows.map { element ->
                val row = element as? JsonObject ?: return@map element
                val item = row["item"] as? JsonObject ?: return@map row
                if (item.string("id") == itemId) JsonObject(row + ("item" to hydrateActivityItem(item, fullItem))) else row
            }))
        }
        (projection["turnItems"] as? JsonArray)?.let { items ->
            put("turnItems", JsonArray(items.map { element ->
                val item = element as? JsonObject ?: return@map element
                if (item.string("id") == itemId) hydrateActivityItem(item, fullItem) else item
            }))
        }
    })
}

/** [itemId] once `orchestration.getTurnItem` answered with no item: its body is no longer available (T3 `unavailable`). */
internal fun expireActivityProjection(projection: JsonObject, itemId: String): JsonObject =
    hydrateActivityProjection(projection, itemId, JsonObject(mapOf("outputExpired" to JsonPrimitive(true))))

/**
 * [projection] with every body read by `orchestration.getTurnItem` ([hydrateActivityProjection]) put back to the item the
 * stream sent: what the thread's window holds, for the disk cache. The same instance when nothing was fetched.
 */
internal fun withoutFetchedDetails(projection: JsonObject): JsonObject {
    fun base(item: JsonObject) = item["_trefoilBase"] as? JsonObject
    val rows = projection["visibleTurnItems"] as? JsonArray
    val items = projection["turnItems"] as? JsonArray
    val fetched = rows.orEmpty().any { ((it as? JsonObject)?.get("item") as? JsonObject)?.let(::base) != null } ||
        items.orEmpty().any { (it as? JsonObject)?.let(::base) != null }
    if (!fetched) return projection
    return JsonObject(projection + buildMap {
        rows?.let { put("visibleTurnItems", JsonArray(it.map { element ->
            val row = element as? JsonObject ?: return@map element
            val item = row["item"] as? JsonObject ?: return@map row
            base(item)?.let { original -> JsonObject(row + ("item" to original)) } ?: row
        })) }
        items?.let { put("turnItems", JsonArray(it.map { element -> (element as? JsonObject)?.let(::base) ?: element })) }
    })
}

/** File bodies are stripped without a wire omission flag; a local marker remembers explicit reads. */
internal fun fileDetailsOmitted(item: JsonObject): Boolean = item.string("type") == "file_change" &&
    (item["_trefoilDetailsLoaded"] as? JsonPrimitive)?.booleanOrNull != true &&
    FILE_DETAIL_KEYS.none { item[it] is JsonPrimitive && item[it] != JsonNull } &&
    item.objects("changes").none { change -> FILE_DETAIL_KEYS.any { change[it] is JsonPrimitive && change[it] != JsonNull } }

private fun JsonObject.optionalNonNegativeInt(vararg keys: String): Int? {
    for (k in keys) {
        val v = (get(k) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        if (v != null && v >= 0) return v
    }
    return null
}

private fun extractWireFileChangeCounts(item: JsonObject, changes: List<JsonObject>): Pair<Int, Int>? {
    val directAdd = item.optionalNonNegativeInt("additions", "addedLines", "_trefoilAdditions")
    val directDel = item.optionalNonNegativeInt("deletions", "removedLines", "_trefoilDeletions")
    if (directAdd != null || directDel != null) {
        val a = directAdd ?: 0
        val d = directDel ?: 0
        if (a + d > 0) return a to d
    }
    if (changes.isEmpty()) return null
    var totalAdd = 0
    var totalDel = 0
    for (change in changes) {
        val cAdd = change.optionalNonNegativeInt("additions", "addedLines")
        val cDel = change.optionalNonNegativeInt("deletions", "removedLines")
        if (cAdd != null || cDel != null) {
            totalAdd += cAdd ?: 0
            totalDel += cDel ?: 0
            continue
        }
        val diffCounts = parseUnifiedDiffLineCounts(change.normalizedDetailText("diffStr"))
        if (diffCounts != null) {
            totalAdd += diffCounts.first
            totalDel += diffCounts.second
            continue
        }
        val pairCounts = textPairLineDelta(
            change.normalizedDetailText("oldStr"),
            change.normalizedDetailText("newStr"),
        )
        if (pairCounts != null) {
            totalAdd += pairCounts.first
            totalDel += pairCounts.second
        }
    }
    return if (totalAdd + totalDel > 0) totalAdd to totalDel else null
}

// Keep only per-path counts across a compact refresh, never the original patch bodies.
private fun batchStats(item: JsonObject, changes: List<JsonObject>): List<CheckpointFile>? {
    val rows = if (changes.size > 1) changes else item.objects("_trefoilBatchStats")
    if (rows.isEmpty() && item["_trefoilBatchStats"] == null) return null
    val commonPath = item.optionalText("fileName")?.takeIf {
        rows.none { row -> row.optionalText("fileName") != null || row.optionalText("path") != null }
    }
    return rows.mapNotNull { row ->
        val path = row.optionalText("fileName") ?: row.optionalText("path") ?: commonPath ?: return@mapNotNull null
        val counts = extractWireFileChangeCounts(row, listOf(row)) ?: return@mapNotNull null
        CheckpointFile(path, "modified", counts.first, counts.second)
    }
}

private fun extractRetainableFileStats(item: JsonObject): Pair<Int, Int>? {
    if (item.string("type") != "file_change") return null
    val status = item.string("status")
    if (status in setOf("error", "failed", "failure", "declined", "stopped", "interrupted", "cancelled", "canceled")) return null
    if ((item["outputIndicatesFailure"] as? JsonPrimitive)?.booleanOrNull == true) return null
    val failure = (item["failure"] as? JsonObject)?.optionalText("message") ?: item.normalizedDetailText("failure")
    if (!failure.isNullOrBlank()) return null
    val output = item.normalizedDetailText("output")
    if (toolTextIndicatesEditFailure(output)) return null
    val diffDirect = item.normalizedDetailText("diffStr")
    if (toolTextIndicatesEditFailure(diffDirect)) return null
    parseUnifiedDiffLineCounts(diffDirect)?.let { return it }
    parseToolOutputLineCounts(output)?.let { return it }
    extractWireFileChangeCounts(item, item.objects("changes"))?.let { return it }
    textPairLineDelta(item.normalizedDetailText("oldStr"), item.normalizedDetailText("newStr"))?.let { return it }
    parseToolInputLineCounts(item.normalizedDetailText("input"))?.let { return it }
    return null
}

private fun JsonObject.hasRetainableFileStatsCandidate(): Boolean =
    string("type") == "file_change" && (
        !fileDetailsOmitted(this) ||
            this["_trefoilAdditions"] is JsonPrimitive ||
            this["_trefoilDeletions"] is JsonPrimitive ||
            this["input"] is JsonPrimitive ||
            this["output"] is JsonPrimitive
        )

private fun hasLoadedOrStatBearingActivity(projection: JsonObject): Boolean {
    val rows = projection["visibleTurnItems"] as? JsonArray
    if (rows != null) {
        for (i in 0 until rows.size) {
            val item = (rows[i] as? JsonObject)?.get("item") as? JsonObject ?: continue
            if (item.detailsLoaded() || item.hasRetainableFileStatsCandidate()) return true
        }
        return false
    }
    val items = projection["turnItems"] as? JsonArray ?: return false
    for (i in 0 until items.size) {
        val item = items[i] as? JsonObject ?: continue
        if (item.detailsLoaded() || item.hasRetainableFileStatsCandidate()) return true
    }
    return false
}

/** Keep fetched bodies (and lightweight line counts of stripped `file_change` items) while the server repeats the same revision. */
internal fun retainHydratedActivities(incoming: JsonObject, previous: JsonObject): JsonObject {
    // Most refreshes have no fetched bodies to keep: a zero-allocation scan skips materializing either projection's rows.
    if (!hasLoadedOrStatBearingActivity(previous)) return incoming
    val prevItems = presentationItems(previous)
    val candidates = prevItems.filter { it.detailsLoaded() || it.hasRetainableFileStatsCandidate() }
    if (candidates.isEmpty()) return incoming
    val incomingItems = presentationItems(incoming).associateBy { it.string("id") }
    val hydratedById = HashMap<String, JsonObject>(candidates.size * 2)
    val retainedBatch = mutableMapOf<String, JsonArray>()
    val retainedStatsById = HashMap<String, Pair<Int, Int>>(candidates.size)
    for (old in candidates) {
        val id = old.string("id")
        val current = incomingItems[id] ?: continue
        if (old.detailsLoaded()) {
            val compactInput = old["_trefoilCompactInput"] as? JsonObject ?: old
            if (HYDRATE_IDENTITY_KEYS.all { (if (it == "input") compactInput else old)[it] == current[it] } &&
                // A body read before the server deleted it stays readable.
                (activityDetailsOmitted(current) || current.jsonLiteralTrue("outputExpired"))
            ) {
                hydratedById[id] = old
            }
        } else if (current.string("type") == "file_change" &&
            fileDetailsOmitted(current) &&
            old["status"] == current["status"] &&
            old["updatedAt"] == current["updatedAt"] &&
            extractRetainableFileStats(current) == null
        ) {
            extractRetainableFileStats(old)?.let {
                retainedStatsById[id] = it
                batchStats(old, old.objects("changes"))?.let { files ->
                    retainedBatch[id] = JsonArray(files.map { file ->
                        buildJsonObject {
                            put("path", file.path)
                            put("additions", file.additions)
                            put("deletions", file.deletions)
                        }
                    })
                }
            }
        }
    }
    if (hydratedById.isEmpty() && retainedStatsById.isEmpty()) return incoming
    fun mergeItem(item: JsonObject): JsonObject? {
        val id = item.string("id")
        hydratedById[id]?.let { return hydrateActivityItem(item, it) }
        retainedStatsById[id]?.let { (add, del) ->
            return JsonObject(
                item + mapOf(
                    "_trefoilAdditions" to JsonPrimitive(add),
                    "_trefoilDeletions" to JsonPrimitive(del),
                ) + retainedBatch[id]?.let { mapOf("_trefoilBatchStats" to it) }.orEmpty(),
            )
        }
        return null
    }
    val updates = buildMap<String, JsonElement> {
        (incoming["visibleTurnItems"] as? JsonArray)?.let { rows ->
            var changed = false
            val mapped = rows.map { element ->
                val row = element as? JsonObject ?: return@map element
                val item = row["item"] as? JsonObject ?: return@map row
                val merged = mergeItem(item) ?: return@map row
                changed = true
                JsonObject(row + ("item" to merged))
            }
            if (changed) put("visibleTurnItems", JsonArray(mapped))
        }
        (incoming["turnItems"] as? JsonArray)?.let { items ->
            var changed = false
            val mapped = items.map { element ->
                val item = element as? JsonObject ?: return@map element
                val merged = mergeItem(item) ?: return@map item
                changed = true
                merged
            }
            if (changed) put("turnItems", JsonArray(mapped))
        }
    }
    return if (updates.isEmpty()) incoming else JsonObject(incoming + updates)
}

private data class NodeAncestry(val rootNodeId: String, val parentNodeId: String?)

/**
 * Indexed attempt ancestry lookup for one projection. Holds only extracted string ids (no [JsonObject] references)
 * so [attemptResolver] can safely reuse one instance across [conversationMessages] and [toolActivities].
 */
internal class AttemptResolver(projection: JsonObject) {
    private val byRootNode: Map<String, Pair<String, String>>
    private val runIdByAttemptId: Map<String, String>
    private val nodesById: Map<String, NodeAncestry>
    private val attemptByTurnId: Map<String, String>

    init {
        val attempts = projection.objects("attempts")
        val rootMap = HashMap<String, Pair<String, String>>(attempts.size * 2)
        val idMap = HashMap<String, String>(attempts.size * 2)
        for (attempt in attempts) {
            val id = attempt.string("id")
            val runId = attempt.string("runId")
            idMap[id] = runId
            val rootNodeId = attempt.optionalText("rootNodeId")
            if (rootNodeId != null) {
                val optionalId = attempt.optionalText("id")
                if (optionalId != null) rootMap[rootNodeId] = runId to optionalId
                else rootMap.remove(rootNodeId)
            }
        }
        byRootNode = rootMap
        runIdByAttemptId = idMap

        val nodes = projection.objects("nodes")
        val nodeMap = HashMap<String, NodeAncestry>(nodes.size * 2)
        for (node in nodes) {
            nodeMap[node.string("id")] = NodeAncestry(
                rootNodeId = node.string("rootNodeId"),
                parentNodeId = node.optionalText("parentNodeId"),
            )
        }
        nodesById = nodeMap

        val turns = projection.objects("providerTurns")
        val turnMap = HashMap<String, String>(turns.size * 2)
        for (turn in turns) {
            val id = turn.string("id")
            val runAttemptId = turn.optionalText("runAttemptId")
            if (runAttemptId != null) turnMap[id] = runAttemptId else turnMap.remove(id)
        }
        attemptByTurnId = turnMap
    }

    fun resolve(item: JsonObject): String? {
        val runId = item.optionalText("runId") ?: return null
        var nodeId = item.optionalText("nodeId")
        var firstVisited: String? = null
        var visited: HashSet<String>? = null
        while (nodeId != null) {
            if (firstVisited == null) {
                firstVisited = nodeId
            } else if (visited == null) {
                if (nodeId == firstVisited) break
                visited = HashSet<String>(4).apply { add(firstVisited); add(nodeId) }
            } else if (!visited.add(nodeId)) {
                break
            }
            byRootNode[nodeId]?.takeIf { it.first == runId }?.let { return it.second }
            val node = nodesById[nodeId] ?: break
            byRootNode[node.rootNodeId]?.takeIf { it.first == runId }?.let { return it.second }
            nodeId = node.parentNodeId
        }
        val attemptId = attemptByTurnId[item.string("providerTurnId")] ?: return null
        return attemptId.takeIf { runIdByAttemptId[it] == runId }
    }
}

private class CachedAttemptResolver(
    val projectionRef: java.lang.ref.WeakReference<JsonObject>,
    val resolver: AttemptResolver,
)

private val lastAttemptResolver = ThreadLocal<CachedAttemptResolver>()

/** Match mobile's node ancestry resolution; shares one indexed [AttemptResolver] per projection instance on the current thread. */
internal fun attemptResolver(projection: JsonObject): AttemptResolver {
    val cached = lastAttemptResolver.get()
    if (cached != null && cached.projectionRef.get() === projection) {
        return cached.resolver
    }
    val resolver = AttemptResolver(projection)
    lastAttemptResolver.set(CachedAttemptResolver(java.lang.ref.WeakReference(projection), resolver))
    return resolver
}

internal fun syntheticMessageFromTurnItem(item: JsonObject): JsonObject = buildJsonObject {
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

internal fun projectConversationMessage(
    message: JsonObject,
    item: JsonObject?,
    freshContext: Boolean,
    runAttemptId: String?,
): ConversationMessage {
    val messageId = message.string("id")
    val role = message.string("role")
    val runId = message.optionalText("runId") ?: item?.optionalText("runId")
    val notification = (message["notification"] as? JsonObject) ?: (item?.get("notification") as? JsonObject)
    val resolvedText = message.string("text")
        .ifBlank { item?.string("text").orEmpty() }
        .ifBlank {
            listOfNotNull(notification?.optionalText("summary"), notification?.optionalText("detail"))
                .joinToString("\n\n")
        }
    return ConversationMessage(
        id = messageId, role = role, text = resolvedText,
        streaming = (message["streaming"] as? JsonPrimitive)?.booleanOrNull == true,
        createdAt = message.optionalText("createdAt"), updatedAt = message.optionalText("updatedAt"),
        runId = runId, ordinal = item?.ordinal(),
        nodeId = item?.optionalText("nodeId"), providerTurnId = item?.optionalText("providerTurnId"),
        runAttemptId = runAttemptId,
        inputIntent = message.optionalText("inputIntent") ?: item?.optionalText("inputIntent"),
        phase = item?.takeIf { it.string("type") == "assistant_message" }?.optionalText("phase"),
        itemStatus = item?.takeIf { it.string("type") == "user_message" }?.optionalText("status"),
        asyncDelivery = item?.takeIf { it.string("type") == "assistant_message" }?.optionalText("delivery") == "async",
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

/** [items] is [presentationItems] of [projection], passed in when the caller already built it. */
internal fun conversationMessages(
    projection: JsonObject,
    items: List<JsonObject> = presentationItems(projection),
    resolver: AttemptResolver = attemptResolver(projection),
): List<ConversationMessage> {
    val runs = projection.objects("runs")
    val runsById = runs.associateBy { it.string("id") }
    val runsByUserMessageId = runs.filter { it.optionalText("userMessageId") != null }.associateBy { it.string("userMessageId") }
    val messages = projection.objects("messages")
    val orderedPairs: List<Pair<JsonObject, JsonObject?>> = if (projection["visibleTurnItems"] is JsonArray) {
        val byId = messages.associateBy { it.string("id") }
        items.filter { it.string("type") in MESSAGE_ITEM_TYPES }.map { item ->
            val message = byId[item.string("messageId")] ?: syntheticMessageFromTurnItem(item)
            message to item
        }
    } else {
        val messageItems = items.filter { it.optionalText("messageId") != null }.associateBy { it.string("messageId") }
        messages.map { message -> message to messageItems[message.string("id")] }
    }
    return orderedPairs.map { (message, item) ->
        val messageId = message.string("id")
        val role = message.string("role")
        val runId = message.optionalText("runId") ?: item?.optionalText("runId")
        val matchedRun = runsByUserMessageId[messageId]
            ?: runId?.let { runsById[it] }?.takeIf { it.optionalText("userMessageId").let { uid -> uid == null || uid == messageId } }
        val freshContext = role == "user" && (
            (message["freshContext"] as? JsonPrimitive)?.booleanOrNull == true ||
                (item?.get("freshContext") as? JsonPrimitive)?.booleanOrNull == true ||
                (matchedRun?.get("freshContext") as? JsonPrimitive)?.booleanOrNull == true
            )
        projectConversationMessage(message, item, freshContext, item?.let(resolver::resolve))
    }
}

private fun findAttemptByRootNode(attempts: JsonArray?, rootNodeId: String): Pair<String, String>? {
    if (attempts == null) return null
    for (i in attempts.lastIndex downTo 0) {
        val attempt = attempts[i] as? JsonObject ?: continue
        if (attempt.optionalText("rootNodeId") == rootNodeId) {
            val optionalId = attempt.optionalText("id") ?: return null
            return attempt.string("runId") to optionalId
        }
    }
    return null
}

private fun findNodeAncestry(nodes: JsonArray?, nodeId: String): NodeAncestry? {
    if (nodes == null) return null
    for (i in nodes.lastIndex downTo 0) {
        val node = nodes[i] as? JsonObject ?: continue
        if (node.string("id") == nodeId) {
            return NodeAncestry(node.string("rootNodeId"), node.optionalText("parentNodeId"))
        }
    }
    return null
}

private fun findAttemptByTurnId(turns: JsonArray?, turnId: String): String? {
    if (turns == null) return null
    for (i in turns.lastIndex downTo 0) {
        val turn = turns[i] as? JsonObject ?: continue
        if (turn.string("id") == turnId) return turn.optionalText("runAttemptId")
    }
    return null
}

private fun findRunIdByAttemptId(attempts: JsonArray?, attemptId: String): String? {
    if (attempts == null) return null
    for (i in attempts.lastIndex downTo 0) {
        val attempt = attempts[i] as? JsonObject ?: continue
        if (attempt.string("id") == attemptId) return attempt.string("runId")
    }
    return null
}

/** Single-item equivalent of [AttemptResolver.resolve] without indexing all attempts, nodes and turns on every streaming frame. */
private fun resolveAttemptSingle(projection: JsonObject, item: JsonObject): String? {
    val runId = item.optionalText("runId") ?: return null
    val attempts = projection["attempts"] as? JsonArray
    var nodeId = item.optionalText("nodeId")
    if (nodeId != null) {
        val nodes = projection["nodes"] as? JsonArray
        var firstVisited: String? = null
        var visited: HashSet<String>? = null
        while (nodeId != null) {
            if (firstVisited == null) {
                firstVisited = nodeId
            } else if (visited == null) {
                if (nodeId == firstVisited) break
                visited = HashSet<String>(4).apply { add(firstVisited); add(nodeId) }
            } else if (!visited.add(nodeId)) {
                break
            }
            findAttemptByRootNode(attempts, nodeId)?.takeIf { it.first == runId }?.let { return it.second }
            val node = findNodeAncestry(nodes, nodeId) ?: break
            findAttemptByRootNode(attempts, node.rootNodeId)?.takeIf { it.first == runId }?.let { return it.second }
            nodeId = node.parentNodeId
        }
    }
    val attemptId = findAttemptByTurnId(projection["providerTurns"] as? JsonArray, item.string("providerTurnId")) ?: return null
    return attemptId.takeIf { findRunIdByAttemptId(attempts, it) == runId }
}

/**
 * Lightweight targeted message projection for [patchTextPresentation]: looks up only [messageIds] from the tail of
 * `messages` (streaming messages sit near the end) without indexing the full `messages` and `runs` arrays.
 * Returns null if any matched message record has a non-assistant role.
 */
internal fun patchAssistantConversationMessages(
    projection: JsonObject,
    items: List<JsonObject>,
    messageIds: Set<String>,
): List<ConversationMessage>? {
    if (messageIds.isEmpty()) return emptyList()
    val messagesArray = projection["messages"] as? JsonArray
    val matchedMessages = if (messagesArray != null) {
        HashMap<String, JsonObject>(messageIds.size * 2).also { map ->
            for (i in messagesArray.lastIndex downTo 0) {
                val msg = messagesArray[i] as? JsonObject ?: continue
                val id = msg.string("id")
                if (id in messageIds && id !in map) {
                    if (msg.string("role") != "assistant") return null
                    map[id] = msg
                    if (map.size == messageIds.size) break
                }
            }
        }
    } else emptyMap()
    if (items.isEmpty()) return emptyList()
    val result = ArrayList<ConversationMessage>(items.size)
    for (item in items) {
        if (item.string("type") !in MESSAGE_ITEM_TYPES) continue
        val message = matchedMessages[item.string("messageId")] ?: syntheticMessageFromTurnItem(item)
        if (message.string("role") != "assistant") return null
        // Assistant messages always have freshContext == false (see conversationMessages).
        result.add(projectConversationMessage(message, item, freshContext = false, runAttemptId = resolveAttemptSingle(projection, item)))
    }
    return result
}

/** Lightweight targeted activity projection for [patchTextPresentation] without building a full [AttemptResolver]. */
internal fun patchToolActivities(
    projection: JsonObject,
    items: List<JsonObject>,
): List<ToolActivity> {
    if (items.isEmpty()) return emptyList()
    val threadObj = projection.obj("thread")
    val threadIdOpt = threadObj.optionalText("id")
    val threadIdStr = threadObj.string("id")
    val result = ArrayList<ToolActivity>(items.size)
    for (item in items) {
        if (!isToolActivityItem(item)) continue
        result.add(projectToolActivity(item, threadIdOpt, threadIdStr, resolveAttemptSingle(projection, item)))
    }
    return result
}

/** Reads an already image-stripped JSON field as display text without re-walking [withoutImageData]. */
private fun JsonObject.normalizedDetailText(key: String): String? = when (val value = get(key)) {
    null, JsonNull -> null
    is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
    else -> value.toString()
}

/** Strips inline image payloads from each field of [item], returning [item] unchanged with zero allocation when none exist. */
private fun withoutImageDataFields(item: JsonObject): JsonObject {
    var changed = false
    var result: LinkedHashMap<String, JsonElement>? = null
    for ((k, v) in item) {
        val stripped = withoutImageData(v)
        if (!changed && stripped !== v) {
            changed = true
            result = LinkedHashMap<String, JsonElement>(item.size * 2)
            for ((pk, pv) in item) {
                if (pk == k) break
                result[pk] = pv
            }
        }
        if (changed) result!![k] = stripped
    }
    return if (changed) JsonObject(result!!) else item
}

/** Image bytes are fetched only through assets, including when a provider sends full raw output. */
private fun withoutImageData(value: JsonElement): JsonElement = when (value) {
    is JsonArray -> {
        var changed = false
        var result: ArrayList<JsonElement>? = null
        for (i in value.indices) {
            val elem = value[i]
            val stripped = withoutImageData(elem)
            if (!changed && stripped !== elem) {
                changed = true
                result = ArrayList<JsonElement>(value.size).apply {
                    for (j in 0 until i) add(value[j])
                }
            }
            if (changed) result!!.add(stripped)
        }
        if (changed) JsonArray(result!!) else value
    }
    is JsonObject -> if (value.string("type") == "image") buildJsonObject {
        put("type", "image")
        imageBlockMime(value)?.let { put("mimeType", it) }
    } else withoutImageDataFields(value)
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
    val body = JsonObject(TOOL_IMAGE_REVISION_FIELDS.mapNotNull { key -> item[key]?.let { key to it } }.toMap()).toString()
    return java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

internal fun isToolActivityItem(item: JsonObject): Boolean = when (item.string("type")) {
    "message", "user_message", "assistant_message", "approval_request" -> false
    "user_input_request" -> item["questionAnswer"] is JsonObject
    else -> true
}

internal fun projectToolActivity(
    item: JsonObject,
    threadIdOpt: String?,
    threadIdStr: String,
    runAttemptId: String?,
): ToolActivity {
    val kind = item.string("type")
    // Normalize image payloads at most once per item (zero-copy fast path when no image block is present).
    // Raw [item] stays intact for htmlRender, toolImageMimes, toolImageRevision and fileDetailsOmitted.
    val normalized = withoutImageDataFields(item)
    // A rendered page is shown by its own card; its input (the HTML) and output envelope never become text.
    val htmlRender = htmlRenderFromToolItem(kind, item.string("status"), item.optionalText("toolName"), item["output"])
    // T3 notifications carry their body as `detail` (the label is `summary`).
    val primaryKeys = if (kind == "notification") NOTIFICATION_PRIMARY_KEYS else TOOL_PRIMARY_KEYS
    val primary = if (htmlRender != null) "" else primaryKeys.firstNotNullOfOrNull { normalized.normalizedDetailText(it) }.orEmpty()
    val output = when {
        htmlRender != null -> null
        kind == "subagent" -> (normalized.normalizedDetailText("output") ?: normalized.normalizedDetailText("result") ?: normalized.normalizedDetailText("progress"))?.takeIf { it.isNotEmpty() }
        else -> (structuredFileReadText(item) ?: normalized.normalizedDetailText("output"))?.takeIf { it.isNotEmpty() }
    }
    val sourceThreadId = item.optionalText("sourceThreadId") ?: threadIdOpt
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
    val failure = (normalized["failure"] as? JsonObject)?.optionalText("message") ?: normalized.normalizedDetailText("failure")
    val changesList = if (kind == "file_change") normalized.objects("changes") else emptyList()
    val diffStrDirect = normalized.normalizedDetailText("diffStr")
    val resolvedDiffStr = diffStrDirect
        ?: changesList.mapNotNull { it.normalizedDetailText("diffStr") }.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    val singleChange = changesList.singleOrNull()
    val oldStrText = normalized.normalizedDetailText("oldStr") ?: singleChange?.normalizedDetailText("oldStr")
    val newStrText = normalized.normalizedDetailText("newStr") ?: singleChange?.normalizedDetailText("newStr")
    val resolvedFileName = item.optionalText("fileName")
        ?: changesList.firstNotNullOfOrNull { it.optionalText("fileName") ?: it.optionalText("path") }
    val wireLineCounts = if (kind == "file_change") extractWireFileChangeCounts(normalized, changesList) else null
    val resultsText = normalized.normalizedDetailText("results")
    val diff = resolvedDiffStr ?: listOfNotNull(oldStrText, newStrText)
        .joinToString("\n\n").takeIf { it.isNotBlank() }
    val compactionInfo = if (kind == "compaction") parseCompactionInfo(normalized) else null
    return ToolActivity(
        id = item.string("id"), title = item.optionalText("title") ?: item.optionalText("toolName")
            ?: (if (kind == "notification") item.optionalText("summary") else null)
            ?: (if (kind == "secret_request") item.optionalText("label") else null)
            ?: (if (kind == "link_request") item.optionalText("label") ?: item.optionalText("url") else null)
            ?: (if (kind == "feedback_request") (item["preview"] as? JsonObject)?.optionalText("subject") else null)
            ?: kind.replace('_', ' '),
        detail = listOfNotNull(primary.takeIf { it.isNotBlank() }, output, diff, normalized.normalizedDetailText("changes"),
            resultsText, failure).distinct().joinToString("\n\n"),
        kind = kind, status = compactionInfo?.status ?: item.string("status"), startedAt = item.optionalText("startedAt"),
        completedAt = item.optionalText("completedAt"), runId = item.optionalText("runId"), ordinal = item.ordinal(),
        runAttemptId = runAttemptId, nodeId = item.optionalText("nodeId"), providerTurnId = item.optionalText("providerTurnId"),
        parentItemId = item.optionalText("parentItemId"),
        input = when {
            htmlRender != null -> null
            kind == "subagent" -> normalized.normalizedDetailText("input") ?: normalized.normalizedDetailText("prompt")
            else -> normalized.normalizedDetailText("input") ?: normalized.normalizedDetailText("pattern") ?: normalized.normalizedDetailText("patterns")
        },
        output = output, exitCode = (item["exitCode"] as? JsonPrimitive)?.intOrNull,
        outputIndicatesFailure = (item["outputIndicatesFailure"] as? JsonPrimitive)?.booleanOrNull,
        outputOmitted = (item["outputOmitted"] as? JsonPrimitive)?.booleanOrNull == true || item.jsonLiteralTrue("outputExpired"),
        outputExpired = item.jsonLiteralTrue("outputExpired"),
        description = if (kind == "command_execution") item.optionalText("description")?.trim()?.takeIf(String::isNotEmpty) else null,
        outputTruncated = kind == "command_execution" && "savedOutputPath" in item,
        savedOutputPath = if (kind == "command_execution") item.optionalText("savedOutputPath") else null,
        providerRetry = if (kind == "error") providerRetry(item) else null,
        detailsOmitted = fileDetailsOmitted(item),
        fileName = resolvedFileName, diffStr = resolvedDiffStr,
        batchFiles = batchStats(normalized, changesList),
        oldStr = oldStrText, newStr = newStrText,
        additions = wireLineCounts?.first, deletions = wireLineCounts?.second,
        searchResults = resultsText, failure = failure,
        sourceThreadId = item.optionalText("sourceThreadId"), sourceItemId = item.optionalText("sourceItemId"),
        images = images, htmlRender = htmlRender,
        subagentId = if (kind == "subagent") item.optionalText("subagentId") else null,
        subagentDriver = if (kind == "subagent") item.optionalText("driver") else null,
        subagentChildThreadId = if (kind == "subagent") item.optionalText("childThreadId") else null,
        updatedAt = item.optionalText("updatedAt"),
        noticeLevel = if (kind == "system_notice") item.optionalText("level") else null,
        detailTruncated = notificationDetailTruncated(item),
        mcpSignIn = mcpSignInTarget(kind, item, threadIdOpt),
        handoffRequest = if (kind == "handoff_request") handoffRequest(item, threadIdStr, item.optionalText("_trefoilVisibility")) else null,
        secretRequest = if (kind == "secret_request") secretRequest(item, threadIdStr, item.optionalText("_trefoilVisibility")) else null,
        linkRequest = if (kind == "link_request") linkRequest(item, threadIdStr, item.optionalText("_trefoilVisibility")) else null,
        feedbackRequest = if (kind == "feedback_request") feedbackRequest(item, threadIdStr, item.optionalText("_trefoilVisibility")) else null,
        answeredUserInput = if (kind == "user_input_request") answeredUserInput(item) else null,
        todoList = if (kind == "todo_list") parseTodoListItem(item) else null,
        structuredFailure = if (kind == "error") parseStructuredFailure(item) else null,
        compactionInfo = compactionInfo,
        contextHandoff = if (kind == "handoff") parseContextHandoffInfo(item) else null,
        threadJump = if (kind == "thread_created" || kind == "fork") parseThreadJumpInfo(kind, item) else null,
        unresponsiveAt = if (kind == "run_interrupt_request") item.optionalText("unresponsiveAt") else null,
    )
}

/** Null without a readable `retry.attempt`: the row then stays a plain provider error. */
private fun providerRetry(item: JsonObject): ProviderRetry? {
    val retry = item["retry"] as? JsonObject ?: return null
    return ProviderRetry(
        attempt = (retry["attempt"] as? JsonPrimitive)?.intOrNull ?: return null,
        maxAttempts = (retry["maxAttempts"] as? JsonPrimitive)?.intOrNull,
        delayMillis = (retry["retryDelayMs"] as? JsonPrimitive)?.longOrNull,
        usageLimit = (item["failure"] as? JsonObject)?.optionalText("class") == "usage_limit",
    )
}

/** [items] is [presentationItems] of [projection], passed in when the caller already built it. */
internal fun toolActivities(
    projection: JsonObject,
    items: List<JsonObject> = presentationItems(projection),
    resolver: AttemptResolver = attemptResolver(projection),
): List<ToolActivity> {
    val threadObj = projection.obj("thread")
    val threadIdOpt = threadObj.optionalText("id")
    val threadIdStr = threadObj.string("id")
    val raw = items
        .filter(::isToolActivityItem)
        .map { item -> projectToolActivity(item, threadIdOpt, threadIdStr, resolver.resolve(item)) }
    return backfillStrippedFileStatsFromCheckpoints(projection, raw)
}

private fun normalizeMatchPath(raw: String): String =
    raw.trim().replace('\\', '/').removePrefix("./").trimStart('/')

private fun pathsMatchCheckpointFile(activityFileName: String, checkpointPath: String): Boolean {
    val a = normalizeMatchPath(activityFileName)
    val c = normalizeMatchPath(checkpointPath)
    if (a.isEmpty() || c.isEmpty()) return false
    if (a == c) return true
    if (a.endsWith("/$c") || c.endsWith("/$a")) return true
    return false
}

/**
 * When a snapshot strips `file_change` diff bodies (`detailsOmitted == true`) and neither output nor wire counts
 * remain on the item, backfills `(additions, deletions)` from the turn's [ThreadCheckpoint] whenever that run
 * has a single unambiguous non-failed `file_change` matching the checkpoint file.
 */
private fun backfillStrippedFileStatsFromCheckpoints(
    projection: JsonObject,
    activities: List<ToolActivity>,
): List<ToolActivity> {
    if (activities.isEmpty()) return activities
    val hasCandidate = activities.any { activity ->
        activity.kind == "file_change" &&
            !activity.runId.isNullOrBlank() &&
            !activity.fileName.isNullOrBlank() &&
            computeFileChangeLineCounts(activity) == null
    }
    if (!hasCandidate) return activities
    val checkpointsArray = projection["checkpoints"] as? JsonArray ?: return activities
    if (checkpointsArray.isEmpty()) return activities

    val checkpointsByTurn = HashMap<Int, List<CheckpointFile>>(checkpointsArray.size * 2)
    for (cp in threadCheckpoints(projection)) {
        if (cp.files.isNotEmpty()) {
            checkpointsByTurn[cp.turnCount] = cp.files
        }
    }
    if (checkpointsByTurn.isEmpty()) return activities

    val runOrdinalById = HashMap<String, Int>()
    for (run in projection.objects("runs")) {
        val id = run.optionalText("id") ?: continue
        val ord = run.ordinal() ?: continue
        runOrdinalById[id] = ord
    }
    if (runOrdinalById.isEmpty()) return activities

    val failedStatuses = setOf("error", "failed", "failure", "declined", "stopped", "interrupted", "cancelled", "canceled")
    fun isEligibleFileEdit(a: ToolActivity): Boolean =
        a.kind == "file_change" &&
            a.status !in failedStatuses &&
            a.failure.isNullOrBlank() &&
            a.outputIndicatesFailure != true &&
            !toolTextIndicatesEditFailure(a.output)

    fun matchCheckpointFile(fileName: String, files: List<CheckpointFile>): CheckpointFile? {
        val exactOrSuffix = files.filter { pathsMatchCheckpointFile(fileName, it.path) }
        if (exactOrSuffix.size == 1) return exactOrSuffix[0]
        val base = normalizeMatchPath(fileName).substringAfterLast('/')
        if (base.isEmpty()) return null
        val byBase = files.filter { normalizeMatchPath(it.path).substringAfterLast('/') == base }
        return byBase.singleOrNull()
    }

    // Count how many eligible file_change activities in each run resolve to the same checkpoint file path.
    val matchCountByRunAndPath = HashMap<Pair<String, String>, Int>()
    val matchedFileByActivityIndex = arrayOfNulls<CheckpointFile>(activities.size)
    for (i in activities.indices) {
        val a = activities[i]
        if (!isEligibleFileEdit(a)) continue
        val runId = a.runId?.takeIf(String::isNotBlank) ?: continue
        val fileName = a.fileName?.takeIf(String::isNotBlank) ?: continue
        val turn = runOrdinalById[runId] ?: continue
        val files = checkpointsByTurn[turn] ?: continue
        val matched = matchCheckpointFile(fileName, files) ?: continue
        matchedFileByActivityIndex[i] = matched
        val key = runId to matched.path
        matchCountByRunAndPath[key] = (matchCountByRunAndPath[key] ?: 0) + 1
    }

    var changed = false
    val out = ArrayList<ToolActivity>(activities.size)
    for (i in activities.indices) {
        val a = activities[i]
        val matched = matchedFileByActivityIndex[i]
        if (matched != null &&
            computeFileChangeLineCounts(a) == null &&
            (matched.additions > 0 || matched.deletions > 0) &&
            matchCountByRunAndPath[a.runId!! to matched.path] == 1
        ) {
            changed = true
            out.add(a.copy(additions = matched.additions, deletions = matched.deletions))
        } else {
            out.add(a)
        }
    }
    return if (changed) out else activities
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
        ?: item.normalizedDetailText("error")
        ?: item.optionalText("message")
        ?: (item["failure"] as? JsonObject)?.optionalText("message")
        ?: item.normalizedDetailText("failure")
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
