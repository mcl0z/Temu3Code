package com.tajchert.trefoil.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.model.Subagent
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class SubagentGroupRowsTest {
    @get:Rule val compose = createComposeRule()
    private val originalLocale = Locale.getDefault()

    @After fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    private fun subagent(id: String, title: String, status: String = "idle") = Subagent(
        id = id,
        threadId = "t1",
        runId = "r1",
        title = title,
        prompt = "Audit $title",
        status = status,
        progress = "Finished $title",
        driver = "antigravity",
        startedAt = "2026-12-04T10:00:00Z",
        updatedAt = "2026-12-04T10:10:00Z",
    )

    @Test fun multipleOrphanIdleSubagentsCollapseIntoSingleGroupRowAndExpandOnClick() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val zhConfig = Configuration().apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        val agents = listOf(
            subagent("a1", "Core RPC Security Auditor"),
            subagent("a2", "Platform & Shop Security Auditor"),
            subagent("a3", "HTTP & Media Security Auditor"),
            subagent("a4", "Gateway & Bootstrap Security Auditor"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides zhConfig) {
                TrefoilTheme {
                    SubagentGroupRows(agents, groupKey = "orphan:r1", onOpenThread = null, onOpenAgents = null)
                }
            }
        }
        compose.onNodeWithTag("subagent-group-orphan:r1").assertExists()
        compose.onNodeWithText("4 个子代理").assertExists()
        compose.onNodeWithText("4 空闲").assertExists()
        compose.onNodeWithText("Core RPC Security Auditor").assertDoesNotExist()

        compose.onNodeWithText("4 个子代理").performClick()
        compose.onNodeWithText("Core RPC Security Auditor").assertExists()
        compose.onNodeWithText("Gateway & Bootstrap Security Auditor").assertExists()
    }

    @Test fun singleSubagentRendersInlineWithoutGroupHeader() {
        Locale.setDefault(Locale.US)
        val enConfig = Configuration().apply { setLocale(Locale.US) }
        val agents = listOf(subagent("a1", "Solo Auditor", "running"))
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides enConfig) {
                TrefoilTheme {
                    SubagentGroupRows(agents, groupKey = "orphan:solo", onOpenThread = null, onOpenAgents = null)
                }
            }
        }
        compose.onNodeWithTag("subagent-group-orphan:solo").assertDoesNotExist()
        compose.onNodeWithText("Solo Auditor").assertExists()
    }
}
