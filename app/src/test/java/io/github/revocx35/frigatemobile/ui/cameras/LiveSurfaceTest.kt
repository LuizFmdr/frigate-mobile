package io.github.revocx35.frigatemobile.ui.cameras

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import io.github.revocx35.frigatemobile.core.FrigateClient
import io.github.revocx35.frigatemobile.core.FrigateSession
import io.github.revocx35.frigatemobile.data.Account
import io.github.revocx35.frigatemobile.data.Connection
import io.github.revocx35.frigatemobile.data.Frame
import io.github.revocx35.frigatemobile.data.ServerTrust
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import kotlinx.coroutines.awaitCancellation
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Who shows the video when the grid and the camera screen play one stream: a player draws on one surface only, and
 * both screens are composed during a back swipe. Real navigation, player and views; no decoder in Robolectric, so
 * [LiveSession.firstFrameRendered] stands in for the frame.
 */
@RunWith(RobolectricTestRunner::class)
class LiveSurfaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val exo = ExoPlayer.Builder(context).build()
    private val account = Account("https://127.0.0.1:8971")
    private val conn = FrigateSession(account.address, null, null).let {
        Connection(account, it, OkHttpClient(), FrigateClient(it, OkHttpClient()), ImageLoader.Builder(context).build(), ServerTrust(context))
    }
    private lateinit var nav: NavHostController
    private lateinit var session: LiveSession

    @After fun release() = exo.release()

    private fun start(player: ExoPlayer?) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val sessions = remember {
                LiveSessions(scope) { s -> s.player = player; try { awaitCancellation() } finally { s.player = null } }
            }
            session = remember { sessions.session("front") }
            CompositionLocalProvider(LocalConnection provides conn, LocalLiveSessions provides sessions) {
                nav = rememberNavController()
                NavHost(nav, "grid") {
                    composable("grid") { LiveView("front", "front", "", "grid", muted = true, modifier = Modifier.size(100.dp)) }
                    composable("camera") { LiveView("front", "front", "", "camera", muted = true, modifier = Modifier.size(200.dp)) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun playerViews(v: View = compose.activity.window.decorView): List<PlayerView> = when (v) {
        is PlayerView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { playerViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun ui(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    private fun frameShown() {
        session.showingVideo = true
        session.firstFrameRendered()
    }

    private fun holdBackSwipe() = ui {
        compose.activity.onBackPressedDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
        compose.activity.onBackPressedDispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 300f, 0.3f, BackEventCompat.EDGE_LEFT))
    }

    @Test fun aCancelledBackSwipeGivesTheVideoBackToTheCameraScreen() {
        start(exo)
        ui { nav.navigate("camera") }
        val camera = playerViews().single()
        assertSame(exo, camera.player)
        ui { frameShown() }
        compose.onNodeWithTag("live_video").assertExists()

        holdBackSwipe()
        val grid = playerViews().single { it !== camera }
        assertSame("the grid under the camera screen plays", exo, grid.player)
        assertNull(camera.player)
        assertNull("the camera screen's picture stands still: not live", session.shownOn)

        ui { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        assertSame(camera, playerViews().single())
        assertSame(exo, camera.player)
        ui { frameShown() }
        assertSame(camera, session.shownOn)
        compose.onNodeWithTag("live_video").assertExists()
    }

    @Test fun aFinishedBackSwipeLeavesTheVideoInTheGrid() {
        start(exo)
        ui { nav.navigate("camera") }
        val camera = playerViews().single()
        holdBackSwipe()
        ui { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val grid = playerViews().single()
        assertNotSame(camera, grid)
        assertSame(exo, grid.player)
    }

    @Test fun goingBackWhileACameraOpensGivesTheVideoBackToTheGrid() {
        start(exo)
        val grid = playerViews().single()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("camera") }
        compose.mainClock.advanceTimeBy(200)
        assertEquals("both are composed while it opens", 2, playerViews().size)
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(3_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertSame(grid, playerViews().single())
        assertSame(exo, grid.player)
    }

    /** A kept picture bridges a short gap. One from long ago must not pass for the camera's present view. */
    @Test fun aPictureFromLongAgoIsMarkedAsWaiting() {
        conn.frames.put("front", Frame(Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)))
        start(player = null)
        compose.onNodeWithTag("live_picture", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("old_picture", useUnmergedTree = true).assertDoesNotExist()
        ShadowSystemClock.advanceBy(Duration.ofHours(1))
        ui { nav.navigate("camera") }
        compose.onNodeWithTag("live_picture", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("old_picture", useUnmergedTree = true).assertExists()
    }
}
