package com.tajchert.trefoil.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.ToolActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveStatusShimmerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun clickLabeled(label: String) =
        SemanticsMatcher("onClickLabel == $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    private fun toolEntry(id: String, kind: String = "command_execution") =
        ConversationEntry.Activities(listOf(ToolActivity(id = id, title = "Run", kind = kind, status = "completed", input = "echo $id")))

    private fun subagentEntry(id: String) =
        ConversationEntry.Activities(listOf(ToolActivity(id = id, title = "Subagent", kind = "subagent", status = "running", subagentId = "s-$id")))

    private fun messageEntry(id: String, role: String = "assistant") =
        ConversationEntry.Message(ConversationMessage(id = id, role = role, text = "Message $id"))

    @Test fun timelineItemTopSpacingDpMatchesGroupAndMessageRules() {
        val toolA = toolEntry("t1")
        val toolB = toolEntry("t2")
        val subA = subagentEntry("sa")
        val subB = subagentEntry("sb")
        val msgA = messageEntry("m1", role = "user")
        val msgB = messageEntry("m2", role = "assistant")
        val fold = ConversationEntry.Work("run1", listOf(toolA), "Worked for 5s")
        val html = ConversationEntry.HtmlRender(ToolActivity("h1", "mcp__t3-code__html_render", kind = "dynamic_tool", status = "completed"))

        assertEquals(0.dp, timelineItemTopSpacingDp(null, msgA))
        assertEquals(0.dp, timelineItemTopSpacingDp(null, toolA))

        // 相邻非 subagent 工具调用组保持 6dp 舒适间距
        assertEquals(6.dp, timelineItemTopSpacingDp(toolA, toolB))

        // 工具调用组与消息之间保持 16dp（配合活动行上下内边距呈现原版呼吸感留白）
        assertEquals(16.dp, timelineItemTopSpacingDp(toolA, msgB))
        assertEquals(16.dp, timelineItemTopSpacingDp(msgA, toolA))
        assertEquals(16.dp, timelineItemTopSpacingDp(msgA, subA))
        assertEquals(16.dp, timelineItemTopSpacingDp(subA, msgB))

        // 其余组合（消息与消息、subagent 组、折叠工作区、HTML 渲染卡片）保持 18dp
        assertEquals(18.dp, timelineItemTopSpacingDp(msgA, msgB))
        assertEquals(18.dp, timelineItemTopSpacingDp(subA, subB))
        assertEquals(18.dp, timelineItemTopSpacingDp(subA, toolA))
        assertEquals(18.dp, timelineItemTopSpacingDp(toolA, subA))
        assertEquals(18.dp, timelineItemTopSpacingDp(fold, msgB))
        assertEquals(18.dp, timelineItemTopSpacingDp(fold, toolA))
        assertEquals(18.dp, timelineItemTopSpacingDp(msgA, html))
    }

    @Test fun statusTransitionTriggersWipeOnLabelOrIconChangeAndClearsOnCompletion() {
        val first = LiveStatusSnapshot("Thinking", TfIcons.Reasoning)
        val initial = LiveStatusTransitionState(current = first)

        // 相同状态不重复触发
        assertEquals(initial, advanceLiveStatusState(initial, first))

        // 文案切换触发扫光过渡
        val waiting = LiveStatusSnapshot("Waiting on a subagent", TfIcons.Reasoning)
        val wiped = advanceLiveStatusState(initial, waiting)
        assertEquals(waiting, wiped.current)
        assertEquals(first, wiped.previous)
        assertEquals(1, wiped.wipeGeneration)

        // 仅图标变化也触发扫光过渡
        val iconChanged = LiveStatusSnapshot("Waiting on a subagent", TfIcons.Agents)
        val secondWipe = advanceLiveStatusState(wiped, iconChanged)
        assertEquals(iconChanged, secondWipe.current)
        assertEquals(waiting, secondWipe.previous)
        assertEquals(2, secondWipe.wipeGeneration)

        // 过期 generation 完成回调不能误清空最新过渡的 previous
        val staleComplete = completeLiveStatusWipe(secondWipe, finishedGeneration = 1)
        assertEquals(waiting, staleComplete.previous)

        // 当前 generation 完成后清空 previous，无缝恢复常态流光
        val settled = completeLiveStatusWipe(secondWipe, finishedGeneration = 2)
        assertNull(settled.previous)
        assertEquals(iconChanged, settled.current)
    }

    @Test fun workingHeaderTimerTicksNeverRetriggerWipeWhileCategorySwitchDoes() {
        val startSnap = LiveStatusSnapshot("Working…")
        var state = LiveStatusTransitionState(
            current = startSnap,
            transitionKey = workingHeaderTransitionKey(startSnap.label),
        )

        // "Working…" -> "Working for 0s" 属于类别切换，触发扫光
        val tick0 = LiveStatusSnapshot("Working for 0s")
        state = advanceLiveStatusState(state, tick0, nextKey = workingHeaderTransitionKey(tick0.label))
        assertEquals(1, state.wipeGeneration)
        assertEquals(startSnap, state.previous)
        state = completeLiveStatusWipe(state, 1)

        // 每秒跳字更新只改 current，不触发擦除重切
        val tick1 = LiveStatusSnapshot("Working for 1s")
        state = advanceLiveStatusState(state, tick1, nextKey = workingHeaderTransitionKey(tick1.label))
        assertEquals(1, state.wipeGeneration)
        assertNull(state.previous)
        assertEquals(tick1, state.current)

        val tick60 = LiveStatusSnapshot("Working for 1m 0s")
        state = advanceLiveStatusState(state, tick60, nextKey = workingHeaderTransitionKey(tick60.label))
        assertEquals(1, state.wipeGeneration)
        assertNull(state.previous)
        assertEquals(tick60, state.current)

        // 回切到 "Working…" 再次触发扫光
        state = advanceLiveStatusState(state, startSnap, nextKey = workingHeaderTransitionKey(startSnap.label))
        assertEquals(2, state.wipeGeneration)
        assertEquals(tick60, state.previous)
    }

    @Test fun animationsOffForcesStaticTransitionWithoutPreviousGhost() {
        val initial = LiveStatusTransitionState(
            current = LiveStatusSnapshot("Thinking", TfIcons.Reasoning),
            previous = LiveStatusSnapshot("Old", TfIcons.Reasoning),
            wipeGeneration = 3,
        )
        val next = LiveStatusSnapshot("Waiting on a subagent", TfIcons.Reasoning)
        val updated = advanceLiveStatusState(initial, next, animationsOff = true)

        assertEquals(next, updated.current)
        assertNull(updated.previous)
        assertEquals(3, updated.wipeGeneration)
    }

    @Test fun shimmerSweepGeometryCoversEntryCenterAndExit() {
        val band = shimmerBandWidthPx(contentWidthPx = 200f, minBandWidthPx = 60f)
        assertEquals(84f, band, 0.01f)
        assertEquals(-42f, shimmerSweepCenterX(200f, band, 0f), 0.01f)
        assertEquals(100f, shimmerSweepCenterX(200f, band, 0.5f), 0.01f)
        assertEquals(242f, shimmerSweepCenterX(200f, band, 1f), 0.01f)

        val narrowBand = shimmerBandWidthPx(contentWidthPx = 40f, minBandWidthPx = 76f)
        assertEquals(76f, narrowBand, 0.01f)
    }

    @Test fun thinkingRowSwitchesLabelWithCleanSemanticsDuringAndAfterWipe() {
        val label = mutableStateOf("Thinking")
        compose.mainClock.autoAdvance = false
        compose.setContent { TrefoilTheme { ThinkingRow(label.value) } }
        compose.mainClock.advanceTimeByFrame()

        compose.onNodeWithTag("thinking-row").assertIsDisplayed()
        compose.onNodeWithText("Thinking").assertIsDisplayed()

        label.value = "Waiting on a subagent"
        compose.mainClock.advanceTimeByFrame()

        // 扫光过渡中段：语义树仅暴露新文本，旧视觉残影不干扰语义断言
        compose.mainClock.advanceTimeBy(230)
        compose.onNodeWithTag("thinking-row").assertIsDisplayed()
        compose.onNodeWithText("Waiting on a subagent").assertIsDisplayed()
        compose.onNodeWithText("Thinking").assertDoesNotExist()

        // 扫光结束后保持新文本可见
        compose.mainClock.advanceTimeBy(350)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Waiting on a subagent").assertIsDisplayed()
        compose.onNodeWithText("Thinking").assertDoesNotExist()
    }

    @Test fun animationsOffDegradesThinkingRowAndWorkingHeaderStatically() {
        val resolver = compose.activity.contentResolver
        val previousScale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val thinking = mutableStateOf("Thinking")
            val startedAt = mutableStateOf<Long?>(null)
            var animationsOffObserved = false
            compose.setContent {
                animationsOffObserved = rememberAnimationsOff()
                CompositionLocalProvider(LocalFixedClock provides 15_000L) {
                    TrefoilTheme {
                        Column {
                            WorkingTurnHeader(startedAt.value)
                            ThinkingRow(thinking.value)
                        }
                    }
                }
            }
            assertTrue(animationsOffObserved)
            compose.onNodeWithTag("working-header").assertExists()
            compose.onNodeWithText("Working…").assertIsDisplayed()
            compose.onNodeWithTag("thinking-row").assertIsDisplayed()
            compose.onNodeWithText("Thinking").assertIsDisplayed()

            compose.runOnIdle {
                thinking.value = "Waiting on a subagent"
                startedAt.value = 10_000L
            }
            compose.onNodeWithText("Working for 5s").assertIsDisplayed()
            compose.onNodeWithText("Working…").assertDoesNotExist()
            compose.onNodeWithText("Waiting on a subagent").assertIsDisplayed()
            compose.onNodeWithText("Thinking").assertDoesNotExist()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
        }
    }

    @Test fun workingHeaderUpdatesTimerTextWithoutLosingTag() {
        val clock = mutableLongStateOf(14_000L)
        compose.setContent {
            CompositionLocalProvider(LocalFixedClock provides clock.longValue) {
                TrefoilTheme { WorkingTurnHeader(startedAt = 10_000L) }
            }
        }
        compose.onNodeWithTag("working-header").assertExists()
        compose.onNodeWithText("Working for 4s").assertIsDisplayed()

        compose.runOnIdle { clock.longValue = 15_000L }
        compose.onNodeWithTag("working-header").assertExists()
        compose.onNodeWithText("Working for 5s").assertIsDisplayed()
        compose.onNodeWithText("Working for 4s").assertDoesNotExist()
    }

    @Test fun workGroupCompactlyDisplaysAndUpdatesRunningStatusWithoutIssues() {
        val running = mutableStateOf(
            ToolActivity("cmd1", "Run", kind = "command_execution", status = "running", input = "git status", output = "clean"),
        )
        val done = ToolActivity("read1", "Read a.kt", kind = "file_read", status = "completed", input = """{"path":"a.kt"}""")
        compose.setContent { TrefoilTheme { WorkGroup(listOf(done, running.value), live = true) } }

        compose.onNodeWithText("Running git").assertIsDisplayed()

        compose.runOnIdle {
            running.value = running.value.copy(input = "./gradlew test")
        }
        compose.onNodeWithText("Running gradlew").assertIsDisplayed()
        compose.onNodeWithText("Running git").assertDoesNotExist()

        compose.runOnIdle {
            running.value = running.value.copy(status = "completed")
        }
        compose.onNodeWithText("Read 1 file and ran 1 command").assertIsDisplayed()
        compose.onNode(clickLabeled("Expand work details")).performClick()
        compose.onNodeWithText("Ran gradlew test").assertIsDisplayed().performClick()
        compose.onNodeWithText("$ ./gradlew test").assertIsDisplayed()
        compose.onNodeWithText("Read a.kt").assertIsDisplayed()
    }

    @Test fun streamingMessageShowsWritingShimmerAndCompletedWorkExpandsCleanly() {
        val streaming = ConversationMessage("m-stream", "assistant", "Drafting reply", streaming = true)
        val completedWork = ConversationEntry.Work(
            runId = "r1",
            label = "Worked for 12s",
            entries = listOf(toolEntry("c1"), toolEntry("c2")),
        )
        compose.setContent {
            TrefoilTheme {
                Column {
                    MessageRow(streaming, stacked = false, showMetadata = false)
                    CompletedWork(completedWork, canLoadActivity = false, onLoadActivity = {})
                }
            }
        }
        compose.onNodeWithText("Writing…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Expand completed work").performClick()
        // The log uses compact command summaries. Each row expands to its full command.
        val commands = compose.onAllNodesWithText("Ran echo").assertCountEquals(2)
        commands[0].assertIsDisplayed().performClick()
        compose.onNodeWithText("$ echo c1").assertIsDisplayed()
        commands[1].assertIsDisplayed().performClick()
        compose.onNodeWithText("$ echo c2").assertIsDisplayed()
    }

    @Test fun conversationTightensAdjacentToolRowsMoreThanToolToMessageSpacing() {
        val state = ClientState(
            selectedThreadId = "t1",
            activeRunId = "run1",
            messages = listOf(
                ConversationMessage("u1", "user", "Check files", runId = "run1", ordinal = 0),
                ConversationMessage("a1", "assistant", "All checked.", runId = "run1", ordinal = 3),
            ),
            activities = listOf(
                ToolActivity("act1", "Read first.kt", kind = "file_read", status = "completed", runId = "run1", runAttemptId = "att1", ordinal = 1, input = """{"path":"first.kt"}"""),
                ToolActivity("act2", "Read second.kt", kind = "file_read", status = "completed", runId = "run1", runAttemptId = "att2", ordinal = 2, input = """{"path":"second.kt"}"""),
            ),
        )
        compose.setContent { TrefoilTheme { Box(Modifier.size(390.dp, 844.dp)) { Conversation(state, {}, {}, { _, _, _ -> }) } } }

        val firstBounds = compose.onNodeWithText("Read first.kt").getBoundsInRoot()
        val secondBounds = compose.onNodeWithText("Read second.kt").getBoundsInRoot()
        val replyBounds = compose.onNodeWithText("All checked.", substring = true).getBoundsInRoot()

        val toolToToolGap = secondBounds.top - firstBounds.bottom
        val toolToMessageGap = replyBounds.top - secondBounds.bottom

        assertTrue(toolToToolGap >= 0.dp)
        assertTrue(
            "相邻工具行间距应明显收紧 ($toolToToolGap vs 工具到消息 $toolToMessageGap)",
            toolToToolGap < toolToMessageGap,
        )
    }

    @Test fun composerWorkTimerPillRendersElapsedOnComposerBorder() {
        val clock = mutableLongStateOf(24_000L)
        compose.setContent {
            CompositionLocalProvider(LocalFixedClock provides clock.longValue) {
                TrefoilTheme {
                    ComposerWorkTimerPill(startedAt = 10_000L)
                }
            }
        }
        compose.onNodeWithTag("composer-work-timer-pill").assertIsDisplayed()
        compose.onNodeWithText("14s").assertIsDisplayed()

        compose.runOnIdle { clock.longValue = 75_000L }
        compose.onNodeWithText("1m 5s").assertIsDisplayed()
    }
}
