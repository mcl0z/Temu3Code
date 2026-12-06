package com.tajchert.trefoil.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.tajchert.trefoil.core.model.ConversationMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The share action next to Copy on an assistant reply (T3 mobile `AssistantShareButton`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareTextTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun reply(text: String) = ConversationMessage(id = "m", role = "assistant", text = text, ordinal = 1)

    @Test fun chooserCarriesThePlainTextOfTheReply() {
        val chooser = shareTextIntent("Hello **there**", subject = "Build summary")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Hello **there**", send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("Build summary", send.getStringExtra(Intent.EXTRA_SUBJECT))
    }

    @Test fun veryLongRepliesAreCappedBelowTheBinderLimit() {
        val send = shareTextIntent("x".repeat(SHARE_TEXT_LIMIT + 10)).getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(SHARE_TEXT_LIMIT + 1, send.getStringExtra(Intent.EXTRA_TEXT)!!.length)
    }

    @Test fun shareButtonOpensTheChooserForAnAssistantReply() {
        compose.setContent { MaterialTheme { MessageRow(reply("Done."), stacked = false, showMetadata = true) } }
        compose.onNodeWithContentDescription("Share response").performClick()
        val started = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
            ?: shadowOf(compose.activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_CHOOSER, started.action)
    }

    @Test fun blankRepliesHaveNoShareButton() {
        assertFalse(shareText(ApplicationProvider.getApplicationContext(), "  "))
        compose.setContent { MaterialTheme { MessageRow(reply(" "), stacked = false, showMetadata = true) } }
        compose.onAllNodesWithContentDescription("Share response").assertCountEquals(0)
    }
}
