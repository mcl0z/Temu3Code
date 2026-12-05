package com.tajchert.trefoil.core.session

import com.tajchert.trefoil.core.protocol.obj
import com.tajchert.trefoil.core.protocol.string
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PlanModeWireTest {
    @Test fun parseInteractionModeHandlesKnownAndFallbackValues() {
        assertEquals(ThreadInteractionMode.Plan, parseInteractionMode("plan"))
        assertEquals(ThreadInteractionMode.Plan, parseInteractionMode("  PLAN "))
        assertEquals(ThreadInteractionMode.Default, parseInteractionMode("default"))
        assertEquals(ThreadInteractionMode.Default, parseInteractionMode("DEFAULT"))
        assertEquals(ThreadInteractionMode.Default, parseInteractionMode(null))
        assertEquals(ThreadInteractionMode.Default, parseInteractionMode(""))
        assertEquals(ThreadInteractionMode.Default, parseInteractionMode("unknown"))
    }

    @Test fun setInteractionModeCommandMatchesOrchestrationV2Contract() {
        val planCmd = setInteractionModeCommand(
            threadId = "thread-123",
            mode = ThreadInteractionMode.Plan,
            commandId = "cmd-abc",
        )
        assertEquals("thread.interaction-mode.set", planCmd.string("type"))
        assertEquals("cmd-abc", planCmd.string("commandId"))
        assertEquals("thread-123", planCmd.string("threadId"))
        assertEquals("plan", planCmd.string("interactionMode"))
        assertEquals(setOf("type", "commandId", "threadId", "interactionMode"), planCmd.keys)

        val defaultCmd = setInteractionModeCommand(
            threadId = "thread-123",
            mode = ThreadInteractionMode.Default,
            commandId = "cmd-def",
        )
        assertEquals("default", defaultCmd.string("interactionMode"))
    }

    @Test fun setInteractionModeCommandRejectsBlankIds() {
        assertThrows(IllegalArgumentException::class.java) {
            setInteractionModeCommand(threadId = " ", mode = ThreadInteractionMode.Plan, commandId = "cmd-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            setInteractionModeCommand(threadId = "t-1", mode = ThreadInteractionMode.Plan, commandId = "")
        }
    }

    @Test fun buildPlanApprovalMessageFormatsPrefixAndOptionalNote() {
        val plan = "# Migration Plan\n\n1. Add wire helpers\n2. Add Compose UI\n"
        assertEquals(
            "PLEASE IMPLEMENT THIS PLAN:\n# Migration Plan\n\n1. Add wire helpers\n2. Add Compose UI",
            buildPlanApprovalMessage(plan),
        )
        assertEquals(
            "PLEASE IMPLEMENT THIS PLAN:\n# Migration Plan\n\n1. Add wire helpers\n2. Add Compose UI\n\nStart with step 1 only.",
            buildPlanApprovalMessage(plan, "  Start with step 1 only.  "),
        )
        assertEquals(
            "PLEASE IMPLEMENT THIS PLAN:\n# Migration Plan\n\n1. Add wire helpers\n2. Add Compose UI",
            buildPlanApprovalMessage(plan, "   "),
        )
    }

    @Test fun buildPlanSourceRefReturnsThreadAndPlanOrNullWhenIncomplete() {
        val ref = buildPlanSourceRef(planId = "plan-42", threadId = "thread-9")
        assertNotNull(ref)
        assertEquals("thread-9", ref!!.string("threadId"))
        assertEquals("plan-42", ref.string("planId"))
        assertEquals(setOf("threadId", "planId"), ref.keys)

        assertNull(buildPlanSourceRef(planId = null, threadId = "thread-9"))
        assertNull(buildPlanSourceRef(planId = " ", threadId = "thread-9"))
        assertNull(buildPlanSourceRef(planId = "plan-42", threadId = null))
        assertNull(buildPlanSourceRef(planId = "plan-42", threadId = ""))
    }

    @Test fun buildPlanApprovalDispatchExtrasIncludesSourcePlanRefOnlyWhenPresent() {
        val withPlanId = buildPlanApprovalDispatchExtras(
            request = ProposedPlanApprovalRequest(
                planId = "plan-1",
                planMarkdown = "# Plan\n- Step A",
            ),
            threadId = "thread-1",
            messageId = "msg-1",
        )
        assertEquals("user", withPlanId.string("createdBy"))
        assertEquals("mobile", withPlanId.string("creationSource"))
        assertEquals("msg-1", withPlanId.string("messageId"))
        assertEquals("PLEASE IMPLEMENT THIS PLAN:\n# Plan\n- Step A", withPlanId.string("text"))
        assertEquals(JsonArray(emptyList()), withPlanId["attachments"])
        assertEquals("start_immediately", withPlanId.obj("dispatchMode").string("type"))
        assertEquals("thread-1", withPlanId.obj("sourcePlanRef").string("threadId"))
        assertEquals("plan-1", withPlanId.obj("sourcePlanRef").string("planId"))
        assertFalse("interactionMode" in withPlanId)

        val withoutPlanId = buildPlanApprovalDispatchExtras(
            request = ProposedPlanApprovalRequest(
                planId = null,
                planMarkdown = "# Plan\n- Step A",
            ),
            threadId = "thread-1",
            messageId = "msg-2",
            dispatchModeType = "queue_after_active",
        )
        assertFalse("sourcePlanRef" in withoutPlanId)
        assertEquals("queue_after_active", withoutPlanId.obj("dispatchMode").string("type"))
    }
}
