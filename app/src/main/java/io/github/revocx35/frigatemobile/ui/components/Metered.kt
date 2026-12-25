package io.github.revocx35.frigatemobile.ui.components

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * True while the phone is on a network that may charge for data (mobile data, or Wi-Fi marked as metered). Behind a
 * VPN this is what the VPN reports; Tailscale passes on the state of the network below it.
 */
@Composable
fun rememberMetered(): Boolean {
    val connectivity = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    var metered by remember { mutableStateOf(connectivity.isActiveNetworkMetered) }
    DisposableEffect(connectivity) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { connectivity.unregisterNetworkCallback(callback) }
    }
    return metered
}
