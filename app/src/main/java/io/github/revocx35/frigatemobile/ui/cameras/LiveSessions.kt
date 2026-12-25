package io.github.revocx35.frigatemobile.ui.cameras

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a playback attempt depends on: a change starts a new attempt (new socket and player). */
internal data class Attempt(val generation: Int = 0, val software: Boolean = false, val audio: Boolean = false)

/**
 * One go2rtc stream playing for whoever shows it (a grid card, the camera screen, its full screen view). The views
 * attach their surface to [player]; the session itself outlives them for a short time (see [LiveSessions]).
 */
@Stable
class LiveSession internal constructor(val stream: String) {
    /** The player while a stream is connected, else null. */
    var player by mutableStateOf<ExoPlayer?>(null)
        internal set
    /** Decoded video is reaching the screen. */
    var showingVideo by mutableStateOf(false)
        internal set
    /** The view whose surface has a frame of the current player. */
    var shownOn by mutableStateOf<PlayerView?>(null)
        internal set
    /** Why the last try failed, while it reconnects. */
    var status by mutableStateOf<String?>(null)
        internal set
    /** Set when go2rtc can't play this stream at all (refused, no decoder): the views show their fallback. */
    var unavailable by mutableStateOf<String?>(null)
        internal set
    /** Sound failed (decoder or stalled audio clock): plays video only. */
    var noSound by mutableStateOf(false)
        internal set

    internal val attempts = MutableStateFlow(Attempt())
    internal var failures = 0
    internal var everPlayed = false
    internal var users = 0
    internal var listeners = 0
    internal var job: Job? = null
    internal var closing: Job? = null

    /**
     * The views that want the video, newest last. A player draws on one surface only, and two screens are composed at
     * once while one opens or a back swipe is held: the newest gets it, and gives it back if the swipe is cancelled.
     */
    private val views = mutableListOf<PlayerView>()

    internal fun attach(view: PlayerView) {
        if (view !in views) views += view
        giveVideoToNewest()
    }

    internal fun detach(view: PlayerView) {
        views -= view
        giveVideoToNewest()
        view.player = null
    }

    private fun giveVideoToNewest() {
        val newest = views.lastOrNull()
        if (shownOn !== newest) shownOn = null
        newest?.player = player // before the others let go, so the decoder always has a surface
        views.forEach { if (it !== newest) it.player = null }
    }

    internal fun firstFrameRendered() {
        shownOn = views.lastOrNull()
    }

    /** Sound is asked for while someone listens (unmuted) and it hasn't failed. */
    private val wantsAudio get() = listeners > 0 && !noSound

    /** Connects again, with sound only if someone listens now. */
    internal fun restart(software: Boolean = attempts.value.software) =
        attempts.update { Attempt(it.generation + 1, software, wantsAudio) }

    /**
     * Turning the sound on reconnects with audio. Turning it off only mutes, so leaving a camera with the sound on
     * doesn't cut its video in the grid: the next connection asks for video only.
     */
    internal fun updateAudio() {
        player?.volume = if (listeners > 0) 1f else 0f
        if (wantsAudio || noSound) attempts.update { it.copy(audio = wantsAudio) }
    }
}

/**
 * The live streams of one connection. A stream plays while a view shows it and for [keepMs] after the last one goes
 * away, so a card scrolled off and back, or a screen left and opened again shortly after, carries on with the same
 * connection and player. After that it closes: a camera that stays off screen uses no data or decoder. While the app
 * is in the background ([foreground] false) nothing plays; the sessions start again when it returns.
 */
@Stable
class LiveSessions(
    private val scope: CoroutineScope,
    private val keepMs: Long = KEEP_MS,
    private val play: suspend (LiveSession) -> Unit,
) {
    private val sessions = mutableMapOf<String, LiveSession>()

    var foreground = true
        set(value) {
            if (field == value) return
            field = value
            // A stream nobody shows doesn't survive a trip to the background.
            if (!value) sessions.values.filter { it.users == 0 }.forEach(::close)
            sessions.values.forEach { update(it) }
        }

    /** The session of [stream] (not started until a view [retain]s it). */
    fun session(stream: String): LiveSession = sessions.getOrPut(stream) { LiveSession(stream) }

    fun retain(session: LiveSession) {
        session.users++
        session.closing?.cancel()
        session.closing = null
        sessions[session.stream] = session
        update(session)
    }

    fun release(session: LiveSession) {
        if (--session.users > 0) return
        if (!foreground) return close(session) // else it would play again on return, with no view
        session.closing = scope.launch {
            delay(keepMs)
            close(session)
        }
    }

    /** A view that plays the sound (unmuted) starts or stops showing [session]. */
    fun listen(session: LiveSession, on: Boolean) {
        session.listeners += if (on) 1 else -1
        session.updateAudio()
    }

    /** Connects every stream again, also those that were refused (pull to refresh). */
    fun restartAll() = sessions.values.forEach { s ->
        s.failures = 0
        s.unavailable = null
        s.restart()
    }

    fun closeAll() = sessions.values.toList().forEach { it.users = 0; close(it) }

    /** Plays while the app is in the foreground and someone shows it (or showed it less than [keepMs] ago). */
    private fun update(session: LiveSession) {
        val run = foreground && (session.users > 0 || session.closing != null)
        if (run && session.job == null) {
            session.restart()
            session.job = scope.launch { play(session) }
        } else if (!run) {
            session.job?.cancel()
            session.job = null
        }
    }

    private fun close(session: LiveSession) {
        if (session.users > 0) return
        session.closing?.cancel()
        session.closing = null
        session.job?.cancel()
        session.job = null
        if (sessions[session.stream] === session) sessions.remove(session.stream)
    }

    /** Streams playing now (tests). */
    internal val playing: List<String> get() = sessions.values.filter { it.job != null }.map { it.stream }

    companion object {
        /** How long a stream nobody shows keeps playing. */
        const val KEEP_MS = 10_000L
    }
}

val LocalLiveSessions = staticCompositionLocalOf<LiveSessions> { error("No live sessions") }

/** The session of [stream], shown by the calling view while it is in the composition. */
@Composable
fun rememberLiveSession(stream: String): LiveSession {
    val sessions = LocalLiveSessions.current
    val session = remember(sessions, stream) { sessions.session(stream) }
    DisposableEffect(session) {
        sessions.retain(session)
        onDispose { sessions.release(session) }
    }
    return session
}
