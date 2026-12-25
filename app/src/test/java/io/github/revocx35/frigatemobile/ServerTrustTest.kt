package io.github.revocx35.frigatemobile

import androidx.test.core.app.ApplicationProvider
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import javax.net.ssl.SSLSession

/** What the app asks the user about after real TLS handshakes with [FakeFrigateServer]. */
@RunWith(RobolectricTestRunner::class)
class ServerTrustTest {
    private val frigate = FakeFrigateServer()
    private val graph get() = ApplicationProvider.getApplicationContext<TestApp>().graph
    private val trust get() = graph.trust

    @After fun tearDown() = frigate.close()

    private fun connects(): Boolean = runCatching {
        graph.baseHttp.connectionPool.evictAll()
        graph.baseHttp.newCall(Request.Builder().url(frigate.url).build()).execute().close()
    }.isSuccess

    @Test fun asksAboutAChangedCertificateUntilTheServerIsBack() {
        val original = frigate.cert
        trust.serverHost = "localhost"
        trust.pin(original.certificate)
        assertTrue(connects())
        frigate.recreateWithNewCertificate()
        assertFalse(connects())
        assertEquals(frigate.cert.certificate, trust.question.value)
        frigate.restart(original)
        assertTrue(connects())
        assertNull("Trust would now replace the good certificate", trust.question.value)
        assertNull(trust.rejected.value)
    }

    /** A resumed TLS session skips the certificate check and only runs the host name check. */
    @Test fun aResumedSessionEndsTheQuestion() {
        val original = frigate.cert.certificate
        trust.serverHost = "localhost"
        trust.pin(original)
        frigate.recreateWithNewCertificate()
        assertFalse(connects())
        val resumed = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SSLSession::class.java)) { _, m, _ ->
            if (m.name == "getPeerCertificates") arrayOf(original) else null
        } as SSLSession
        assertTrue(trust.hostnameVerifier.verify("localhost", resumed))
        assertNull(trust.question.value)
        assertNull(trust.rejected.value)
    }

    /** Without a pin the server had a certificate Android trusts: an unknown one is an error, not a question. */
    @Test fun neverAsksAboutAServerWithoutAPin() {
        trust.serverHost = "localhost"
        assertFalse(connects())
        assertEquals("sign-in still offers it", frigate.cert.certificate, trust.rejected.value)
        assertNull(trust.question.value)
        trust.askAgain()
        assertNull(trust.question.value)
    }
}
