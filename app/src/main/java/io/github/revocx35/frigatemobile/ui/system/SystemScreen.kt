package io.github.revocx35.frigatemobile.ui.system

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.revocx35.frigatemobile.ui.components.Group
import io.github.revocx35.frigatemobile.ui.components.groupItemColors
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.revocx35.frigatemobile.BuildConfig
import io.github.revocx35.frigatemobile.core.FrigateStats
import io.github.revocx35.frigatemobile.data.AlertWorker
import io.github.revocx35.frigatemobile.data.AppGraph
import io.github.revocx35.frigatemobile.data.LiveQuality
import io.github.revocx35.frigatemobile.data.ServerTrust
import io.github.revocx35.frigatemobile.data.ThemeMode
import io.github.revocx35.frigatemobile.ui.components.Load
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import io.github.revocx35.frigatemobile.ui.components.SectionTitle
import io.github.revocx35.frigatemobile.ui.components.formatDecimal
import io.github.revocx35.frigatemobile.ui.components.formatMb
import io.github.revocx35.frigatemobile.ui.components.formatUptime
import io.github.revocx35.frigatemobile.ui.components.rememberLoader
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import io.github.revocx35.frigatemobile.ui.theme.LocalStatusColors
import java.util.Locale

/** Server health (Frigate's stats), app settings and the account. */
@Composable
fun SystemScreen(graph: AppGraph) {
    val conn = LocalConnection.current
    val settings by graph.settings.settings.collectAsState()
    val loader = rememberLoader(conn) { conn.client.stats() }
    val context = LocalContext.current
    var confirmSignOut by remember { mutableStateOf(false) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) enableNotifications(graph)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("System") },
                actions = { IconButton(onClick = loader::refresh) { Icon(AppIcons.Refresh, "Refresh") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp).testTag("system")) {
            SectionTitle("Server", inset = true)
            when (val s = loader.state) {
                Load.Loading -> Group { LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp)) }
                is Load.Failed -> Group { ListItem(headlineContent = { Text(s.message) }, leadingContent = { Icon(AppIcons.Error, null) }, colors = groupItemColors()) }
                is Load.Ok -> StatsSection(s.value)
            }

            SectionTitle("Notifications", inset = true)
            Group {
                ListItem(
                    headlineContent = { Text("Alert notifications") },
                    supportingContent = { Text("Checks for new unreviewed alerts about every 15 minutes") },
                    leadingContent = { Icon(AppIcons.Notifications, null) },
                    trailingContent = {
                        Switch(
                            checked = settings.alertNotifications,
                            onCheckedChange = { on ->
                                if (!on) {
                                    graph.settings.update { it.copy(alertNotifications = false) }
                                    AlertWorker.cancel(context)
                                } else if (Build.VERSION.SDK_INT >= 33 && !AlertWorker.canNotify(context)) {
                                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    enableNotifications(graph)
                                }
                            },
                            modifier = Modifier.testTag("notifications_switch"),
                        )
                    },
                    colors = groupItemColors(),
                )
                if (settings.alertNotifications) {
                    ListItem(
                        headlineContent = { Text("Also notify about detections") },
                        leadingContent = { Icon(AppIcons.Detect, null) },
                        trailingContent = {
                            Switch(checked = settings.notifyDetections, onCheckedChange = { on -> graph.settings.update { it.copy(notifyDetections = on) } })
                        },
                        colors = groupItemColors(),
                    )
                }
            }

            SectionTitle("Live view", inset = true)
            Group {
                ChoiceItem("Quality", settings.liveQuality.label, LiveQuality.entries.map { it.label }, AppIcons.Hd) { i ->
                    graph.settings.update { it.copy(liveQuality = LiveQuality.entries[i]) }
                }
                ListItem(
                    headlineContent = { Text("Live camera grid") },
                    supportingContent = { Text("Cameras play live on the home screen (sub stream). Off: a still frame every 2 s, less data.") },
                    leadingContent = { Icon(AppIcons.Grid, null) },
                    trailingContent = {
                        Switch(checked = settings.liveGrid, onCheckedChange = { on -> graph.settings.update { it.copy(liveGrid = on) } }, modifier = Modifier.testTag("live_grid_switch"))
                    },
                    colors = groupItemColors(),
                )
                if (settings.liveGrid) {
                    ListItem(
                        headlineContent = { Text("Live grid on mobile data") },
                        supportingContent = { Text("Off: still frames while the phone is on mobile data or a metered network.") },
                        leadingContent = { Icon(AppIcons.Speed, null) },
                        trailingContent = {
                            Switch(checked = settings.liveGridOnMetered, onCheckedChange = { on -> graph.settings.update { it.copy(liveGridOnMetered = on) } }, modifier = Modifier.testTag("live_grid_metered_switch"))
                        },
                        colors = groupItemColors(),
                    )
                }
                ListItem(
                    headlineContent = { Text("Show detection boxes") },
                    supportingContent = { Text("MJPEG live view only") },
                    leadingContent = { Icon(AppIcons.Detect, null) },
                    trailingContent = { Switch(checked = settings.showBoxes, onCheckedChange = { on -> graph.settings.update { it.copy(showBoxes = on) } }) },
                    colors = groupItemColors(),
                )
            }

            SectionTitle("Appearance", inset = true)
            Group {
                ListItem(
                    headlineContent = { Text("Theme") },
                    leadingContent = { Icon(AppIcons.DarkMode, null) },
                    supportingContent = {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            ThemeMode.entries.forEachIndexed { i, mode ->
                                SegmentedButton(
                                    selected = settings.theme == mode,
                                    onClick = { graph.settings.update { it.copy(theme = mode) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                                    label = { Text(mode.label, maxLines = 1) },
                                    modifier = Modifier.testTag("theme_${mode.name}"),
                                )
                            }
                        }
                    },
                    colors = groupItemColors(),
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ListItem(
                        headlineContent = { Text("Colors from wallpaper") },
                        supportingContent = { Text("Off: Frigate Mobile's own blue and slate colors") },
                        leadingContent = { Icon(AppIcons.Palette, null) },
                        trailingContent = {
                            Switch(checked = settings.wallpaperColors, onCheckedChange = { on -> graph.settings.update { it.copy(wallpaperColors = on) } }, modifier = Modifier.testTag("wallpaper_colors_switch"))
                        },
                        colors = groupItemColors(),
                    )
                }
            }

            SectionTitle("App icon", inset = true)
            AppIconSection(graph)

            SectionTitle("Account", inset = true)
            val account = conn.account
            Group {
                ListItem(
                    headlineContent = { Text(if (account.authDisabled) "No sign-in (authentication off)" else account.user) },
                    supportingContent = { Text("${account.role.replaceFirstChar { it.uppercase() }} on ${account.server}") },
                    leadingContent = { Icon(AppIcons.Person, null) },
                    colors = groupItemColors(),
                )
                graph.trust.pinned?.let { cert ->
                    ListItem(
                        headlineContent = { Text("Trusted certificate: ${ServerTrust.commonName(cert)}") },
                        supportingContent = { Text("SHA-256 " + ServerTrust.sha256(cert), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(AppIcons.Shield, null) },
                        colors = groupItemColors(),
                    )
                }
                ListItem(
                    headlineContent = { Text("Sign out", color = MaterialTheme.colorScheme.error) },
                    leadingContent = { Icon(AppIcons.Logout, null, tint = MaterialTheme.colorScheme.error) },
                    colors = groupItemColors(),
                    modifier = Modifier.clickable { confirmSignOut = true }.testTag("sign_out"),
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                AppLogo(graph, 32.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Frigate Mobile ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                    Text("Unofficial client for Frigate NVR. Open source, MIT license.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            icon = { Icon(AppIcons.Logout, null) },
            title = { Text("Sign out?") },
            text = { Text("The app forgets the session and the saved password. Notifications stop.") },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; graph.signOut() }, modifier = Modifier.testTag("confirm_sign_out")) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}

private fun enableNotifications(graph: AppGraph) {
    graph.settings.lastNotified = System.currentTimeMillis() / 1000.0
    graph.settings.update { it.copy(alertNotifications = true) }
    AlertWorker.schedule(graph.context)
}

/** Frigate's health: version and uptime, load, detectors, GPUs and storage; then each camera's frame rate. */
@Composable
private fun StatsSection(s: FrigateStats) {
    val status = LocalStatusColors.current
    val updateAvailable = s.latestVersion != null && s.version != null && !s.version!!.startsWith(s.latestVersion!!)
    Group {
        ListItem(
            headlineContent = { Text("Frigate ${s.version ?: "?"}") },
            supportingContent = s.uptimeSeconds?.let { { Text("Up ${formatUptime(it)}") } },
            leadingContent = { Icon(AppIcons.Server, null) },
            trailingContent = if (updateAvailable) {
                { Text("${s.latestVersion} available", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
            } else null,
            colors = groupItemColors(),
        )
        if (s.cpuPercent != null || s.memPercent != null) {
            ListItem(
                headlineContent = { Text("Load") },
                supportingContent = { Text(listOfNotNull(s.cpuPercent?.let { "CPU ${pct(it)}" }, s.memPercent?.let { "memory ${pct(it)}" }).joinToString(", ")) },
                leadingContent = { Icon(AppIcons.Speed, null) },
                colors = groupItemColors(),
            )
        }
        s.detectors.forEach { d ->
            ListItem(
                headlineContent = { Text("Detector ${d.name}") },
                supportingContent = { Text(formatDecimal("%.1f ms inference", d.inferenceMs)) },
                leadingContent = { Icon(AppIcons.Memory, null) },
                colors = groupItemColors(),
            )
        }
        s.gpus.forEach { g ->
            ListItem(
                headlineContent = { Text(g.name) },
                supportingContent = { Text(listOfNotNull(g.gpuPercent?.let { "GPU ${pct(it)}" }, g.memPercent?.let { "memory ${pct(it)}" }).joinToString(", ")) },
                leadingContent = { Icon(AppIcons.Memory, null) },
                colors = groupItemColors(),
            )
        }
        s.storage.forEach { st ->
            ListItem(
                headlineContent = { Text(st.path) },
                supportingContent = {
                    Column {
                        Text("${formatMb(st.used)} of ${formatMb(st.total)}")
                        LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                },
                leadingContent = { Icon(AppIcons.Storage, null) },
                colors = groupItemColors(),
            )
        }
    }
    if (s.cameras.isNotEmpty()) {
        SectionTitle("Cameras", inset = true)
        Group {
            s.cameras.forEach { c ->
                ListItem(
                    headlineContent = { Text(c.name) },
                    supportingContent = {
                        Text(if (c.online) formatDecimal("%.1f fps, detecting at %.1f fps", c.cameraFps, c.detectionFps) else "No frames received")
                    },
                    leadingContent = { Icon(AppIcons.Videocam, if (c.online) "Online" else "Offline", tint = if (c.online) status.online else status.offline) },
                    colors = groupItemColors(),
                )
            }
        }
    }
}

private fun pct(v: Double) = String.format(Locale.getDefault(), "%.0f%%", v)

@Composable
private fun ChoiceItem(title: String, value: String, options: List<String>, icon: ImageVector, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(value) },
            leadingContent = { Icon(icon, null) },
            trailingContent = { Icon(AppIcons.ExpandMore, null) },
            colors = groupItemColors(),
            modifier = Modifier.clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(i) }) }
        }
    }
}
