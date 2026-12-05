package com.tajchert.trefoil.screenshots

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.tajchert.trefoil.ui.LocalFixedClock
import com.tajchert.trefoil.ui.TrefoilTheme
import com.tajchert.trefoil.ui.issues.LocalIssueClock
import com.tajchert.trefoil.ui.issues.LocalIssueTimeZone
import java.time.Instant
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * The one instant and time zone every screenshot test renders at. Fixtures count their times back from [NOW] ([ScreenshotFixtures.ago]
 * and friends) and [PinnedTheme] hands the same instant to the UI, so relative labels ("3m") and clock times ("4:40 PM") cannot depend
 * on when or where the suite runs.
 */
object PinnedTime {
    val NOW: Instant = Instant.parse("2026-01-01T10:04:12Z")
    val nowMillis: Long = NOW.toEpochMilli()

    init {
        // Clock-time labels format in the JVM default zone; the suite renders in UTC on every machine.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    /** Touching this runs the initializer, so the zone is pinned before the first label is formatted. */
    fun ensure() = Unit
}

/** The clock and zone of [PinnedTime], for previews that render [com.tajchert.trefoil.ui.TrefoilApp] (it brings its own theme). */
@Composable
fun PinnedClock(content: @Composable () -> Unit) {
    PinnedTime.ensure()
    CompositionLocalProvider(
        LocalFixedClock provides PinnedTime.nowMillis,
        LocalIssueClock provides { PinnedTime.nowMillis },
        LocalIssueTimeZone provides ZoneOffset.UTC,
        content = content,
    )
}

/** [TrefoilTheme] with the clock and zone pinned to [PinnedTime]. A preview can still provide its own clock inside. */
@Composable
fun PinnedTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    PinnedClock { TrefoilTheme(darkTheme = darkTheme, content = content) }
}
