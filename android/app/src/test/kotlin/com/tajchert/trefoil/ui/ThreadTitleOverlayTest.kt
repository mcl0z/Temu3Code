package com.tajchert.trefoil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThreadTitleOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun titleIgnoresPageTranslationAndReturnsToItsRowWhenTheHeaderChanges() {
        val progress = mutableStateOf(0.5f)
        val thread = mutableStateOf("selected")
        val key = ConversationRouteKey("env", "selected", null)
        compose.setContent {
            Box(Modifier.size(300.dp).background(Color.Black).testTag("pages")) {
                ThreadTitleHost(singlePane = true) { host ->
                    for (chat in listOf(false, true)) {
                        val links = remember(chat) { ThreadTitleLinks(host!!, key, chat, progress) }
                        CompositionLocalProvider(LocalThreadTitleLinks provides links) {
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                translationX = if (chat) 100.dp.toPx() else -30.dp.toPx()
                            }.then(links.trackPage)) {
                                Box(Modifier.offset(50.dp, if (chat) 20.dp else 220.dp)
                                    .travelWithThread("env", if (chat) thread.value else "selected")
                                    .size(40.dp, 20.dp).background(Color.Red))
                            }
                        }
                    }
                }
            }
        }
        fun redAt(x: Int, y: Int): Float {
            val pixels = compose.onNodeWithTag("pages").captureToImage().toPixelMap()
            return pixels[x * pixels.width / 300, y * pixels.height / 300].red
        }
        assertTrue("one title midway", redAt(70, 130) > 0.6f)
        assertTrue("no extra row", redAt(40, 230) < 0.1f)
        assertTrue("no extra header", redAt(170, 30) < 0.1f)
        compose.runOnIdle { progress.value = 0.8f }
        assertTrue("towards header", redAt(70, 70) > 0.9f)
        compose.runOnIdle { progress.value = 0.2f }
        assertTrue("reverse towards row", redAt(70, 190) > 0.9f)
        compose.runOnIdle { thread.value = "other" }
        assertTrue("row restored", redAt(40, 230) > 0.9f)
        assertTrue("unrelated header untouched", redAt(170, 30) > 0.9f)
        assertTrue("no stale layer", redAt(70, 190) < 0.1f)
    }
}
