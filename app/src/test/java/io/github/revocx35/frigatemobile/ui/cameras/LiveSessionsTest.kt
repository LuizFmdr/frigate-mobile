package io.github.revocx35.frigatemobile.ui.cameras

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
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

    @Test fun aViewThatLeavesInTheBackgroundDoesNotPlayOnReturn() = runTest {
        val live = sessions()
        val card = live.session("porch")
        live.retain(card)
        runCurrent()
        live.foreground = false
        live.release(card)
        live.foreground = true
        runCurrent()
        assertEquals(emptyList<String>(), live.playing)
    }

    /** Leaving a camera with its sound on: the grid's card shows the same stream and must carry on. */
    @Test fun turningTheSoundOffKeepsTheConnection() = runTest {
        val connections = mutableListOf<Boolean>() // with sound?
        val live = LiveSessions(backgroundScope) { s -> s.attempts.collectLatest { connections += it.audio; awaitCancellation() } }
        val front = live.session("front")
        live.retain(front) // the grid
        runCurrent()
        live.retain(front) // the camera screen, unmuted
        live.listen(front, true)
        runCurrent()
        assertEquals("sound needs a new connection", listOf(false, true), connections)
        live.listen(front, false)
        live.release(front)
        runCurrent()
        assertEquals(listOf(false, true), connections)
        // The next one (network drop, back from the background) doesn't ask for sound nobody hears.
        live.foreground = false
        live.foreground = true
        runCurrent()
        assertEquals(listOf(false, true, false), connections)
        live.listen(front, true)
        runCurrent()
        assertEquals(listOf(false, true, false, true), connections)
    }
}
