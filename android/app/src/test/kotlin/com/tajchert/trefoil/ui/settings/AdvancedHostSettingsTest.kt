package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tajchert.trefoil.core.session.HostField
import com.tajchert.trefoil.ui.appLanguageOverride
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h850dp")
class AdvancedHostSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val previous = appLanguageOverride
    private var draft by mutableStateOf("")

    @After fun restore() { appLanguageOverride = previous }

    private fun form(field: HostField, initial: String) {
        appLanguageOverride = AppLanguageMode.English
        draft = initial
        compose.setContent {
            MaterialTheme { Column { HostSettingForm(field, draft) { draft = it } } }
        }
    }

    @Test fun priceIsNumericAndOtherRatesAreRetained() {
        form(HostField.Prices, """{"outputCostPerMillionTokens":3,"cacheReadCostPerMillionTokens":0.5}""")
        compose.onNodeWithText("Input").performTextReplacement("1.25")
        compose.runOnIdle {
            assertTrue(draft.contains("\"inputCostPerMillionTokens\":1.25"))
            assertTrue(draft.contains("\"cacheReadCostPerMillionTokens\":0.5"))
        }
    }

    @Test fun dictionaryAddsAndRemovesOneDraftRow() {
        form(HostField.Dictionary,"[]")
        compose.onNodeWithText("Term").performTextInput("T3")
        compose.onNodeWithText("Aliases separated by commas").performTextInput("tee three, t three")
        compose.onNodeWithText("Add to draft").performClick()
        compose.runOnIdle { assertEquals("""[{"term":"T3","aliases":["tee three","t three"]}]""",draft) }
        compose.onNodeWithText("Remove from draft").performClick()
        compose.runOnIdle { assertEquals("[]",draft) }
    }

    @Test fun changingRetentionDoesNotOverwriteSiblingRules() {
        form(HostField.Cleanup, """{"mode":"custom","rules":{"worktreeOnMerge":true}}""")
        compose.onNodeWithText("Keep days").performTextReplacement("45")
        compose.runOnIdle {
            assertTrue(draft.contains("\"worktreeAfterDays\":45"))
            assertTrue(draft.contains("\"worktreeOnMerge\":true"))
        }
    }
}
