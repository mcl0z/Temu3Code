package com.tajchert.trefoil.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tajchert.trefoil.core.model.Question
import com.tajchert.trefoil.core.model.RuntimeRequest
import com.tajchert.trefoil.ui.settings.AppLanguageMode
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class RequestCardSubmitLabelTest {
    @get:Rule val compose = createComposeRule()

    private var prevLang: AppLanguageMode = AppLanguageMode.System

    @Before fun setEnglish() {
        prevLang = appLanguageOverride
        appLanguageOverride = AppLanguageMode.English
    }

    @After fun restoreLanguage() {
        appLanguageOverride = prevLang
    }

    private fun show(questions: Int) = compose.setContent {
        TrefoilTheme {
            RequestCard(
                request = RuntimeRequest(
                    id = "r",
                    title = "Release",
                    questions = List(questions) { Question(id = "q$it", title = "Name $it?") },
                ),
                enabled = true,
                respond = { _, _, _ -> },
            )
        }
    }

    @Test fun oneQuestionSubmitsAnAnswer() {
        show(1)
        compose.onNodeWithText("Submit answer").assertIsDisplayed()
    }

    @Test fun severalQuestionsSubmitAnswers() {
        show(2)
        compose.onNodeWithText("Submit answers").assertIsDisplayed()
    }
}
