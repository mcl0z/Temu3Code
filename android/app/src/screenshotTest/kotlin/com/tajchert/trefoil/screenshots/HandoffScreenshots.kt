package com.tajchert.trefoil.screenshots

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.HandoffProjectChoice
import com.tajchert.trefoil.core.model.HandoffRequest
import com.tajchert.trefoil.core.model.HandoffRequestStatus
import com.tajchert.trefoil.core.model.HandoffState
import com.tajchert.trefoil.core.model.ThreadHandoff
import com.tajchert.trefoil.core.model.ThreadHandoffOption
import com.tajchert.trefoil.ui.AdoptThreadCard
import com.tajchert.trefoil.ui.ContinueElsewhereContent
import com.tajchert.trefoil.ui.Conversation
import com.tajchert.trefoil.ui.HandoffOptionsLoad
import com.tajchert.trefoil.ui.HandoffRequestCard
import com.tajchert.trefoil.ui.HandoffUi
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.ThreadAdoption
import com.tajchert.trefoil.ui.ThreadHandoffBar
import com.tajchert.trefoil.ui.ThreadMovedDivider

private val fx = ConversationFixtures

@Composable
private fun Frame(dark: Boolean = false, content: @Composable () -> Unit) {
    PinnedTheme(darkTheme = dark) {
        CompositionLocalProvider(LocalFixedClock provides fx.now) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) { content() }
        }
    }
}

private fun moved(state: HandoffState, lastError: String? = null) =
    ThreadHandoff(state, "h1", "env-mini", "Mac mini", threadId = if (state == HandoffState.Departed) "t-mini" else null, lastError = lastError)

private fun withHandoff(handoff: ThreadHandoff): ClientState = fx.chatState().let { it.copy(selectedThreadHandoff = handoff) }

private val savedMini = HandoffUi(canMove = true, machineNames = mapOf("env-mini" to "Mac mini"))

private val options = HandoffOptionsLoad.Loaded(listOf(
    ThreadHandoffOption("env-mini", "Mac mini"),
    ThreadHandoffOption("env-vps", "VPS", reason = "No matching project", projectSelectionRequired = true,
        projectChoices = listOf(HandoffProjectChoice("p-trefoil", "trefoil", "/srv/code/trefoil"))),
    ThreadHandoffOption("env-laptop", "Laptop", reason = "Offline"),
))

/** A thread that moved: the composer is replaced by the banner pointing at the continuation. */
@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 640)
@Composable
fun Handoff_Departed_Screen_Light() = Frame { Conversation(withHandoff(moved(HandoffState.Departed)), send = {}, interrupt = {}, respond = { _, _, _ -> }, onBack = {}, onOpenAgents = null, handoff = savedMini) }

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Handoff_Departed_Screen_Dark() = Frame(dark = true) { Conversation(withHandoff(moved(HandoffState.Departed)), send = {}, interrupt = {}, respond = { _, _, _ -> }, onBack = {}, onOpenAgents = null, handoff = savedMini) }

/** Every banner state, as it sits above (or instead of) the composer. */
@Composable
private fun Bars(dark: Boolean) = Frame(dark) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ThreadHandoffBar(moved(HandoffState.Pending), "t", savedMini)
        ThreadHandoffBar(moved(HandoffState.Departing), "t", savedMini)
        ThreadHandoffBar(moved(HandoffState.Departed), "t", HandoffUi())
        ThreadHandoffBar(moved(HandoffState.Failed, "The Mac mini has no copy of this repository."), "t", savedMini)
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun Handoff_Bars_Light() = Bars(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Handoff_Bars_Dark() = Bars(true)

/** The agent asks to move: machines from `threadHandoff.options`, one needing a project, one offline. */
@Composable
private fun Request(dark: Boolean) = Frame(dark) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HandoffRequestCard(HandoffRequest("i1", "t", HandoffRequestStatus.Pending, environmentId = "env-mini", label = "Mac mini"),
            HandoffUi(canMove = true, options = mapOf("t" to options)))
        HandoffRequestCard(HandoffRequest("i2", "t", HandoffRequestStatus.Accepted, acceptedLabel = "Mac mini"), HandoffUi(canMove = true))
        HandoffRequestCard(HandoffRequest("i3", "t", HandoffRequestStatus.Declined), HandoffUi(canMove = true))
        HandoffRequestCard(HandoffRequest("i4", "t", HandoffRequestStatus.Pending, inherited = true), HandoffUi(canMove = true))
        ThreadMovedDivider("Laptop")
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun Handoff_Request_Light() = Request(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Handoff_Request_Dark() = Request(true)

/** Disconnected: the request stays visible but cannot be answered. */
@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun Handoff_Request_Offline_Light() = Frame {
    Column(Modifier.padding(16.dp)) { HandoffRequestCard(HandoffRequest("i1", "t", HandoffRequestStatus.Pending, environmentId = "env-mini", label = "Mac mini"), HandoffUi()) }
}

/** "Continue on another machine…" from the thread menu, after the server refused a first try. */
@Composable
private fun Sheet(dark: Boolean) = Frame(dark) {
    ContinueElsewhereContent("t", HandoffUi(canMove = true, options = mapOf("t" to options), sheetError = "Could not move the thread."))
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400)
@Composable
fun Handoff_Sheet_Light() = Sheet(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Handoff_Sheet_Dark() = Sheet(true)

/** A thread moved here over a limited link: ready to take over, refused, offline, in flight, and of an uncertain outcome. */
@Composable
private fun Adopt(dark: Boolean) = Frame(dark) {
    val adoption = ThreadAdoption("env", "t", "Laptop")
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AdoptThreadCard(adoption, HandoffUi(adoption = adoption, canAdopt = true))
        val refused = adoption.copy(error = "Only someone who can run agents on this machine can take it over.")
        AdoptThreadCard(refused, HandoffUi(adoption = refused, canAdopt = true))
        AdoptThreadCard(adoption, HandoffUi(adoption = adoption, adoptBlockedReason = "Reconnect to take it over."))
        AdoptThreadCard(adoption.copy(inFlight = true), HandoffUi(adoption = adoption, canAdopt = true))
        AdoptThreadCard(adoption.copy(uncertain = true), HandoffUi(adoption = adoption, canAdopt = true))
    }
}

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 1080)
@Composable
fun Handoff_Adopt_Light() = Adopt(false)

@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 1080, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Handoff_Adopt_Dark() = Adopt(true)
