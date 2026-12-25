package io.github.revocx35.frigatemobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.data.ServerTrust
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import java.security.cert.X509Certificate
import java.text.DateFormat

/**
 * Asks the user to check a certificate Android doesn't trust. [changed]: this server was trusted before (with
 * [previous], if that was a pinned certificate), so a different one is a warning sign and the text says so.
 */
@Composable
fun CertificateDialog(cert: X509Certificate, changed: Boolean, previous: X509Certificate?, onTrust: () -> Unit, onCancel: () -> Unit) {
    val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(AppIcons.Shield, null) },
        title = { Text(if (changed) "The server's certificate changed" else "Trust this certificate?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (changed) {
                        "Frigate makes a new certificate when its container is recreated, for example by an update. If that didn't " +
                            "just happen, someone may be intercepting the connection: tap Cancel. Compare the new fingerprint with your server's:"
                    } else {
                        "Android doesn't trust the server's certificate. Frigate creates its own (self-signed) certificate, so this " +
                            "is expected the first time. Compare the fingerprint with your server's before trusting it:"
                    },
                )
                Text("Name: ${ServerTrust.commonName(cert)}")
                Text("Valid until: ${df.format(cert.notAfter)}")
                Text(if (changed) "New SHA-256:" else "SHA-256:", style = MaterialTheme.typography.labelMedium)
                Fingerprint(cert, "fingerprint")
                if (previous != null) {
                    Text("Trusted until now:", style = MaterialTheme.typography.labelMedium)
                    Fingerprint(previous, "previous_fingerprint")
                }
                Text(
                    "On the server: openssl s_client -connect HOST:8971 </dev/null | openssl x509 -noout -fingerprint -sha256",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onTrust, modifier = Modifier.testTag("trust_cert")) { Text("Trust") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun Fingerprint(cert: X509Certificate, tag: String) =
    Text(ServerTrust.sha256(cert), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(tag))
