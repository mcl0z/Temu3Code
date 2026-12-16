package com.tajchert.trefoil.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RollingNumberTextTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun tokenizeSplitsMixedNumericStringsCleanly() {
        val tokens = tokenizeRollingNumeric("12.4k / 200k")
        assertEquals(
            listOf(
                RollingNumericToken.Digits("12", 0),
                RollingNumericToken.Static("."),
                RollingNumericToken.Digits("4", 1),
                RollingNumericToken.Static("k / "),
                RollingNumericToken.Digits("200", 2),
                RollingNumericToken.Static("k"),
            ),
            tokens,
        )
    }

    @Test
    fun unsignedDigitComparisonHandlesLeadingZerosAndLargeValues() {
        assertTrue(compareUnsignedDigitStrings("10", "9") > 0)
        assertTrue(compareUnsignedDigitStrings("00", "59") < 0)
        assertEquals(0, compareUnsignedDigitStrings("05", "5"))
        assertTrue(compareUnsignedDigitStrings("999999999999999999999", "100000000000000000000") > 0)
    }

    @Test
    fun decimalAndClockCarryPropagatesDirectionToLowerDigits() {
        val prevClock = tokenizeRollingNumeric("0:59").filterIsInstance<RollingNumericToken.Digits>().map { it.digits }
        val currClockTokens = tokenizeRollingNumeric("1:00")
        assertArrayEquals(
            booleanArrayOf(true, true),
            resolveRollingSlotDirections(currClockTokens, prevClock, booleanArrayOf(true, true)),
        )

        val prevDecimal = tokenizeRollingNumeric("13.0k").filterIsInstance<RollingNumericToken.Digits>().map { it.digits }
        val currDecimalTokens = tokenizeRollingNumeric("12.9k")
        assertArrayEquals(
            booleanArrayOf(false, false),
            resolveRollingSlotDirections(currDecimalTokens, prevDecimal, booleanArrayOf(true, true)),
        )
    }

    @Test
    fun rollingNumericTextPreservesFullTextSemanticsAcrossTransitions() {
        var display by mutableStateOf("$9.95 (42%)")
        rule.setContent {
            TrefoilTheme {
                RollingNumericText(
                    text = display,
                    style = TrefoilType.meta,
                    color = Color.Unspecified,
                )
            }
        }
        rule.onNodeWithText("$9.95 (42%)").assertIsDisplayed()

        rule.runOnIdle { display = "$10.00 (43%)" }
        rule.waitForIdle()
        rule.onNodeWithText("$10.00 (43%)").assertIsDisplayed()

        rule.runOnIdle { display = "No digits" }
        rule.waitForIdle()
        rule.onNodeWithText("No digits").assertIsDisplayed()
    }

    @Test
    fun rollingNumericTextRespectsCustomContentDescription() {
        var elapsed by mutableStateOf("0:59")
        rule.setContent {
            TrefoilTheme {
                RollingNumericText(
                    text = elapsed,
                    style = TrefoilType.meta,
                    contentDescription = "Working for $elapsed",
                )
            }
        }
        rule.onNodeWithText("0:59").assertIsDisplayed()
        rule.onNodeWithContentDescription("Working for 0:59").assertIsDisplayed()

        rule.runOnIdle { elapsed = "1:00" }
        rule.waitForIdle()
        rule.onNodeWithText("1:00").assertIsDisplayed()
        rule.onNodeWithContentDescription("Working for 1:00").assertIsDisplayed()
    }

    @Test
    fun shimmerWipeTextWithRollingNumbersUpdatesTimerSmoothly() {
        var timerLabel by mutableStateOf("处理中 59s")
        rule.setContent {
            TrefoilTheme {
                ShimmerWipeText(
                    text = timerLabel,
                    transitionKey = "working-for-timer",
                    rollingNumbers = true,
                )
            }
        }
        rule.onNodeWithText("处理中 59s").assertIsDisplayed()

        rule.runOnIdle { timerLabel = "处理中 1m 0s" }
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("处理中 1m 0s").assertIsDisplayed()
    }
}
