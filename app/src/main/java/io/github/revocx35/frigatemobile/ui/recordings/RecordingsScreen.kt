package io.github.revocx35.frigatemobile.ui.recordings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.core.RecordingHour
import io.github.revocx35.frigatemobile.ui.components.EmptyBox
import io.github.revocx35.frigatemobile.ui.components.LoadContent
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import io.github.revocx35.frigatemobile.ui.components.ScreenTitle
import io.github.revocx35.frigatemobile.ui.components.formatDay
import io.github.revocx35.frigatemobile.ui.components.formatDuration
import io.github.revocx35.frigatemobile.ui.components.rememberLoader
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import io.github.revocx35.frigatemobile.ui.theme.LocalStatusColors
import io.github.revocx35.frigatemobile.ui.theme.TabularNumbers
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A camera's recordings by day, one tile per hour (in the phone's time zone). Tapping an hour plays it. */
@Composable
fun RecordingsScreen(camera: String, onBack: () -> Unit, onPlay: (title: String, subtitle: String, start: Double, end: Double) -> Unit) {
    val conn = LocalConnection.current
    val zone = ZoneId.systemDefault()
    val loader = rememberLoader(conn, camera) {
        val title = runCatching { conn.client.config().camera(camera)?.title }.getOrNull() ?: camera
        title to conn.client.recordingDays(camera, zone.id)
    }
    val hourFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle("Recordings", loader.value?.first ?: camera) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                actions = { IconButton(onClick = loader::refresh) { Icon(AppIcons.Refresh, "Refresh") } },
            )
        },
    ) { padding ->
        LoadContent(loader, Modifier.padding(padding)) { (title, days) ->
            if (days.isEmpty()) {
                EmptyBox(AppIcons.Movie, "No recordings", Modifier.padding(padding), text = "Frigate has no recordings for this camera, or recording is off.")
                return@LoadContent
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize().padding(padding).testTag("recording_days"),
            ) {
                days.forEach { day ->
                    val date = runCatching { LocalDate.parse(day.day) }.getOrNull() ?: return@forEach
                    item(key = "d-${day.day}", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            formatDay(date),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.semantics { heading() }.padding(top = 20.dp, bottom = 4.dp),
                        )
                    }
                    items(day.hours.sortedByDescending { it.hour.toIntOrNull() ?: 0 }, key = { "${day.day}-${it.hour}" }) { h ->
                        val hour = h.hour.toIntOrNull() ?: return@items
                        val start = date.atTime(LocalTime.of(hour, 0)).atZone(zone)
                        val label = start.format(hourFmt)
                        HourTile(label, h, Modifier.testTag("hour_${day.day}_${h.hour}")) {
                            val s = start.toEpochSecond().toDouble()
                            onPlay(title, "${formatDay(date)}, $label to ${start.plusHours(1).format(hourFmt)}", s, s + 3600)
                        }
                    }
                }
            }
        }
    }
}

/** One recorded hour: when it starts, what happened in it and how much of it was recorded. */
@Composable
private fun HourTile(label: String, h: RecordingHour, modifier: Modifier, onClick: () -> Unit) {
    val status = LocalStatusColors.current
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.heightIn(min = 88.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium.merge(TabularNumbers), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (h.events > 0) {
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(status.alert, CircleShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(hourActivity(h), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (h.duration > 0) {
                Text(formatDuration(h.duration), style = MaterialTheme.typography.bodySmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun hourActivity(h: RecordingHour): String = when {
    h.events > 0 -> "${h.events} event${if (h.events == 1) "" else "s"}"
    h.motion > 0 -> "Motion"
    else -> "Quiet"
}
