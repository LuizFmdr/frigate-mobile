package io.github.revocx35.frigatemobile.ui.cameras

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.revocx35.frigatemobile.core.FrigateException
import io.github.revocx35.frigatemobile.core.MseStream
import io.github.revocx35.frigatemobile.core.toUserMessage
import io.github.revocx35.frigatemobile.data.Connection
import io.github.revocx35.frigatemobile.data.Frame
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.min
import kotlinx.coroutines.withContext

/**
 * A camera's live view. With a go2rtc stream ([go2rtcStream]) it plays the camera's own stream (full resolution
 * and frame rate) over go2rtc's MSE websocket; without one, or when that stream can't be played, it shows Frigate's
 * MJPEG feed ([mjpegUrl]) and says why. Until the video arrives it shows the camera's last picture ([camera]'s entry
 * in the connection's frame cache), which it keeps up to date while the video plays.
 */
@Composable
fun LiveView(
    camera: String,
    go2rtcStream: String?,
    mjpegUrl: String,
    contentDescription: String,
    muted: Boolean,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    /** Replaces the MJPEG fallback (and its explanation), e.g. still frames in the camera grid. */
    fallbackContent: (@Composable () -> Unit)? = null,
    /** Drawn over the picture; true while live video is on screen (a name and state light, for example). */
    overlay: @Composable BoxScope.(live: Boolean) -> Unit = {},
) {
    val session = go2rtcStream?.let { rememberLiveSession(it) }
    val fallback = session?.unavailable
    if (fallbackContent != null && (session == null || fallback != null)) {
        Box(modifier) {
            fallbackContent()
            overlay(false)
        }
    } else if (session == null || fallback != null) {
        var playing by remember(mjpegUrl) { mutableStateOf(false) }
        Box(modifier) {
            MjpegView(mjpegUrl, contentDescription, Modifier.fillMaxSize(), contentScale) { playing = it }
            fallback?.let { reason ->
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    contentColor = Color.White,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).testTag("live_fallback"),
                ) {
                    Text("MJPEG · full stream unavailable: $reason", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                }
            }
            overlay(playing)
        }
    } else {
        // Another stream gets its own surface, so a session only ever knows the views that show it.
        key(session) { MseView(session, camera, contentDescription, muted, modifier, contentScale, overlay) }
    }
}

/**
 * Shows a [LiveSession]: its player on this view's surface, and the camera's last picture on top until that surface
 * has a frame (no black, no size jump). While the video plays, a small copy of it goes to the frame cache every
 * [CAPTURE_MS], so the picture is there when the camera is shown again.
 */
@OptIn(UnstableApi::class)
@Composable
private fun MseView(
    session: LiveSession,
    camera: String,
    contentDescription: String,
    muted: Boolean,
    modifier: Modifier,
    contentScale: ContentScale,
    overlay: @Composable BoxScope.(live: Boolean) -> Unit,
) {
    val conn = LocalConnection.current
    val sessions = LocalLiveSessions.current
    DisposableEffect(session, muted) {
        if (!muted) sessions.listen(session, true)
        onDispose { if (!muted) sessions.listen(session, false) }
    }
    val exo = session.player
    var view by remember { mutableStateOf<PlayerView?>(null) }
    // Not while another view has the video: this one's surface keeps an old frame then.
    val live = session.showingVideo && view != null && session.shownOn === view
    LaunchedEffect(view, exo, live) {
        val v = view ?: return@LaunchedEffect
        if (!live || exo == null) return@LaunchedEffect
        while (true) {
            capture(v, exo) { conn.frames.put(camera, Frame(it)) }
            delay(CAPTURE_MS)
        }
    }
    // The picture fades out once the video is on screen; it is back at once when the video stops.
    val cover = remember { Animatable(1f) }
    LaunchedEffect(live) { if (live) cover.animateTo(0f, tween(COVER_FADE_MS)) else cover.snapTo(1f) }

    Box(modifier.background(Color.Black).testTag("live").semantics { this.contentDescription = contentDescription }, contentAlignment = Alignment.Center) {
        if (exo != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setEnableComposeSurfaceSyncWorkaround(true) // Android 14 stretches the video when the view changes size
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT) // the last picture is drawn above
                        view = this
                    }
                },
                update = { v ->
                    session.attach(v)
                    v.resizeMode = if (contentScale == ContentScale.Crop) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                onRelease = { v ->
                    session.detach(v)
                    if (view === v) view = null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (live) Box(Modifier.fillMaxSize().testTag("live_video"))
        if (cover.value > 0f) {
            // Read again whenever the cover shows: the newest picture of this camera.
            val frame = remember(live) { conn.frames[camera] }
            if (frame != null) {
                KeptPicture(frame, null, contentScale, Modifier.graphicsLayer { alpha = cover.value }.testTag("live_picture"))
            } else if (!live) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
            }
        }
        val status = session.status
        if (!live && status != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.align(Alignment.TopCenter).padding(8.dp), // the name is at the bottom
            ) {
                Text("$status\nReconnecting…", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        if (live && session.noSound && !muted) {
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).testTag("no_sound"),
            ) {
                Text("No sound for this camera", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
            }
        }
        overlay(live)
    }
}

