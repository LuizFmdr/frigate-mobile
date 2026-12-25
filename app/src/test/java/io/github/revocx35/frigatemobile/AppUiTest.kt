package io.github.revocx35.frigatemobile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import io.github.revocx35.frigatemobile.data.AppGraph
import io.github.revocx35.frigatemobile.data.IconChoice
import io.github.revocx35.frigatemobile.data.ServerTrust
import io.github.revocx35.frigatemobile.ui.AppRoot
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Drives the real UI (Robolectric) against [FakeFrigateServer] over HTTPS with a self-signed certificate. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppUiTest {
    @get:Rule val compose = createComposeRule()
    private val frigate = FakeFrigateServer()
    private val graph: AppGraph get() = ApplicationProvider.getApplicationContext<TestApp>().graph

    @Before fun onWifi() = setMetered(false)

    @After fun tearDown() = frigate.close()

    private fun start() = compose.setContent { AppRoot(graph, MutableStateFlow(null)) }

    private fun signInAndTrust(password: String = "demo-pass") {
        compose.signIn(frigate.url, "admin", password)
        compose.waitForTag("fingerprint")
        // The dialog shows the certificate's real fingerprint, to compare with the server's.
        compose.onNodeWithText(ServerTrust.sha256(frigate.cert.certificate)).assertExists()
        compose.onNodeWithTag("trust_cert").performClick()
    }

    @Test fun signInPinsCertificateAndShowsCameras() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_garage").assertExists()
        val account = graph.accounts.account.value!!
        assertEquals("admin", account.user)
        assertTrue(account.isAdmin)
        assertTrue(account.remembersPassword)
        assertEquals("demo-pass", graph.accounts.credentials(account)!!.password)
        assertFalse("token must be stored encrypted", account.tokenEnc!!.contains("eyJ"))
        assertEquals(frigate.cert.certificate, graph.trust.pinned)
        assertTrue(frigate.requests.contains("POST /api/login"))
    }

    @Test fun wrongPassword() {
        start()
        signInAndTrust("nope")
        compose.waitForText("Wrong username or password")
        assertNull(graph.accounts.account.value)
    }

    @Test fun cleartextRefused() {
        start()
        compose.signIn("http://192.168.1.10:5000", "admin", "x")
        compose.waitForText("Use HTTPS")
        assertTrue(frigate.requests.isEmpty())
    }

    @Test fun certificateRejectedWhenNotTrusted() {
        start()
        compose.signIn(frigate.url, "admin", "demo-pass")
        compose.waitForTag("fingerprint")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForText("was not trusted")
        assertTrue("no request may reach the server before the certificate is trusted", frigate.requests.isEmpty())
    }

    @Test fun reviewMarkAllAndDetail() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForTag("review_1795126902.662355-03axi9")
        compose.onNodeWithText("Car").assertExists()
        // Opening a finished item plays it and marks it reviewed.
        compose.onNodeWithTag("review_1795126902.662355-03axi9").performClick()
        compose.waitForTag("player")
        compose.waitForTag("event_1795126902.662355-1n73eo")
        compose.waitUntil(5_000) { "1795126902.662355-03axi9" in frigate.reviewed }
    }

    @Test fun cameraScreenShowsLiveAndSwitchesForAdmin() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("live")
        compose.waitForTag("switch_detect")
        compose.onNodeWithTag("recordings").performClick()
        compose.waitForTag("recording_days")
    }

    @Test fun timelineShowsDetectionsZoomsAndSeeks() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("timeline_button")
        compose.onNodeWithTag("timeline_button").performScrollTo().performClick()
        compose.waitForTag("timeline")
        compose.onNodeWithTag("timeline_legend").assertExists()
        compose.waitUntil(10_000) {
            val d = timelineDescription()
            d.contains("Person") && d.contains("Dog")
        }
        // The player loads the hour being viewed, from the recording segments.
        compose.waitForTag("player")
        assertTrue(frigate.requests.any { it.startsWith("GET /api/front/recordings") && !it.contains("summary") })
        assertTrue(frigate.requests.any { it.startsWith("GET /api/review/activity/motion") })
        compose.waitForTag("timeline_playhead")

        // Zoom in and out (buttons; pinch does the same).
        compose.onNodeWithTag("zoom_in").performClick()
        compose.onNodeWithTag("zoom_out").performClick()
        compose.onNodeWithTag("timeline").assertExists()

        // Tap further down (the past): the yellow line and the player move there.
        val before = viewing()
        compose.onNodeWithTag("timeline").performTouchInput { click(Offset(centerX, height * 0.85f)) }
        compose.waitUntil(5_000) { viewing() != before }
        val tapped = viewing()

        // Drag the line's handle up (towards now): the time being viewed follows.
        compose.onNodeWithTag("timeline_playhead").performTouchInput { swipeUp(startY = centerY, endY = centerY - 200f) }
        compose.waitUntil(5_000) { viewing() != tapped }
    }

    private fun timelineDescription(): String =
        compose.onNodeWithTag("timeline").fetchSemanticsNode().config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.joinToString()

    private fun viewing(): String = Regex("Viewing ([^.]+)\\.").find(timelineDescription())?.groupValues?.get(1).orEmpty()

    @Test fun ptzHoldMovesAndReleaseStops() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        // The fake Frigate refuses the go2rtc stream (403), so the live view falls back to MJPEG and says so.
        compose.waitForTag("live_fallback")
        compose.waitForTag("ptz_up")
        compose.onNodeWithTag("ptz_up").performTouchInput { down(center) }
        compose.waitUntil(5_000) { frigate.wsMessages.any { "MOVE_UP" in it } }
        compose.onNodeWithTag("ptz_up").performTouchInput { up() }
        compose.waitUntil(5_000) { frigate.wsMessages.any { "STOP" in it } }
        // A quick tap still moves for a while before STOP (cameras ignore shorter moves).
        frigate.wsMessages.clear()
        compose.onNodeWithTag("ptz_left").performTouchInput { down(center); up() }
        compose.waitUntil(5_000) { frigate.wsMessages.any { "STOP" in it } }
        val sent = frigate.wsMessages.toList()
        assertTrue(sent.first().contains("MOVE_LEFT"))
        compose.onNodeWithTag("ptz_preset_door").performScrollTo().performClick()
        compose.waitUntil(5_000) { frigate.wsMessages.any { "preset_door" in it } }
        assertTrue(frigate.wsMessages.all { "\"topic\":\"front/ptz\"" in it })
    }

    /** The camera keeps moving until STOP: leaving the button's screen right after a tap must not lose it. */
    @Test fun ptzStopsWhenTheButtonGoesAwayDuringATap() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("ptz_left")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("ptz_left").performTouchInput { down(center); up() }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("Full screen").performClick()
        // The clock stands still between frames, so the button is gone before the tap's delayed STOP is due.
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithContentDescription("Exit full screen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { frigate.wsMessages.any { "MOVE_LEFT" in it } }
        compose.waitUntil(5_000) { frigate.wsMessages.any { "STOP" in it } }
        assertEquals(1, frigate.wsMessages.count { "STOP" in it })
    }

    @Test fun talkButtonOnlyForCamerasWithASpeaker() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("talk")
        assertTrue(frigate.requests.contains("GET /api/go2rtc/streams/front"))
        compose.onNodeWithTag("talk").assertContentDescriptionEquals("Talk")
    }

    /** A Tapo's talk channel in its own go2rtc stream (same camera address): known from the config, no probe. */
    @Test fun talkButtonFromConfigWithoutProbing() {
        frigate.go2rtcStreamsJson = """{"garage":["rtsp://user:pw@cam-garage.invalid:554/stream1","ffmpeg:garage#audio=opus"],""" +
            """"garage_talk":["tapo://cloudpw@cam-garage.invalid"]}"""
        start()
        signInAndTrust()
        compose.waitForTag("camera_garage")
        compose.onNodeWithTag("camera_garage").performScrollTo().performClick()
        compose.waitForTag("talk")
        compose.onNodeWithTag("talk").assertContentDescriptionEquals("Talk")
        assertFalse(frigate.requests.any { it.startsWith("GET /api/go2rtc/streams/") })
    }

    @Test fun cameraWithoutOnvifHasNoPtz() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_garage")
        compose.onNodeWithTag("camera_garage").performScrollTo().performClick()
        compose.waitForTag("live")
        compose.waitForTag("switch_detect")
        assertTrue(compose.onAllNodesWithTag("ptz").fetchSemanticsNodes().isEmpty())
        assertFalse(frigate.requests.any { it.endsWith("/ptz/info") })
        // No speaker on this camera: no talk button.
        compose.waitUntil(5_000) { frigate.requests.contains("GET /api/go2rtc/streams/garage") }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("talk").fetchSemanticsNodes().isEmpty())
    }

    @Test fun stillGridWhenLiveGridOff() {
        graph.settings.update { it.copy(liveGrid = false) }
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(15_000) { frigate.requests.count { it == "GET /api/front/latest.jpg" } >= 2 }
        assertFalse(frigate.requests.any { it.startsWith("GET /live/mse") })
    }

    /** Live grid on (default): the fake refuses the go2rtc stream, so cards fall back to refreshing still frames. */
    @Test fun cameraGridKeepsRefreshingFrames() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(15_000) { frigate.requests.count { it == "GET /api/front/latest.jpg" } >= 3 }
        assertTrue(frigate.requests.any { it == "GET /live/mse/api/ws" })
    }

    /**
     * A quick look at another tab or at a camera doesn't cut the grid's live streams: they carry on with the same
     * connection, and the camera screen plays the grid's stream when it is the same one.
     */
    @Test fun liveStreamsCarryOnAcrossAQuickVisitElsewhere() {
        frigate.mseAvailable = true
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(10_000) { frigate.mseOpen("front") == 1 && frigate.mseOpen("garage") == 1 }
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForTag("review_list")
        Thread.sleep(1_500)
        compose.waitForIdle()
        assertEquals("streams stay connected for a moment", 1, frigate.mseOpen("front"))
        assertEquals(1, frigate.mseOpen("garage"))
        compose.onNodeWithTag("tab_cameras").performClick()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("live")
        Thread.sleep(500)
        compose.waitForIdle()
        assertEquals("no stream was connected twice", listOf("front", "garage"), frigate.mseOpened.sorted())
    }

    /** The grid shows one column of big pictures or two of smaller ones, and remembers the choice. */
    @Test fun gridColumnsAreRemembered() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithContentDescription("Show more cameras at once").performClick()
        compose.waitUntil(5_000) { graph.settings.settings.value.gridColumns == 2 }
        compose.onNodeWithContentDescription("Show bigger pictures").assertExists()
        compose.onNodeWithTag("camera_garage").assertExists()
    }

    /** What happened is visible from any tab: the Review tab carries the count of unreviewed alerts. */
    @Test fun reviewTabShowsUnreviewedAlerts() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("2 unreviewed alerts").fetchSemanticsNodes().isNotEmpty() }
        // Marked as reviewed on that tab: the count follows at once.
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForTag("review_list")
        compose.onNodeWithTag("mark_all").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("2 unreviewed alerts").fetchSemanticsNodes().isEmpty() }
    }

    /** Split screen: the picture leaves room for the rest of the camera screen. */
    @Test @Config(qualifiers = "w411dp-h360dp-xxhdpi") fun cameraScreenIsUsableInAShortWindow() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("timeline_button")
        compose.onNodeWithTag("mute").assertIsDisplayed()
        val button = compose.onNodeWithTag("timeline_button")
        val whole = button.getUnclippedBoundsInRoot()
        assertEquals("fully visible", whole.height.value, button.getBoundsInRoot().height.value, 1f)
    }

    @Test fun gridPlaysLiveOnMobileDataOnlyWhenAllowed() {
        setMetered(true)
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(15_000) { frigate.requests.count { it == "GET /api/front/latest.jpg" } >= 2 }
        assertFalse(frigate.requests.any { it.startsWith("GET /live/mse") })
        graph.settings.update { it.copy(liveGridOnMetered = true) }
        compose.waitUntil(5_000) { frigate.requests.any { it.startsWith("GET /live/mse") } }
    }

    @Test fun gridGoesLiveWhenThePhoneReturnsToWifi() {
        setMetered(true)
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.waitUntil(15_000) { frigate.requests.any { it == "GET /api/front/latest.jpg" } }
        assertFalse(frigate.requests.any { it.startsWith("GET /live/mse") })
        setMetered(false)
        compose.waitUntil(5_000) { frigate.requests.any { it.startsWith("GET /live/mse") } }
    }

    @Test fun doubleTapZoomsTheFullScreenViewInAndOut() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("switch_detect")
        compose.onNodeWithContentDescription("Full screen").performClick()
        compose.waitForTag("zoom")
        fun width() = compose.onNodeWithTag("live_fallback").fetchSemanticsNode().boundsInRoot.width
        val whole = width()
        compose.onNodeWithTag("zoom").performTouchInput { doubleClick() }
        compose.waitUntil(5_000) { width() > whole * 2 }
        compose.onNodeWithTag("zoom").performTouchInput { doubleClick() }
        compose.waitUntil(5_000) { width() == whole }
    }

    @Test fun recordingStopsOnlyAfterAConfirmation() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("camera_front").performClick()
        compose.waitForTag("switch_recordings")
        fun changes() = frigate.requests.count { it == "PUT /api/camera/front/set/recordings" }
        compose.onNodeWithTag("switch_recordings").performScrollTo().assertIsOn().performClick()
        compose.waitForTag("confirm_stop_recording")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("switch_recordings").assertIsOn().performClick()
        compose.waitForTag("confirm_stop_recording")
        assertEquals(0, changes())
        compose.onNodeWithTag("confirm_stop_recording").performClick()
        compose.waitUntil(5_000) { changes() == 1 }
        compose.onNodeWithTag("switch_recordings").assertIsOff()
        // Switching it on again needs no question.
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("switch_recordings").assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag("switch_recordings").performClick()
        compose.waitUntil(5_000) { changes() == 2 }
    }

    /** Recreating Frigate's container makes a new certificate: the app says so and goes on once the user trusts it. */
    @Test fun changedCertificateIsShownAndReplacesTheOldOne() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        val old = frigate.cert.certificate
        frigate.recreateWithNewCertificate()
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForText("certificate changed")
        compose.onNodeWithText(ServerTrust.sha256(frigate.cert.certificate)).assertExists()
        compose.onNodeWithText(ServerTrust.sha256(old)).assertExists()

        // Not trusted: the dialog stays away, and Retry asks again.
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForText("Retry")
        assertTrue(compose.onAllNodesWithTag("trust_cert").fetchSemanticsNodes().isEmpty())
        assertEquals(old, graph.trust.pinned)
        compose.onNodeWithText("Retry").performClick()
        compose.waitForTag("trust_cert")

        compose.onNodeWithTag("trust_cert").performClick()
        compose.waitForTag("review_1795126902.662355-03axi9")
        assertEquals("the old certificate must not stay trusted", frigate.cert.certificate, graph.trust.pinned)
        assertNotNull("still signed in", graph.accounts.account.value)
    }

    private fun asksToTrust() = compose.onAllNodesWithTag("trust_cert").fetchSemanticsNodes().isNotEmpty()

    /** The grid keeps showing its old data without an error box, so Retry isn't there to ask again. */
    @Test fun refreshAsksAgainAboutACertificateTheUserCancelled() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        frigate.recreateWithNewCertificate()
        compose.waitForTag("trust_cert")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(5_000) { !asksToTrust() }
        compose.onNodeWithContentDescription("Refresh").performClick()
        compose.waitForTag("trust_cert")
    }

    @Test fun comingBackAsksAgainAboutACertificateTheUserCancelled() {
        val phone = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { phone.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent { CompositionLocalProvider(LocalLifecycleOwner provides phone) { AppRoot(graph, MutableStateFlow(null)) } }
        signInAndTrust()
        compose.waitForTag("camera_front")
        frigate.recreateWithNewCertificate()
        compose.waitForTag("trust_cert")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(5_000) { !asksToTrust() }
        compose.runOnUiThread { phone.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.runOnUiThread { phone.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitForTag("trust_cert")
    }

    /** A second certificate while the user compares the first: Trust pins the one on screen, then the app asks again. */
    @Test fun trustPinsTheCertificateOnScreen() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        frigate.recreateWithNewCertificate()
        val shown = frigate.cert.certificate
        compose.waitForText(ServerTrust.sha256(shown))
        frigate.recreateWithNewCertificate()
        val other = frigate.cert.certificate
        compose.waitUntil(15_000) { graph.trust.rejected.value == other }
        compose.onNodeWithTag("trust_cert").performClick()
        assertEquals(shown, graph.trust.pinned)
        compose.waitForText(ServerTrust.sha256(other))
        assertEquals(shown, graph.trust.pinned)
    }

    @Test fun birdIconSwitchesLauncherEntry() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("tab_system").performClick()
        compose.waitForTag("icon_Bird")
        compose.onNodeWithTag("icon_Bird").performScrollTo().performClick()
        compose.waitUntil(5_000) { graph.settings.settings.value.icon == IconChoice.Bird }
        assertEquals(".LauncherBird", graph.appIcon.enabledAlias())
        compose.onNodeWithTag("icon_Default").performScrollTo().performClick()
        compose.waitUntil(5_000) { graph.appIcon.enabledAlias() == ".LauncherDefault" }
    }

    /** Material You stays the default; the app's own colors are one switch away, and the screen stays where it is. */
    @Test fun ownColorsCanReplaceWallpaperColors() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        assertTrue(graph.settings.settings.value.wallpaperColors)
        compose.onNodeWithTag("tab_system").performClick()
        compose.waitForTag("wallpaper_colors_switch")
        compose.onNodeWithTag("wallpaper_colors_switch").performScrollTo().assertIsOn().performClick()
        compose.waitUntil(5_000) { !graph.settings.settings.value.wallpaperColors }
        // Still on System: changing the colors must not rebuild the screens below the theme.
        compose.onNodeWithTag("theme_Dark").performScrollTo().performClick()
        compose.waitUntil(5_000) { graph.settings.settings.value.theme == io.github.revocx35.frigatemobile.data.ThemeMode.Dark }
    }

    @Test fun signOutForgetsSecrets() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        compose.onNodeWithTag("tab_system").performClick()
        compose.waitForText("Frigate 0.18.3")
        compose.onNodeWithTag("sign_out").performScrollTo().performClick()
        compose.waitForTag("confirm_sign_out")
        compose.onNodeWithTag("confirm_sign_out").performClick()
        compose.waitForTag("sign_in")
        assertNull(graph.accounts.account.value)
        assertNull(graph.connection.value)
        assertEquals(frigate.url, graph.accounts.lastServer)
    }

    @Test fun expiredSessionWithoutPasswordSignsOut() {
        start()
        compose.waitForTag("remember")
        compose.onNodeWithTag("remember").performClick() // don't keep the password
        compose.signIn(frigate.url, "admin", "demo-pass")
        compose.waitForTag("trust_cert")
        compose.onNodeWithTag("trust_cert").performClick()
        compose.waitForTag("camera_front")
        assertFalse(graph.accounts.account.value!!.remembersPassword)
        frigate.acceptSession = false
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForText("session has ended")
        assertNull(graph.accounts.account.value)
    }

    /** Frigate restarting (503) while the session needs renewal must not forget the password. */
    @Test fun failedRenewalKeepsTheAccount() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        frigate.rotateSession()
        frigate.loginStatus = 503
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForText("renew the session")
        assertTrue(graph.accounts.account.value!!.remembersPassword)
        assertNotNull(graph.connection.value)
    }

    @Test fun expiredSessionRenewedWithStoredPassword() {
        start()
        signInAndTrust()
        compose.waitForTag("camera_front")
        // Leave the grid first: a request it cancels while signing in would make the next one sign in too.
        compose.onNodeWithTag("tab_review").performClick()
        compose.waitForTag("review_1795126902.662355-03axi9")
        val logins = frigate.requests.count { it == "POST /api/login" }
        // The server forgets the session; the stored password signs in again without the user noticing.
        frigate.rotateSession()
        compose.onNodeWithTag("tab_system").performClick()
        try {
            compose.waitForText("Frigate 0.18.3")
        } catch (e: Throwable) {
            println("REQUESTS: " + frigate.requests.takeLast(30) + " account=" + graph.accounts.account.value + " reason=" + graph.signedOutReason.value)
            throw e
        }
        assertNotNull(graph.accounts.account.value)
        assertEquals(logins + 1, frigate.requests.count { it == "POST /api/login" })
    }

}
