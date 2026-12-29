package com.tajchert.trefoil.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.tajchert.trefoil.core.model.ClientState
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.ConversationMessage
import com.tajchert.trefoil.core.model.InboxAggregationResult
import com.tajchert.trefoil.core.model.InboxMachineStatus
import com.tajchert.trefoil.core.model.InboxMachineSyncState
import com.tajchert.trefoil.core.model.Project
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.ThreadSummary
import com.tajchert.trefoil.ui.inbox.InboxUi
import com.tajchert.trefoil.ui.inbox.LocalInboxUi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncingIndicatorTest {
    @get:Rule val rule = createComposeRule()

    private val sampleThread = ThreadSummary("t1", "p1", "Sample thread", "completed")

    @Test
    fun threadListSyncingCoversEmptyStaleCacheAndReconnectWithoutBreakingLiveOrOffline() {
        // Empty local cache while connected and still waiting for live shell snapshot
        assertTrue(
            threadListSyncing(
                ClientState(
                    connection = ConnectionStatus.Connected,
                    shellLoaded = true,
                    shellLive = false,
                    threads = emptyList(),
                ),
            ),
        )
        // Cached threads shown while syncing latest live state
        assertTrue(
            threadListSyncing(
                ClientState(
                    connection = ConnectionStatus.Connected,
                    shellLoaded = true,
                    shellLive = false,
                    threads = listOf(sampleThread),
                ),
            ),
        )
        // Connecting / Reconnecting always syncing
        assertTrue(threadListSyncing(ClientState(connection = ConnectionStatus.Connecting)))
        assertTrue(threadListSyncing(ClientState(connection = ConnectionStatus.Reconnecting, threads = listOf(sampleThread))))
        // Pull-to-refresh syncing
        assertTrue(
            threadListSyncing(
                ClientState(connection = ConnectionStatus.Connected, shellLoaded = true, shellLive = true, threads = listOf(sampleThread)),
                isRefreshing = true,
            ),
        )
        // Live settled list is NOT syncing
        assertFalse(
            threadListSyncing(
                ClientState(connection = ConnectionStatus.Connected, shellLoaded = true, shellLive = true, threads = listOf(sampleThread)),
            ),
        )
        // Static test fixtures (shellLoaded = false, threads non-empty, Connected) are NOT falsely syncing
        assertFalse(
            threadListSyncing(
                ClientState(connection = ConnectionStatus.Connected, threads = listOf(sampleThread)),
            ),
        )
        // Disconnected idle is NOT syncing
        assertFalse(
            threadListSyncing(
                ClientState(connection = ConnectionStatus.Disconnected, shellLoaded = true, shellLive = false, threads = listOf(sampleThread)),
            ),
        )
    }

    @Test
    fun conversationSyncingCoversReconnectStaleShellAndInitialLoad() {
        // Draft or unselected thread never shows conversation syncing
        assertFalse(conversationSyncing(ClientState(connection = ConnectionStatus.Connecting, selectedThreadId = "t1"), isDraft = true))
        assertFalse(conversationSyncing(ClientState(connection = ConnectionStatus.Connecting, selectedThreadId = null), isDraft = false))

        // Connecting / Reconnecting / busy / cached shell / Connected-but-not-yet-canRead-empty
        assertTrue(conversationSyncing(ClientState(connection = ConnectionStatus.Connecting, selectedThreadId = "t1"), isDraft = false))
        assertTrue(conversationSyncing(ClientState(connection = ConnectionStatus.Reconnecting, selectedThreadId = "t1"), isDraft = false))
        assertTrue(conversationSyncing(ClientState(connection = ConnectionStatus.Connected, selectedThreadId = "t1", busy = true), isDraft = false))
        assertTrue(
            conversationSyncing(
                ClientState(connection = ConnectionStatus.Connected, selectedThreadId = "t1", shellLoaded = true, shellLive = false),
                isDraft = false,
            ),
        )
        assertTrue(
            conversationSyncing(
                ClientState(connection = ConnectionStatus.Connected, selectedThreadId = "t1", canRead = false),
                isDraft = false,
            ),
        )
        // Cached messages on screen while still awaiting live thread snapshot (canRead=false & canWrite=false)
        val env = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok")
        assertTrue(
            conversationSyncing(
                ClientState(
                    environment = env,
                    connection = ConnectionStatus.Connected,
                    selectedThreadId = "t1",
                    shellLoaded = true,
                    shellLive = true,
                    canRead = false,
                    canWrite = false,
                    messages = listOf(ConversationMessage("m1", "assistant", "Cached")),
                ),
                isDraft = false,
            ),
        )

        // Offline existing thread with empty messages shows offline waiting state, never "Nothing here yet"
        assertTrue(
            conversationOfflineEmpty(
                ClientState(
                    environment = env,
                    connection = ConnectionStatus.Disconnected,
                    selectedThreadId = "t1",
                ),
                isDraft = false,
            ),
        )
        assertFalse(
            conversationOfflineEmpty(
                ClientState(
                    environment = env,
                    connection = ConnectionStatus.Disconnected,
                    selectedThreadId = "t1",
                ),
                isDraft = true,
            ),
        )

        // Active live streaming run on a connected live shell does NOT falsely flash syncing during routine event refetch
        assertFalse(
            conversationSyncing(
                ClientState(
                    environment = env,
                    connection = ConnectionStatus.Connected,
                    selectedThreadId = "t1",
                    shellLoaded = true,
                    shellLive = true,
                    activeRunId = "run-1",
                    canRead = false,
                    canWrite = false,
                    messages = listOf(ConversationMessage("m1", "assistant", "Working…")),
                ),
                isDraft = false,
            ),
        )

        // Fully synced conversation is NOT syncing
        assertFalse(
            conversationSyncing(
                ClientState(
                    connection = ConnectionStatus.Connected,
                    selectedThreadId = "t1",
                    shellLoaded = true,
                    shellLive = true,
                    canRead = true,
                ),
                isDraft = false,
            ),
        )
    }

    @Test
    fun threadListShowsMachinePillSyncInsteadOfGlobalBannerOrEmptyStateWhenEmptyCacheNotLive() {
        rule.mainClock.autoAdvance = false
        val syncingEmptyCache = ClientState(
            environment = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok"),
            connection = ConnectionStatus.Connected,
            shellLoaded = true,
            shellLive = false,
            projects = listOf(Project("p1", "Proj")),
            threads = emptyList(),
        )
        rule.setContent {
            TrefoilTheme {
                ThreadList(syncingEmptyCache, select = {}, create = {})
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("machine-pill-syncing", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("thread-list-syncing-banner").assertDoesNotExist()
        rule.onNodeWithText("Your next idea starts here").assertDoesNotExist()
        rule.onNodeWithText("你的下一个想法，从这里开始").assertDoesNotExist()
    }

    @Test
    fun multiMachineShowsPerMachineSyncIndicatorWithoutGlobalBannerOrTopPillSpinner() {
        rule.mainClock.autoAdvance = false
        val envLocal = SavedEnvironment(id = "local", name = "local", baseUrl = "https://local.invalid", accessToken = "t1")
        val envMcl = SavedEnvironment(id = "mcl", name = "mcl", baseUrl = "https://mcl.invalid", accessToken = "t2")
        val state = ClientState(
            environment = envLocal,
            connection = ConnectionStatus.Connected,
            shellLoaded = true,
            shellLive = true,
            projects = listOf(Project("p1", "Proj")),
            threads = listOf(sampleThread),
        )
        val inboxUi = InboxUi(
            aggregation = InboxAggregationResult(
                machines = listOf(
                    InboxMachineStatus("local", "local", isCurrent = true, isSsh = false, syncState = InboxMachineSyncState.Live, entryCount = 1, needsYouCount = 0, lastSyncedAtMillis = 1_000L),
                    InboxMachineStatus("mcl", "mcl", isCurrent = false, isSsh = true, syncState = InboxMachineSyncState.Refreshing, entryCount = 0, needsYouCount = 0, lastSyncedAtMillis = null),
                ),
            ),
            savedEnvironments = listOf(envLocal, envMcl),
            scopedMachineIds = setOf("local", "mcl"),
            isRefreshing = true,
        )
        rule.setContent {
            TrefoilTheme {
                CompositionLocalProvider(LocalInboxUi provides inboxUi) {
                    ThreadList(state, select = {}, create = {})
                }
            }
        }
        rule.mainClock.advanceTimeBy(300)
        // Global banner is gone and the top "All (2)" pill must NOT spin globally.
        rule.onNodeWithTag("thread-list-syncing-banner").assertDoesNotExist()
        rule.onNodeWithTag("machine-pill-syncing", useUnmergedTree = true).assertDoesNotExist()
        // Only the actually syncing machine ("mcl") shows its syncing indicator; "local" stays calm.
        rule.onNodeWithTag("machine-chip-syncing-mcl", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("machine-chip-syncing-local", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun conversationShowsSyncingPlaceholderInsteadOfNothingHereYet() {
        rule.mainClock.autoAdvance = false
        val syncingConversation = ClientState(
            connection = ConnectionStatus.Reconnecting,
            selectedThreadId = "t1",
            projects = listOf(Project("p1", "Proj")),
            threads = listOf(sampleThread),
            messages = emptyList(),
            activities = emptyList(),
        )
        rule.setContent {
            TrefoilTheme {
                Conversation(
                    rawState = syncingConversation,
                    send = {},
                    interrupt = {},
                    respond = { _, _, _ -> },
                )
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("conversation-syncing-empty").assertIsDisplayed()
        rule.onNodeWithTag("conversation-header-syncing").assertIsDisplayed()
        rule.onNodeWithText("Nothing here yet").assertDoesNotExist()
        rule.onNodeWithText("暂无内容").assertDoesNotExist()
    }

    @Test
    fun offlineEmptyConversationShowsWaitingToReconnectInsteadOfNothingHereYet() {
        rule.mainClock.autoAdvance = false
        val offlineConversation = ClientState(
            environment = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok"),
            connection = ConnectionStatus.Disconnected,
            selectedThreadId = "t1",
            projects = listOf(Project("p1", "Proj")),
            threads = listOf(sampleThread),
            messages = emptyList(),
            activities = emptyList(),
        )
        rule.setContent {
            TrefoilTheme {
                Conversation(
                    rawState = offlineConversation,
                    send = {},
                    interrupt = {},
                    respond = { _, _, _ -> },
                )
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("conversation-offline-empty").assertIsDisplayed()
        rule.onNodeWithText("Nothing here yet").assertDoesNotExist()
        rule.onNodeWithText("暂无内容").assertDoesNotExist()
    }

    @Test
    fun cachedConversationAwaitingLiveSnapshotShowsWavyBarAndSyncNotice() {
        rule.mainClock.autoAdvance = false
        val cachedSyncing = ClientState(
            environment = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok"),
            connection = ConnectionStatus.Connected,
            shellLoaded = true,
            shellLive = true,
            canRead = false,
            canWrite = false,
            selectedThreadId = "t1",
            projects = listOf(Project("p1", "Proj")),
            threads = listOf(sampleThread),
            messages = listOf(ConversationMessage("m1", "assistant", "Stale cached reply")),
        )
        rule.setContent {
            TrefoilTheme {
                Conversation(
                    rawState = cachedSyncing,
                    send = {},
                    interrupt = {},
                    respond = { _, _, _ -> },
                )
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("conversation-syncing-bar").assertIsDisplayed()
        rule.onNodeWithTag("conversation-header-syncing").assertIsDisplayed()
        rule.onNodeWithTag("composer-syncing-notice").assertDoesNotExist()
        rule.onNodeWithTag("composer-connecting-notice").assertDoesNotExist()
        rule.onNodeWithText("Read only · reconnect to continue").assertDoesNotExist()
        rule.onNodeWithText("只读 · 重新连接以继续").assertDoesNotExist()
    }

    @Test
    fun newlyOpenedThreadWithStaleCanReadStillShowsLoadingInsteadOfEmptyHistory() {
        rule.mainClock.autoAdvance = false
        val openingThread = ClientState(
            environment = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok"),
            connection = ConnectionStatus.Connected,
            shellLoaded = true,
            shellLive = true,
            canRead = true,
            canWrite = false,
            canWriteThreads = true,
            selectedThreadId = "t2",
            projects = listOf(Project("p1", "Proj")),
            threads = listOf(sampleThread, ThreadSummary("t2", "p1", "Other thread", "completed")),
            messages = emptyList(),
            activities = emptyList(),
        )
        assertTrue(conversationSyncing(openingThread, isDraft = false))
        rule.setContent {
            TrefoilTheme {
                Conversation(
                    rawState = openingThread,
                    send = {},
                    interrupt = {},
                    respond = { _, _, _ -> },
                )
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("conversation-syncing-empty").assertIsDisplayed()
        rule.onNodeWithText("Nothing here yet").assertDoesNotExist()
        rule.onNodeWithText("暂无内容").assertDoesNotExist()
    }

    @Test
    fun watchCacheMergeImmediatelyEntersLoadingWhenSwitchingToUncachedThread() {
        val env = SavedEnvironment(id = "e1", name = "Mac", baseUrl = "https://example.invalid", accessToken = "tok")
        val cache = com.tajchert.trefoil.ui.watch.WatchStateCache()
        val previous = ClientState(
            environment = env,
            connection = ConnectionStatus.Connected,
            shellLoaded = true,
            shellLive = true,
            canRead = true,
            canWrite = true,
            canWriteThreads = true,
            selectedThreadId = "t1",
            threads = listOf(sampleThread, ThreadSummary("t2", "p1", "Second thread", "completed")),
            messages = listOf(ConversationMessage("m1", "assistant", "Old thread message")),
        )
        val merged = cache.merge(previous, activeThreadId = "t2", savedEnvironments = listOf(env))
        assertTrue(merged.selectedThreadId == "t2")
        assertTrue(merged.messages.isEmpty())
        assertFalse(merged.canRead)
        assertFalse(merged.canWrite)
        assertTrue(conversationSyncing(merged, isDraft = false))
    }
}
