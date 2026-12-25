package io.github.revocx35.frigatemobile

import androidx.test.core.app.ApplicationProvider
import io.github.revocx35.frigatemobile.core.FrigateException
import io.github.revocx35.frigatemobile.core.ServerAddress
import io.github.revocx35.frigatemobile.data.SignInResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** OkHttp repeats the Cookie header (and a 307's body) on the host a redirect names: the app must not follow any. */
@RunWith(RobolectricTestRunner::class)
class RedirectTest {
    private val frigate = FakeFrigateServer()
    private val other = FakeFrigateServer()
    private val graph get() = ApplicationProvider.getApplicationContext<TestApp>().graph

    @After fun tearDown() { frigate.close(); other.close() }

    @Test fun neitherCookieNorPasswordFollowARedirect() = runBlocking {
        val address = ServerAddress.parse(frigate.url)!!
        graph.trust.serverHost = address.host
        // Same host name, other port: the pinned certificate would let the second server in.
        frigate.shareCertificateWith(other)
        graph.trust.pin(frigate.cert.certificate)
        assertEquals(SignInResult.Ok, graph.signIn(address, "admin", "demo-pass", true))
        frigate.redirectTo = other.url + "/api/profile"
        try {
            graph.connection.value!!.client.profile(); fail()
        } catch (e: FrigateException.Http) {
            assertTrue(e.message!!.contains("redirects to https://localhost"))
        }
        assertTrue("the other server got: ${other.requests}", other.requests.isEmpty())
    }
}
