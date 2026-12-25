package io.github.revocx35.frigatemobile

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import io.github.revocx35.frigatemobile.core.ServerAddress
import io.github.revocx35.frigatemobile.data.AlertWorker
import io.github.revocx35.frigatemobile.data.AppGraph
import io.github.revocx35.frigatemobile.data.SignInResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AlertWorkerTest {
    private val frigate = FakeFrigateServer()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph: AppGraph get() = app.graph

    @After fun tearDown() = frigate.close()

    private fun signIn(remember: Boolean = true) {
        val address = ServerAddress.parse(frigate.url)!!
        graph.trust.serverHost = address.host
        graph.trust.pin(frigate.cert.certificate)
        assertEquals(SignInResult.Ok, runBlocking { graph.signIn(address, "admin", "demo-pass", remember) })
    }

    /** [attempt] 1 is the last one: a failed first attempt (0) is retried. */
    private fun run(attempt: Int = 1): ListenableWorker.Result =
        runBlocking { TestListenableWorkerBuilder<AlertWorker>(app).setRunAttemptCount(attempt).build().doWork() }

    @Test fun notifiesNewAlertsOnce() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = 1_000.0 // older than both fixture items
        assertEquals(ListenableWorker.Result.success(), run())
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertEquals(2, nm.allNotifications.size)
        assertTrue(nm.allNotifications.any { it.extras.getString("android.title")!!.startsWith("Car") })
        assertTrue(graph.settings.lastNotified > 1_000.0)
        // Nothing new: no duplicate notifications.
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(2, nm.allNotifications.size)
    }

    private fun notifications() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private fun scheduled() = WorkManager.getInstance(app).getWorkInfosForUniqueWork("frigate-alerts").get().any { !it.state.isFinished }

    @Test fun alertChecksResumeAfterSigningInAgain() {
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        AlertWorker.schedule(app)
        graph.signOut()
        assertFalse(scheduled())
        signIn()
        assertTrue("the switch is on, so the checks must run", scheduled())
    }

    @Test fun signingInAgainDoesNotNotifyOldAlerts() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = 1_000.0 // older than both fixture items
        graph.signOut()
        signIn()
        run()
        assertEquals(0, notifications().size)
    }

    @Test fun signInDoesNotStartChecksTheUserTurnedOff() {
        signIn()
        assertFalse(scheduled())
    }

    @Test fun tellsWhenTheSessionEnded() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        signIn(remember = false)
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = 1_000.0
        frigate.acceptSession = false
        run()
        assertEquals(listOf("Camera alerts stopped"), notifications().map { it.extras.getString("android.title") })
        frigate.acceptSession = true
        signIn()
        assertEquals(0, notifications().size)
    }

    @Test fun tellsWhenTheCertificateChanged() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = System.currentTimeMillis() / 1000.0
        frigate.recreateWithNewCertificate()
        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(notifications().single().extras.getString("android.text")!!.contains("certificate changed"))
        // Trusted again: the next check works and takes the notice away.
        graph.trustCertificate(frigate.cert.certificate)
        run()
        assertEquals(0, notifications().size)
    }

    /** One quick retry. More would back off for up to 5 hours; the next periodic run is 15 minutes away. */
    @Test fun anOutageDoesNotDelayTheNextChecks() {
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = 1_000.0
        frigate.close()
        assertEquals(ListenableWorker.Result.retry(), run(attempt = 0))
        assertEquals(ListenableWorker.Result.success(), run(attempt = 1))
        assertEquals("nothing may be skipped", 1_000.0, graph.settings.lastNotified, 0.0)
    }

    @Test fun firstRunOnlyRemembersNow() {
        signIn()
        graph.settings.update { it.copy(alertNotifications = true) }
        graph.settings.lastNotified = 0.0
        run()
        assertTrue(graph.settings.lastNotified > 0)
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
    }

    @Test fun offWhenDisabledOrSignedOut() {
        assertEquals(ListenableWorker.Result.success(), run())
        signIn()
        graph.settings.lastNotified = 1_000.0
        run()
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
    }
}
