package io.github.revocx35.frigatemobile.data

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import javax.net.ssl.HttpsURLConnection
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * TLS trust: the system's CAs first (and user-installed ones, see network_security_config). Frigate's port 8971
 * serves a self-signed certificate by default, so the user can pin the server's exact certificate after checking
 * its SHA-256 fingerprint. A pin is scoped to the host it was confirmed for: one server never widens the trust of
 * another. For a pinned certificate the hostname check is skipped (Frigate's generated certificate does not name
 * the LAN address), and so is its expiry date: the user vouched for that exact certificate, not for its issuer.
 * There is one pin per host: trusting a new certificate drops the old one.
 */
class ServerTrust(context: Context) : X509ExtendedTrustManager() {
    private val sp = context.getSharedPreferences("trust", Context.MODE_PRIVATE)

    private val system: X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }
        .trustManagers.filterIsInstance<X509TrustManager>().first()

    /** The host of the server in use (or being added); only its pinned certificates are loaded. */
    @Volatile
    var serverHost: String? = null
        set(v) {
            if (field == v) return
            field = v
            pinned = load(v)
            resetRejected()
        }

    /** The certificate the user trusts for [serverHost], if any. */
    @Volatile var pinned: X509Certificate? = null
        private set

    private val _rejected = MutableStateFlow<X509Certificate?>(null)

    /** The untrusted certificate of the last connection to [serverHost]; null once a connection succeeds. */
    val rejected: StateFlow<X509Certificate?> = _rejected.asStateFlow()

    /** A [rejected] certificate the user looked at and didn't trust: not shown again until they press Retry. */
    val dismissed = MutableStateFlow<X509Certificate?>(null)

    val socketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@ServerTrust), null) }.socketFactory

    private val defaultVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    val hostnameVerifier = HostnameVerifier { host, session -> verifyHost(host, session) }

    fun resetRejected() {
        dismissed.value = null
        _rejected.value = null
    }

    fun pin(cert: X509Certificate) {
        val host = serverHost ?: return
        sp.edit { putString(key(host), Base64.encodeToString(cert.encoded, Base64.NO_WRAP)) }
        pinned = cert
        resetRejected()
    }

    private fun key(host: String) = "pin_" + host.lowercase()

    private fun load(host: String?): X509Certificate? =
        host?.let { sp.getString(key(it), null) }?.let { parse(Base64.decode(it, Base64.NO_WRAP)) }

    private fun isPinnedLeaf(chain: Array<out java.security.cert.Certificate>?): Boolean = pinned != null && chain?.firstOrNull() == pinned

    private fun verifyHost(host: String, session: SSLSession): Boolean {
        if (defaultVerifier.verify(host, session)) return true
        if (!host.equals(serverHost, ignoreCase = true)) return false
        return isPinnedLeaf(runCatching { session.peerCertificates }.getOrNull())
    }

    private fun check(chain: Array<X509Certificate>, host: String?, viaSystem: () -> Unit) {
        try {
            viaSystem()
        } catch (e: CertificateException) {
            if (host == null || !host.equals(serverHost, ignoreCase = true)) throw e
            if (!isPinnedLeaf(chain)) {
                _rejected.value = chain[0]
                throw e
            }
        }
        if (host.equals(serverHost, ignoreCase = true)) _rejected.value = null
    }

    private fun hostOf(socket: Socket?): String? = (socket as? SSLSocket)?.handshakeSession?.peerHost
    private fun hostOf(engine: SSLEngine?): String? = engine?.peerHost

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) =
        check(chain, hostOf(socket)) {
            if (system is X509ExtendedTrustManager) system.checkServerTrusted(chain, authType, socket) else system.checkServerTrusted(chain, authType)
        }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) =
        check(chain, hostOf(engine)) {
            if (system is X509ExtendedTrustManager) system.checkServerTrusted(chain, authType, engine) else system.checkServerTrusted(chain, authType)
        }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        check(chain, null) { system.checkServerTrusted(chain, authType) }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) = throw CertificateException("no client certs")
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) = throw CertificateException("no client certs")
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no client certs")
    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers

    companion object {
        fun parse(bytes: ByteArray): X509Certificate? = runCatching {
            CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate
        }.getOrNull()

        fun sha256(cert: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

        fun commonName(cert: X509Certificate): String {
            val dn = cert.subjectX500Principal.name
            return Regex("(?:^|,)CN=([^,]*)").find(dn)?.groupValues?.get(1) ?: dn
        }
    }
}
