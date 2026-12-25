package io.github.revocx35.frigatemobile.ui.cameras

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Which view gets the video when two screens show one stream: a player draws on one surface only. */
@RunWith(RobolectricTestRunner::class)
class LiveSurfaceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val exo = ExoPlayer.Builder(context).build()
    private val session = LiveSession("front").apply { player = exo }
    private val cameraPage = PlayerView(context)
    private val gridCard = PlayerView(context)

    @After fun release() = exo.release()

    @Test fun aCancelledBackSwipeGivesTheVideoBackToTheCameraPage() {
        session.attach(cameraPage)
        session.firstFrameRendered()
        assertSame(cameraPage, session.shownOn)

        session.attach(gridCard) // the swipe shows the grid under the camera page
        assertSame(exo, gridCard.player)
        assertNull(cameraPage.player)
        assertNull("the camera page's picture stands still, it isn't live", session.shownOn)

        session.detach(gridCard) // cancelled
        assertSame(exo, cameraPage.player)
        session.firstFrameRendered()
        assertSame(cameraPage, session.shownOn)
    }

    @Test fun leavingTheCameraPageKeepsTheVideoInTheGrid() {
        session.attach(cameraPage)
        session.attach(gridCard)
        session.firstFrameRendered()
        session.attach(cameraPage) // the older view updates once more: it must not take the video back
        assertSame(exo, gridCard.player)
        session.detach(cameraPage)
        assertSame(exo, gridCard.player)
        assertSame(gridCard, session.shownOn)
    }
}
