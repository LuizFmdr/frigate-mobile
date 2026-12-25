package io.github.revocx35.frigatemobile.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.core.CameraInfo
import io.github.revocx35.frigatemobile.core.FrigateConfig
import io.github.revocx35.frigatemobile.core.FrigateStats
import io.github.revocx35.frigatemobile.data.AppSettings
import io.github.revocx35.frigatemobile.data.SettingsStore
import io.github.revocx35.frigatemobile.ui.components.EmptyBox
import io.github.revocx35.frigatemobile.ui.components.LoadContent
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import io.github.revocx35.frigatemobile.ui.components.PictureCaption
import io.github.revocx35.frigatemobile.ui.components.PictureShape
import io.github.revocx35.frigatemobile.ui.components.PictureState
import io.github.revocx35.frigatemobile.ui.components.RecordingMark
import io.github.revocx35.frigatemobile.ui.components.rememberLoader
import io.github.revocx35.frigatemobile.ui.components.rememberMetered
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import io.github.revocx35.frigatemobile.ui.theme.OnPicture
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class CamerasData(val config: FrigateConfig, val stats: FrigateStats?)

/**
 * All cameras as a wall of pictures, playing live (go2rtc sub stream) or with a frame every two seconds, while the
 * screen is visible. One column of big pictures or two of smaller ones (more on wide screens).
 */
@Composable
fun CamerasScreen(settings: AppSettings, store: SettingsStore, onOpen: (String) -> Unit) {
    val conn = LocalConnection.current
    val loader = rememberLoader(conn) {
        coroutineScope {
            val stats = async { runCatching { conn.client.stats() }.getOrNull() }
            CamerasData(conn.client.config(), stats.await())
        }
    }
    var tick by remember { mutableLongStateOf(0L) }
    val liveSessions = LocalLiveSessions.current
    val metered = rememberMetered()
    val live = settings.liveQuality.full && settings.liveGrid && (settings.liveGridOnMetered || !metered)
    val stillsOnData = settings.liveQuality.full && settings.liveGrid && !live
    val twoUp = settings.gridColumns == 2
    val refresh = { loader.refresh(); tick++; liveSessions.restartAll() }
    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Cameras") },
                actions = {
                    IconButton(onClick = { store.update { it.copy(gridColumns = if (twoUp) 1 else 2) } }, modifier = Modifier.testTag("grid_columns")) {
                        Icon(if (twoUp) AppIcons.ViewAgenda else AppIcons.Grid, if (twoUp) "Show bigger pictures" else "Show more cameras at once")
                    }
                    IconButton(onClick = refresh) { Icon(AppIcons.Refresh, "Refresh") }
                },
                scrollBehavior = bar,
            )
        },
    ) { padding ->
        LoadContent(loader, Modifier.padding(padding)) { data ->
            val cameras = data.config.cameras.filter { it.dashboard }.ifEmpty { data.config.cameras }
            if (cameras.isEmpty()) {
                EmptyBox(AppIcons.Videocam, "No cameras", Modifier.padding(padding), text = "Your Frigate role has no cameras, or none are configured.")
                return@LoadContent
            }
            PullToRefreshBox(
                isRefreshing = loader.refreshing,
                onRefresh = refresh,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (twoUp) 170.dp else 320.dp),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize().testTag("cameras"),
                ) {
                    if (stillsOnData) {
                        item(key = "stills", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "Still pictures while on mobile data. Live video on mobile data can be turned on in System.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(cameras, key = { it.name }) { cam ->
                        CameraTile(cam, live, online = data.stats?.cameras?.firstOrNull { it.name == cam.name }?.online, tick = tick, compact = twoUp) { onOpen(cam.name) }
                    }
                }
            }
        }
    }
}

/** A camera's picture with its name, state light and recording/detection marks along the bottom edge. */
@Composable
private fun CameraTile(cam: CameraInfo, live: Boolean, online: Boolean?, tick: Long, compact: Boolean, onClick: () -> Unit) {
    val caption: @Composable BoxScope.(Boolean) -> Unit = { moving ->
        PictureCaption(
            cam.title,
            state = when {
                online == false || !cam.enabled -> PictureState.Offline
                moving -> PictureState.Live
                else -> PictureState.Still
            },
            compact = compact,
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            val size = if (compact) 16.dp else 18.dp
            if (online == false) Text("Offline", style = MaterialTheme.typography.labelMedium, color = OnPicture.content, modifier = Modifier.padding(end = 6.dp))
            if (cam.record) RecordingMark(Modifier.padding(horizontal = 3.dp))
            if (cam.detect) Icon(AppIcons.Detect, "Detecting", tint = OnPicture.content, modifier = Modifier.padding(horizontal = 3.dp).size(size))
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(cam.aspectRatio)
            .clip(if (compact) MaterialTheme.shapes.medium else PictureShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClickLabel = "Open camera", onClick = onClick)
            .testTag("camera_${cam.name}"),
    ) {
        if (cam.enabled) {
            // `tick` changes on pull-to-refresh: poll at once (live streams restart through LiveSessions).
            val stills: @Composable () -> Unit = {
                androidx.compose.runtime.key(tick) { LatestFrame(cam.name, FRAME_HEIGHT, cam.title, Modifier.fillMaxSize(), intervalMs = REFRESH_MS) }
            }
            val stream = gridStream(cam).takeIf { live }
            if (stream != null) {
                LiveView(
                    camera = cam.name,
                    go2rtcStream = stream,
                    mjpegUrl = "",
                    contentDescription = cam.title,
                    muted = true,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    fallbackContent = stills,
                    overlay = caption,
                )
            } else {
                stills()
                caption(false)
            }
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(AppIcons.Videocam, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(4.dp))
                Text("Camera disabled", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            caption(false)
        }
    }
}

/**
 * The go2rtc stream for a grid card: the camera's last `live.streams` entry when it has several (by convention the
 * sub stream, e.g. "sd" or "Stream 2"), else its only one. Light enough to play several at once.
 */
private fun gridStream(cam: CameraInfo): String? = cam.liveStreams.values.lastOrNull()

private const val REFRESH_MS = 2_000L
/** Frigate scales latest.jpg from the detect stream; 480 px is sharp on a phone-wide card. */
private const val FRAME_HEIGHT = 480