/** Copies the video frame on [view]'s surface into a bitmap at most [CAPTURE_WIDTH] wide, then hands it to [onFrame]. */
@OptIn(UnstableApi::class)
private suspend fun capture(view: PlayerView, exo: ExoPlayer, onFrame: (Bitmap) -> Unit) {
    val surface = view.videoSurfaceView as? SurfaceView ?: return
    val size = exo.videoSize
    if (size.width <= 0 || size.height <= 0 || !surface.holder.surface.isValid) return
    val width = size.width * size.pixelWidthHeightRatio
    val scale = min(1f, CAPTURE_WIDTH / width)
    // Older Android versions copy on the calling thread: not on the main one.
    withContext(Dispatchers.Default) {
        val bitmap = createBitmap((width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
        try {
            PixelCopy.request(surface, bitmap, { result -> if (result == PixelCopy.SUCCESS) onFrame(bitmap) }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            // The surface went away in the meantime.
        }
    }
}

/**
 * Plays [session]'s stream until cancelled: an ExoPlayer fed from [MseStream], one websocket per attempt. The stream is
 * opened before the player exists, so a refused stream (no go2rtc stream, role without access) falls back at once.
 * Network drops reconnect with a growing pause; a hardware decoder failure retries once with software decoders.
 * Live latency is kept low by playing slightly faster whenever more than ~1.5 s is buffered.
 */
@OptIn(UnstableApi::class)
internal suspend fun playLive(session: LiveSession, context: Context, conn: Connection, hevc: Boolean) {
    session.attempts.collectLatest { attempt -> session.playOnce(attempt, context, conn, hevc) }
}

@OptIn(UnstableApi::class)
private suspend fun LiveSession.playOnce(attempt: Attempt, context: Context, conn: Connection, hevc: Boolean) = coroutineScope {
    showingVideo = false
    if (failures > 0) delay(min(15_000L, 1_000L shl failures.coerceAtMost(4)))
    val withAudio = attempt.audio
    val url = conn.client.urls.mse(stream)
    val mse = try {
        MseStream.open(conn.http, url, MseStream.codecs(hevc, audio = withAudio))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Refused or not negotiable: the camera can't be played this way, show MJPEG instead.
        if (!everPlayed && (e is FrigateException.Forbidden || e is FrigateException.NotFound || e is FrigateException.Protocol || failures >= 2)) {
            unavailable = e.toUserMessage()
        } else {
            status = e.toUserMessage()
            failures++
            restart()
        }
        return@coroutineScope
    }
    val renderers = LiveRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .apply { if (attempt.software) setMediaCodecSelector(softwareFirst()) }
    val load = DefaultLoadControl.Builder().setBufferDurationsMs(500, 4_000, 250, 250).build()
    val extractors = ExtractorsFactory { arrayOf<Extractor>(FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED, 0)) }
    val source = ProgressiveMediaSource.Factory({ MseDataSource(mse) }, extractors)
        .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0)) // reconnect ourselves, with a new socket
        .createMediaSource(MediaItem.fromUri(url.toString()))
    val exo = ExoPlayer.Builder(context, renderers).setLoadControl(load).build()
    exo.addListener(object : Player.Listener {
        override fun onRenderedFirstFrame() {
            everPlayed = true
            showingVideo = true
            firstFrameRendered()
            status = null
            failures = 0
        }

        override fun onPlayerError(e: PlaybackException) {
            showingVideo = false
            val audioFailed = e is ExoPlaybackException && e.type == ExoPlaybackException.TYPE_RENDERER &&
                e.rendererFormat?.sampleMimeType?.startsWith("audio/") == true
            if (audioFailed) {
                dropSound() // reconnects without audio
                return
            }
            val decoder = e.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                (e is ExoPlaybackException && e.type == ExoPlaybackException.TYPE_RENDERER)
            when {
                decoder && !attempt.software -> restart(software = true)
                decoder -> unavailable = "this phone can't decode the camera's video"
                !everPlayed && failures >= 2 -> unavailable = (e.cause as? Exception)?.toUserMessage() ?: e.errorCodeName
                else -> {
                    status = (e.cause as? Exception)?.toUserMessage() ?: e.errorCodeName
                    failures++
                    restart()
                }
            }
        }
    })
    exo.volume = if (listeners > 0) 1f else 0f
    exo.setMediaSource(source)
    exo.prepare()
    exo.playWhenReady = true
    player = exo
    try {
        // Keep the delay to the camera short: a stalled network leaves frames buffered, play them off quickly.
        launch {
            var lastPosition = -1L
            var stuck = 0
            var waited = 0
            while (isActive) {
                delay(1_000)
                if (!showingVideo) {
                    // No picture yet. With sound, the audio track is the usual suspect (it gates playback start):
                    // retry without it. Without sound, reconnect.
                    if (++waited >= FIRST_FRAME_TIMEOUT_S) {
                        if (withAudio) dropSound()
                        else { status = "No picture from the camera"; failures++; restart() }
                    }
                    continue
                }
                // Audio clock stalled (video waits for audio): drop the sound.
                if (withAudio && exo.playWhenReady && exo.currentPosition == lastPosition) {
                    if (++stuck >= 3) dropSound()
                } else {
                    stuck = 0
                }
                lastPosition = exo.currentPosition
                val lag = exo.bufferedPosition - exo.currentPosition
                val speed = when {
                    lag > 4_000 -> 1.5f
                    lag > 1_500 -> 1.15f
                    else -> 1f
                }
                if (exo.playbackParameters.speed != speed) exo.setPlaybackSpeed(speed)
            }
        }
        awaitCancellation()
    } finally {
        player = null
        showingVideo = false
        shownOn = null
        exo.release()
        mse.close()
    }
}

