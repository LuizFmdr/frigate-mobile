package io.github.revocx35.frigatemobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.ui.theme.OnPicture

/** Corner of camera pictures and their thumbnails. */
val PictureShape = RoundedCornerShape(16.dp)
val ThumbShape = RoundedCornerShape(12.dp)

/** What a camera picture shows right now. */
enum class PictureState(val label: String) { Live("Live"), Still("Still picture"), Offline("Offline") }

/** A small light for [state]: green while live, a ring for a still picture, red when the camera is offline. */
@Composable
fun StateLight(state: PictureState, modifier: Modifier = Modifier) {
    val base = modifier.size(10.dp).semantics { contentDescription = state.label }
    when (state) {
        PictureState.Live -> Box(base.border(1.dp, OnPicture.scrim, CircleShape).padding(1.dp).background(OnPicture.live, CircleShape))
        PictureState.Still -> Box(base.border(2.dp, OnPicture.content, CircleShape))
        PictureState.Offline -> Box(base.border(1.dp, OnPicture.scrim, CircleShape).padding(1.dp).background(OnPicture.alert, CircleShape))
    }
}

/** Recording: a red dot in a white ring, which shows on any picture. */
@Composable
fun RecordingMark(modifier: Modifier = Modifier) {
    Box(modifier.size(14.dp).semantics { contentDescription = "Recording" }.border(1.5.dp, OnPicture.content, CircleShape).padding(3.dp).background(OnPicture.alert, CircleShape))
}

/** A camera's name over the bottom of its picture, on a scrim that keeps it readable on any image. */
@Composable
fun PictureCaption(
    title: String,
    state: PictureState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to OnPicture.scrim)) // full strength behind the text
            .padding(start = if (compact) 10.dp else 14.dp, end = if (compact) 8.dp else 10.dp, top = if (compact) 16.dp else 28.dp, bottom = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state != null) {
            StateLight(state)
            Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        }
        Text(
            title,
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
            color = OnPicture.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** Icon buttons drawn over a picture (full screen). */
@Composable
fun onPictureButtonColors(): IconButtonColors =
    IconButtonDefaults.filledIconButtonColors(containerColor = OnPicture.button, contentColor = OnPicture.content)

/** A rounded group of list rows on a tonal surface (settings, switches, server stats). */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )
}

/** List rows inside a [Group] take its surface. */
@Composable
fun groupItemColors(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
