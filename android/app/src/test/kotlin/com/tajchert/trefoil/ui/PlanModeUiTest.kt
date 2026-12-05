package com.tajchert.trefoil.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tajchert.trefoil.core.session.ThreadInteractionMode
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class PlanModeUiTest {
    @get:Rule val compose = createComposeRule()
    private val originalLocale = Locale.getDefault()

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test fun planMarkdownHelpersExtractTitleStripSummaryAndCollapseLongPlans() {
        val shortPlan = "# Ship Plan Mode\n\n## Summary\n\n1. Wire command\n2. Compose chip"
        assertEquals("Ship Plan Mode", extractProposedPlanTitle(shortPlan))
        assertEquals("1. Wire command\n2. Compose chip", stripProposedPlanHeader(shortPlan))
        assertFalse(shouldCollapseProposedPlan(shortPlan))
        assertNull(extractProposedPlanTitle("No heading here"))

        val longPlan = buildString {
            appendLine("# Big Rollout Plan")
            appendLine()
            for (i in 1..22) {
                appendLine("$i. Execute migration step $i cleanly")
            }
        }
        assertTrue(shouldCollapseProposedPlan(longPlan))
        val preview = collapsedProposedPlanPreview(longPlan, maxLines = 4)
        assertTrue(preview.contains("Execute migration step 1"))
        assertTrue(preview.contains("Execute migration step 4"))
        assertFalse(preview.contains("Execute migration step 5"))
        assertTrue(preview.endsWith("…"))
    }

    @Test fun interactionModeChipRendersEnglishAndTogglesBetweenDefaultAndPlan() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val toggled = mutableListOf<ThreadInteractionMode>()

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    InteractionModeChip(
                        mode = ThreadInteractionMode.Default,
                        enabled = true,
                        onToggle = { toggled += it },
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-interaction-mode-chip")
            .assertExists()
            .assertIsEnabled()
            .assertIsNotSelected()
            .performClick()
        compose.onNodeWithText("Default").assertExists()
        assertEquals(listOf(ThreadInteractionMode.Plan), toggled)
    }

    @Test fun interactionModeChipRendersChinesePlanStateAndDisabledRespectsEnabledFlag() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val toggled = mutableListOf<ThreadInteractionMode>()

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    InteractionModeChip(
                        mode = ThreadInteractionMode.Plan,
                        enabled = true,
                        onToggle = { toggled += it },
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-interaction-mode-chip")
            .assertIsSelected()
            .performClick()
        compose.onNodeWithText("计划").assertExists()
        assertEquals(listOf(ThreadInteractionMode.Default), toggled)
    }

    @Test fun interactionModeChipDisabledDoesNotInvokeOnToggle() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val toggled = mutableListOf<ThreadInteractionMode>()

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    InteractionModeChip(
                        mode = ThreadInteractionMode.Default,
                        enabled = false,
                        onToggle = { toggled += it },
                    )
                }
            }
        }

        compose.onNodeWithTag("composer-interaction-mode-chip")
            .assertIsNotEnabled()
            .performClick()
        assertTrue(toggled.isEmpty())
    }

    @Test fun proposedPlanActionCardHandlesApproveReviseExpandAndCopyInEnglish() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        var approved = 0
        var revised = 0
        lateinit var clipboard: ClipboardManager
        val longPlan = buildString {
            appendLine("# Implementation Plan")
            appendLine()
            for (i in 1..15) {
                appendLine("- Step $i: update component and verify tests")
            }
        }

        compose.setContent {
            clipboard = LocalClipboardManager.current
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ProposedPlanActionCard(
                            planMarkdown = longPlan,
                            actionable = true,
                            busy = false,
                            onApproveAndImplement = { approved += 1 },
                            onRevise = { revised += 1 },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Proposed plan").assertExists()
        compose.onNodeWithText("Implementation Plan").assertExists()
        compose.onNodeWithText("Step 15: update component and verify tests", substring = true).assertDoesNotExist()

        compose.onNodeWithTag("toggle-plan-expand-button").performScrollTo().performClick()
        compose.onNodeWithText("Step 15: update component and verify tests", substring = true).assertExists()

        compose.onNodeWithTag("approve-plan-button").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("revise-plan-button").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, approved)
        assertEquals(1, revised)

        compose.onNodeWithTag("copy-plan-button").performScrollTo().performClick()
        assertEquals("${longPlan.trimEnd()}\n", clipboard.getText()?.text)
    }

    @Test fun proposedPlanActionCardRendersChineseLocaleAndBusyOrNonActionableStates() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    ProposedPlanActionCard(
                        planMarkdown = "# 方案设计\n\n- 步骤一\n- 步骤二",
                        actionable = true,
                        busy = true,
                        onApproveAndImplement = {},
                        onRevise = {},
                    )
                }
            }
        }

        compose.onNodeWithText("执行计划").assertExists()
        compose.onNodeWithText("方案设计").assertExists()
        compose.onNodeWithText("正在启动…").assertExists()
        compose.onNodeWithTag("approve-plan-button").assertIsNotEnabled()
        compose.onNodeWithTag("revise-plan-button").assertIsNotEnabled()
    }

    @Test fun proposedPlanActionCardHidesFooterActionsWhenNotActionable() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }

        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    ProposedPlanActionCard(
                        planMarkdown = "# 已完成计划\n\n- 已执行完毕",
                        actionable = false,
                        busy = false,
                        onApproveAndImplement = {},
                        onRevise = {},
                    )
                }
            }
        }

        compose.onNodeWithText("执行计划").assertExists()
        compose.onNodeWithTag("approve-plan-button").assertDoesNotExist()
        compose.onNodeWithTag("revise-plan-button").assertDoesNotExist()
    }
}