/** Sound is best effort: if the audio decoder fails or the audio clock stalls, play video only. */
private fun LiveSession.dropSound() {
    noSound = true
    updateAudio()
}

/** The connection's live sessions; stopped while the app is in the background, closed with the connection. */
@Composable
fun rememberLiveSessions(conn: Connection): LiveSessions {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val hevc = remember { hasDecoder("video/hevc") }
    // Sessions run in the composition's scope: on the main thread, where the player must be used.
    val sessions = remember(conn) { LiveSessions(scope) { playLive(it, context, conn, hevc) } }
    DisposableEffect(sessions) { onDispose { sessions.closeAll() } }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    SideEffect { sessions.foreground = resumed }
    return sessions
}

/** Reads the fMP4 bytes of one [MseStream]. Single use: a reconnect makes a new stream and player. */
@OptIn(UnstableApi::class)
private class MseDataSource(private val stream: MseStream) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var opened = false
    private var used = false
    private var chunk: ByteArray? = null
    private var pos = 0

    override fun open(dataSpec: DataSpec): Long {
        if (used) throw IOException("The live stream can't be restarted")
        used = true
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        opened = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var c = chunk
        while (c == null || pos >= c.size) {
            c = stream.next(STALL_MS) ?: return C.RESULT_END_OF_INPUT
            chunk = c
            pos = 0
        }
        val n = min(length, c.size - pos)
        System.arraycopy(c, pos, buffer, offset, n)
        pos += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        stream.close()
    }

    companion object {
        /** No video for this long counts as a dropped stream (cameras send a keyframe every few seconds). */
        const val STALL_MS = 15_000L
    }
}

/** Android's software decoders before hardware ones. */
@OptIn(UnstableApi::class)
private fun softwareFirst(): MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
    MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).sortedBy { if (it.softwareOnly) 0 else 1 }
}

private fun hasDecoder(mime: String): Boolean = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
}.getOrDefault(false)

/** Seconds to wait for the first decoded frame before giving up on this try. */
private const val FIRST_FRAME_TIMEOUT_S = 10

/** How often a playing view copies its picture to the frame cache, and how wide that copy is at most. */
private const val CAPTURE_MS = 2_000L
private const val CAPTURE_WIDTH = 640f

private const val COVER_FADE_MS = 150
