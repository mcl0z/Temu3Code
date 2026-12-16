package com.tajchert.trefoil.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tajchert.trefoil.core.model.Project
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MotionPrimitivesTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun tactileSpringPressNeverBlocksClickCallback() {
        var clicks = 0
        rule.setContent {
            TrefoilTheme {
                TfPill(
                    label = "Spring Action",
                    onClick = { clicks++ },
                )
            }
        }
        rule.onNodeWithText("Spring Action").performClick()
        rule.waitForIdle()
        assertEquals(1, clicks)
    }

    @Test
    fun slidingPillIndicatorTracksSelectedFilterAndUpdatesCount() {
        var selected by mutableStateOf(ThreadFilter.All)
        rule.setContent {
            TrefoilTheme {
                Row {
                    ThreadFilterChips(
                        filter = selected,
                        counts = mapOf(
                            ThreadFilter.All to 5,
                            ThreadFilter.NeedsYou to 2,
                            ThreadFilter.Working to 1,
                        ),
                        projects = listOf(Project("p1", "Demo")),
                        project = null,
                        onFilter = { selected = it },
                        onProject = {},
                    )
                }
            }
        }
        rule.onNodeWithText(l10n("All", "全部")).assertIsSelected()
        rule.onNodeWithText(l10n("Working", "处理中")).performClick()
        rule.waitForIdle()
        assertEquals(ThreadFilter.Working, selected)
        rule.onNodeWithText(l10n("Working", "处理中")).assertIsSelected()
    }
}
