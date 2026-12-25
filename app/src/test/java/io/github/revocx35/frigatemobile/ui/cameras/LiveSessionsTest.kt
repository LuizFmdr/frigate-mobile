package io.github.revocx35.frigatemobile.ui.cameras

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSessionsTest {
    private val started = mutableListOf<String>()
    private val stopped = mutableListOf<String>()

    private fun TestScope.sessions() = LiveSessions(backgroundScope, keepMs = 10_000) { s ->
        started += s.stream
        try { awaitCancellation() } finally { stopped += s.stream }
    }

    @Test fun aStreamShownAgainSoonCarriesOn() = runTest {
        val live = sessions()
        val card = live.session("porch")
        live.retain(card)
        runCurrent()
        live.release(card) // scrolled off
        advanceTimeBy(3_000)
        live.retain(live.session("porch")) // back on screen
        advanceTimeBy(30_000)
        assertEquals(listOf("porch"), started)
        assertEquals(emptyList<String>(), stopped)
    }

    @Test fun aStreamNobodyShowsStopsAfterTheKeepTime() = runTest {
        val live = sessions()
        val card = live.session("porch")
        live.retain(card)
        runCurrent()
        live.release(card)
        advanceTimeBy(9_000)
        assertEquals(listOf("porch"), live.playing)
        advanceTimeBy(2_000)
        assertEquals(emptyList<String>(), live.playing)
        assertEquals(listOf("porch"), stopped)
        // Shown again later: a new connection.
        live.retain(live.session("porch"))
        runCurrent()
        assertEquals(listOf("porch", "porch"), started)
    }

    @Test fun twoViewsOfOneStreamShareIt() = runTest {
        val live = sessions()
        val grid = live.session("front")
        live.retain(grid)
        live.retain(live.session("front")) // the camera screen, same stream
        runCurrent()
        live.release(grid)
        advanceTimeBy(60_000)
        assertEquals(listOf("front"), started)
        assertEquals(listOf("front"), live.playing)
    }

    @Test fun nothingPlaysInTheBackground() = runTest {
        val live = sessions()
        live.retain(live.session("porch"))
        live.retain(live.session("yard"))
        runCurrent()
        live.foreground = false
        runCurrent()
        assertEquals(emptyList<String>(), live.playing)
        assertEquals(listOf("porch", "yard"), stopped.sorted())
        live.foreground = true
        runCurrent()
        assertEquals(listOf("porch", "porch", "yard", "yard"), started.sorted())
    }

    @Test fun aStreamLeftInTheBackgroundIsNotStartedOnReturn() = runTest {
        val live = sessions()
        val card = live.session("porch")
        live.retain(card)
        runCurrent()
        live.release(card)
        live.foreground = false
        advanceTimeBy(11_000)
        live.foreground = true
        runCurrent()
        assertEquals(listOf("porch"), started)
        assertEquals(emptyList<String>(), live.playing)
    }
}
