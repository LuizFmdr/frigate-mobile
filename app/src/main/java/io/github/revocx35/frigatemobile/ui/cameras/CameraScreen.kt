package io.github.revocx35.frigatemobile.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.revocx35.frigatemobile.ui.theme.LocalStatusColors
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.text.style.TextOverflow
import io.github.revocx35.frigatemobile.ui.components.Group
import io.github.revocx35.frigatemobile.ui.components.groupItemColors
import io.github.revocx35.frigatemobile.ui.components.onPictureButtonColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.core.CameraFeature
import io.github.revocx35.frigatemobile.core.CameraInfo
import io.github.revocx35.frigatemobile.core.PtzInfo
import io.github.revocx35.frigatemobile.core.toUserMessage
import io.github.revocx35.frigatemobile.data.AppSettings
import io.github.revocx35.frigatemobile.data.SettingsStore
import io.github.revocx35.frigatemobile.ui.components.EmptyBox
import io.github.revocx35.frigatemobile.ui.components.LoadContent
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import io.github.revocx35.frigatemobile.ui.components.SectionTitle
import io.github.revocx35.frigatemobile.ui.components.rememberLoader
import io.github.revocx35.frigatemobile.ui.player.FullscreenEffect
import io.github.revocx35.frigatemobile.ui.review.ReviewRow
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One camera: live view (stream choice, sound), PTZ, its switches (admins), recent activity, recordings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraScreen(
    camera: String,
    settings: AppSettings,
    store: SettingsStore,
    onBack: () -> Unit,
    onOpenReview: (String) -> Unit,
    onOpenRecordings: (String) -> Unit,
    onOpenTimeline: (String) -> Unit,
) {
    val conn = LocalConnection.current
    val loader = rememberLoader(conn, camera) {
        coroutineScope {
            val reviews = async { conn.client.reviews(cameras = listOf(camera), limit = 15) }
            val cam = conn.client.config().camera(camera)
            cam to reviews.await()
        }
    }
    val cam = loader.value?.first
    // ONVIF answers can take seconds (Frigate connects to the camera on first use): load apart from the screen.
    var ptz by remember(camera) { mutableStateOf<PtzInfo?>(null) }
    LaunchedEffect(conn, camera, cam?.onvifConfigured) {
        if (cam?.onvifConfigured == true && ptz == null) {
            ptz = try { conn.client.ptzInfo(camera) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }
    val socket = if (ptz?.available == true) rememberFrigateSocket() else null

    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var pictureLive by remember(camera) { mutableStateOf(false) }
    var muted by rememberSaveable { mutableStateOf(true) }
    val streams = cam?.liveStreams.orEmpty()
    var chosen by remember(camera) { mutableStateOf(store.liveStream(camera)) }
    val streamLabel = chosen?.takeIf { it in streams } ?: streams.keys.firstOrNull()
    val go2rtcStream = if (settings.liveQuality.full) streamLabel?.let { streams[it] } else null
    val mjpegUrl = conn.client.urls.mjpeg(camera, settings.liveQuality.fps, settings.liveQuality.height, settings.showBoxes).toString()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val onPtzError: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    // Two-way audio. First from the config (CameraInfo.talkStreams: a tapo:// or backchannel=1 source, also in a
    // talk-only stream next to the live ones), with no request: probing a stream that holds a Tapo source makes
    // go2rtc open a second Tapo session, which some Tapos never answer, and the probe then hangs for minutes.
    // Otherwise ask go2rtc (`/api/go2rtc/streams/<name>` lists an "audio, sendonly" media, e.g. an ONVIF camera's
    // RTSP backchannel), with a time limit.
    var talkStream by remember(camera) { mutableStateOf<String?>(null) }
    LaunchedEffect(conn, camera, cam?.liveStreams, cam?.talkStreams) {
        talkStream = cam?.talkStreams?.firstOrNull() ?: cam?.liveStreams?.values?.distinct().orEmpty().firstOrNull { s ->
            try {
                withTimeoutOrNull(TALK_PROBE_TIMEOUT_MS) { conn.client.go2rtcStream(s).twoWayAudio } ?: false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }
    val talk = rememberTalkController(talkStream, onPtzError)

    if (fullscreen) {
        FullscreenEffect { fullscreen = false }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ZoomBox(Modifier.fillMaxSize().keepScreenOn().testTag("zoom")) {
                LiveView(camera, go2rtcStream, mjpegUrl, "Live view of ${cam?.title ?: camera}", muted, Modifier.fillMaxSize())
            }
            Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                talk?.let { TalkButton(it, overlay = true) }
                if (go2rtcStream != null) {
                    IconButton(onClick = { muted = !muted }, colors = onPictureButtonColors()) {
                        Icon(if (muted) AppIcons.VolumeOff else AppIcons.VolumeUp, if (muted) "Unmute" else "Mute")
                    }
                }
                IconButton(onClick = { fullscreen = false }, colors = onPictureButtonColors()) { Icon(AppIcons.FullscreenExit, "Exit full screen") }
            }
            val info = ptz
            if (socket != null && info != null) {
                PtzControls(camera, info, socket, onPtzError, Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp), overlay = true)
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(cam?.title ?: camera, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LoadContent(loader, Modifier.padding(padding)) { (cam, reviews) ->
            if (cam == null) {
                EmptyBox(AppIcons.Videocam, "Camera not found", Modifier.padding(padding), text = "\"$camera\" is no longer in Frigate's configuration.")
                return@LoadContent
            }
            val picture: @Composable (Modifier) -> Unit = { modifier ->
                LiveView(
                    camera, go2rtcStream, mjpegUrl, "Live view of ${cam.title}", muted, modifier.aspectRatio(cam.aspectRatio).keepScreenOn(),
                    overlay = { live -> LaunchedEffect(live) { pictureLive = live } },
                )
            }
            val controls: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val chooseStream = settings.liveQuality.full && streams.size > 1
                    if (pictureLive) {
                        // Next to the stream buttons there's room for the light only.
                        Box(
                            Modifier.size(8.dp).background(LocalStatusColors.current.live, CircleShape)
                                .then(if (chooseStream) Modifier.semantics { contentDescription = "Live" } else Modifier),
                        )
                        if (!chooseStream) Text("Live", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (chooseStream) {
                        SingleChoiceSegmentedButtonRow(Modifier.weight(1f, fill = false)) {
                            streams.keys.forEachIndexed { i, label ->
                                SegmentedButton(
                                    selected = label == streamLabel,
                                    onClick = { chosen = label; store.setLiveStream(camera, label) },
                                    shape = SegmentedButtonDefaults.itemShape(i, streams.size),
                                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("stream_$label"),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    talk?.let { TalkButton(it) }
                    if (go2rtcStream != null) {
                        FilledTonalIconButton(onClick = { muted = !muted }, modifier = Modifier.testTag("mute")) {
                            Icon(if (muted) AppIcons.VolumeOff else AppIcons.VolumeUp, if (muted) "Unmute" else "Mute")
                        }
                    }
                    FilledTonalIconButton(onClick = { fullscreen = true }) { Icon(AppIcons.Fullscreen, "Full screen") }
                }
            }
            val details: LazyListScope.() -> Unit = {
                item {
                    // Side by side, or one under the other when large text doesn't fit (no word broken in two).
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(onClick = { onOpenTimeline(camera) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("timeline_button")) {
                            Icon(AppIcons.Timeline, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Timeline")
                        }
                        FilledTonalButton(onClick = { onOpenRecordings(camera) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("recordings")) {
                            Icon(AppIcons.Movie, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Recordings")
                        }
                    }
                }
                val info = ptz
                if (socket != null && info != null) {
                    item { SectionTitle("Pan, tilt and zoom", inset = true) }
                    item { Group { PtzControls(camera, info, socket, onPtzError, Modifier.padding(vertical = 12.dp)) } }
                }
                if (conn.account.isAdmin) {
                    item { SectionTitle("Camera settings", inset = true) }
                    item { Group { FeatureSwitches(cam) { msg -> snackbar.showSnackbar(msg) } } }
                }
                item { SectionTitle("Recent activity") }
                if (reviews.isEmpty()) {
                    item { Text("Nothing recorded yet.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(reviews, key = { it.id }) { r -> ReviewRow(r, cameraTitle = null) { onOpenReview(r.id) } }
                item { Spacer(Modifier.height(16.dp)) }
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                if (maxWidth > maxHeight && maxWidth >= 600.dp) {
                    // Landscape: the picture fills the left, everything else scrolls beside it.
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1.5f).fillMaxHeight().background(Color.Black), contentAlignment = Alignment.Center) {
                            picture(Modifier.fillMaxWidth())
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            controls() // stays in reach, e.g. to stop talking
                            LazyColumn(Modifier.fillMaxSize()) { details() }
                        }
                    }
                } else {
                    // Upright: the picture stays at the top while the rest scrolls, so PTZ moves can be watched. A tall
                    // picture, or any in a short window (split screen), leaves half of the height to the rest.
                    val pictureMax = maxHeight / 2
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().heightIn(max = pictureMax).background(Color.Black), contentAlignment = Alignment.Center) {
                            picture(Modifier)
                        }
                        controls()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        LazyColumn(Modifier.fillMaxSize()) { details() }
                    }
                }
            }
        }
    }
}

/** Runtime switches (Frigate 0.17+ API). Shown optimistically; Frigate applies them within a second. */
@Composable
private fun FeatureSwitches(cam: CameraInfo, onMessage: suspend (String) -> Unit) {
    val conn = LocalConnection.current
    val scope = rememberCoroutineScope()
    val overrides = remember(cam) { mutableStateMapOf<CameraFeature, Boolean>() }
    val busy = remember { mutableStateMapOf<CameraFeature, Boolean>() }
    val features = buildList {
        add(CameraFeature.Detect to cam.detect)
        if (cam.recordConfigured) add(CameraFeature.Recordings to cam.record)
        add(CameraFeature.Snapshots to cam.snapshots)
        if (cam.audioConfigured) add(CameraFeature.Audio to cam.audio)
    }
    fun set(feature: CameraFeature, on: Boolean) {
        overrides[feature] = on
        busy[feature] = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                conn.client.setCameraFeature(cam.name, feature, on)
                delay(300)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                overrides[feature] = !on
                onMessage(e.toUserMessage())
            } finally {
                busy[feature] = false
            }
        }
    }
    var confirmStopRecording by remember { mutableStateOf(false) }
    features.forEach { (feature, current) ->
        val checked = overrides[feature] ?: current
        ListItem(
            headlineContent = { Text(feature.label) },
            leadingContent = { Icon(featureIcon(feature), null) },
            colors = groupItemColors(),
            trailingContent = {
                Switch(
                    checked = checked,
                    enabled = busy[feature] != true,
                    onCheckedChange = { on -> if (feature == CameraFeature.Recordings && !on) confirmStopRecording = true else set(feature, on) },
                    modifier = Modifier.testTag("switch_${feature.api}"),
                )
            },
        )
    }
    if (confirmStopRecording) {
        AlertDialog(
            onDismissRequest = { confirmStopRecording = false },
            title = { Text("Stop recording ${cam.title}?") },
            text = { Text("Frigate saves no video from this camera until you switch recording on again.") },
            confirmButton = {
                TextButton(onClick = { confirmStopRecording = false; set(CameraFeature.Recordings, false) }, modifier = Modifier.testTag("confirm_stop_recording")) { Text("Stop recording") }
            },
            dismissButton = { TextButton(onClick = { confirmStopRecording = false }) { Text("Cancel") } },
        )
    }
}

private fun featureIcon(feature: CameraFeature) = when (feature) {
    CameraFeature.Detect -> AppIcons.Detect
    CameraFeature.Recordings -> AppIcons.Record
    CameraFeature.Snapshots -> AppIcons.Camera
    CameraFeature.Audio -> AppIcons.Mic
    else -> AppIcons.Videocam
}

/** A go2rtc talk probe that takes longer than this is treated as "no speaker" (a stuck camera session can hang it). */
private const val TALK_PROBE_TIMEOUT_MS = 10_000L
