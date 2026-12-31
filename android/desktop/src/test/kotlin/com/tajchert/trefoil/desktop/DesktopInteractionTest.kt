package com.tajchert.trefoil.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.tajchert.trefoil.ui.shell.ShortcutId
import com.tajchert.trefoil.ui.shell.ShortcutTable
import com.tajchert.trefoil.core.model.ConnectFailure
import com.tajchert.trefoil.core.model.PairingException
import com.tajchert.trefoil.core.ssh.SshConnectionException
import java.awt.Rectangle
import org.junit.Assert.*
import org.junit.Test

class DesktopInteractionTest {
    @Test fun retryNetworkLossButStopOnRejectedCredentialsAndIdentityChanges() {
        assertTrue(retryDesktopConnection(PairingException("offline", ConnectFailure.Unreachable)))
        assertTrue(retryDesktopConnection(SshConnectionException("timeout", transientNetworkFailure = true)))
        assertFalse(retryDesktopConnection(SshConnectionException("login")))
        for (reason in listOf(ConnectFailure.AuthRejected, ConnectFailure.Identity, ConnectFailure.Denied, ConnectFailure.UrlPolicy)) {
            assertFalse(retryDesktopConnection(PairingException("stop", reason)))
        }
    }

    @Test fun reconnectBackoffContinuesAfterLongOutages() {
        assertEquals(listOf(300L, 2000L, 5000L, 15000L, 30000L, 30000L),
            (0..5).map(::desktopReconnectDelayMillis))
        assertEquals(30000L, desktopReconnectDelayMillis(100))
    }

    @Test fun disconnectedMonitorFallsBackInsideUsableScreen() {
        val saved = DesktopWindowGeometry(1600, 960, 2000, 50)
        val primary = Rectangle(0, 0, 1024, 700)
        val restored = resolveWindowGeometry(saved, listOf(primary))
        assertEquals(1024, restored.width)
        assertEquals(700, restored.height)
        assertNull(restored.savedX)
        assertNull(restored.savedY)
        val compact = resolveWindowGeometry(saved, listOf(Rectangle(0, 0, 720, 500)))
        assertEquals(720, compact.width)
        assertEquals(500, compact.height)
        val second = Rectangle(1920, 0, 1920, 1080)
        val dual = resolveWindowGeometry(saved, listOf(primary, second))
        assertEquals(2000, dual.savedX)
        assertEquals(1600, dual.width)
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun shiftedMainRowPlusZoomsWithoutChangingOtherShortcuts() {
        val zoom = ShortcutTable.single { it.id == ShortcutId.ZoomIn }.chords
        val main = zoom.single { it.key == Key.Equals }
        fun press(key: Key, shift: Boolean = false, alt: Boolean = false) = KeyEvent(
            key, KeyEventType.KeyDown, isCtrlPressed = main.ctrl, isMetaPressed = main.meta,
            isShiftPressed = shift, isAltPressed = alt,
        )
        assertEquals("+", main.parts.last())
        assertTrue(main.matches(press(Key.Equals)))
        assertTrue(main.matches(press(Key.Equals, shift = true)))
        assertFalse(main.matches(press(Key.Equals, shift = true, alt = true)))
        assertTrue(zoom.any { it.matches(press(Key.NumPadAdd)) })
        val find = ShortcutTable.single { it.id == ShortcutId.FindInThread }
        assertFalse(find.chords.any { it.matches(press(Key.F, shift = true)) })
    }
}
