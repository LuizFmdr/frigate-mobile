package io.github.revocx35.frigatemobile.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.revocx35.frigatemobile.data.AppGraph
import io.github.revocx35.frigatemobile.data.AppSettings
import io.github.revocx35.frigatemobile.data.Connection
import io.github.revocx35.frigatemobile.ui.cameras.CameraScreen
import io.github.revocx35.frigatemobile.ui.cameras.CamerasScreen
import io.github.revocx35.frigatemobile.ui.cameras.LocalLiveSessions
import io.github.revocx35.frigatemobile.ui.cameras.rememberLiveSessions
import io.github.revocx35.frigatemobile.ui.components.CertificateDialog
import io.github.revocx35.frigatemobile.ui.components.LocalConnection
import io.github.revocx35.frigatemobile.ui.login.LoginScreen
import io.github.revocx35.frigatemobile.ui.player.PlayerScreen
import io.github.revocx35.frigatemobile.ui.recordings.RecordingsScreen
import io.github.revocx35.frigatemobile.ui.review.ReviewDetailScreen
import io.github.revocx35.frigatemobile.ui.review.ReviewScreen
import io.github.revocx35.frigatemobile.ui.system.SystemScreen
import io.github.revocx35.frigatemobile.ui.timeline.TimelineScreen
import io.github.revocx35.frigatemobile.ui.theme.AppIcons
import io.github.revocx35.frigatemobile.ui.theme.FrigateTheme
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun AppRoot(graph: AppGraph, openReview: MutableStateFlow<String?>) {
    val settings by graph.settings.settings.collectAsState()
    val connection by graph.connection.collectAsState()
    val reason by graph.signedOutReason.collectAsState()
    FrigateTheme(settings.theme, settings.wallpaperColors) {
      // Test tags double as resource ids, so UI Automator (scripts/e2e-release.py) can find elements.
      Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
        val conn = connection
        if (conn == null) {
            LoginScreen(graph, reason)
        } else {
            CompositionLocalProvider(LocalConnection provides conn) {
                // Re-check the role (an admin may have changed it) and keep it current.
                LaunchedEffect(conn.session) { runCatching { graph.updateRole(conn.client.profile().role) } }
                CompositionLocalProvider(LocalLiveSessions provides rememberLiveSessions(conn)) {
                    MainNav(graph, conn, settings, openReview)
                }
                // Android 17: the permission can be missing after an upgrade or when the user takes it back.
                LocalNetworkPermissionPrompt(conn.account.address) { graph.reload() }
                // Back from checking the fingerprint on the server, for example.
                LifecycleEventEffect(Lifecycle.Event.ON_START) { graph.trust.askAgain() }
                val question by graph.trust.question.collectAsState()
                question?.let { cert ->
                    CertificateDialog(
                        cert, changed = true, previous = graph.trust.pinned,
                        onTrust = { graph.trustCertificate(cert) },
                        onCancel = graph.trust::dismiss,
                    )
                }
            }
        }
      }
    }
}

private fun enc(s: String) = Uri.encode(s)

@Composable
private fun MainNav(graph: AppGraph, conn: Connection, settings: AppSettings, openReview: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val pending by openReview.collectAsState()
    LaunchedEffect(pending) {
        pending?.let {
            nav.navigate("review/${enc(it)}") { launchSingleTop = true }
            openReview.value = null
        }
    }
    NavHost(nav, startDestination = "main", modifier = Modifier.fillMaxSize()) {
        composable("main") {
            MainTabs(
                graph = graph,
                settings = settings,
                onOpenCamera = { nav.navigate("camera/${enc(it)}") },
                onOpenReview = { nav.navigate("review/${enc(it)}") },
            )
        }
        composable("camera/{name}", arguments = listOf(navArgument("name") { type = NavType.StringType })) { e ->
            val name = e.arguments?.getString("name").orEmpty()
            CameraScreen(
                camera = name,
                settings = settings,
                store = graph.settings,
                onBack = { nav.popBackStack() },
                onOpenReview = { nav.navigate("review/${enc(it)}") },
                onOpenRecordings = { nav.navigate("recordings/${enc(it)}") },
                onOpenTimeline = { nav.navigate("timeline/${enc(it)}") },
            )
        }
        composable("review/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            ReviewDetailScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
        }
        composable("recordings/{camera}", arguments = listOf(navArgument("camera") { type = NavType.StringType })) { e ->
            val camera = e.arguments?.getString("camera").orEmpty()
            RecordingsScreen(camera, onBack = { nav.popBackStack() }) { title, subtitle, start, end ->
                nav.navigate("play/${enc(camera)}/${start.toLong()}/${end.toLong()}?title=${enc(title)}&subtitle=${enc(subtitle)}")
            }
        }
        composable("timeline/{camera}", arguments = listOf(navArgument("camera") { type = NavType.StringType })) { e ->
            val camera = e.arguments?.getString("camera").orEmpty()
            TimelineScreen(camera, onBack = { nav.popBackStack() })
        }
        composable(
            "play/{camera}/{start}/{end}?title={title}&subtitle={subtitle}",
            arguments = listOf(
                navArgument("camera") { type = NavType.StringType },
                navArgument("start") { type = NavType.LongType },
                navArgument("end") { type = NavType.LongType },
                navArgument("title") { type = NavType.StringType; defaultValue = "" },
                navArgument("subtitle") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { e ->
            val a = e.arguments!!
            val url = conn.client.urls.vod(a.getString("camera").orEmpty(), a.getLong("start").toDouble(), a.getLong("end").toDouble()).toString()
            PlayerScreen(a.getString("title").orEmpty(), a.getString("subtitle").orEmpty(), url, onBack = { nav.popBackStack() })
        }
    }
}

private data class MainTab(val label: String, val icon: ImageVector, val tag: String)

private val mainTabs = listOf(
    MainTab("Cameras", AppIcons.Videocam, "tab_cameras"),
    MainTab("Review", AppIcons.Review, "tab_review"),
    MainTab("System", AppIcons.Settings, "tab_system"),
)

/** The three main screens: a short bottom bar on phones, a rail at the side on wide screens (landscape, tablets). */
@Composable
private fun MainTabs(graph: AppGraph, settings: AppSettings, onOpenCamera: (String) -> Unit, onOpenReview: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val conn = LocalConnection.current
    // Unreviewed alerts of the last 24 hours, on the Review tab: checked again whenever the tab changes, and by the Review tab itself.
    var alerts by remember(conn) { mutableIntStateOf(0) }
    LaunchedEffect(conn, tab) { runCatching { conn.client.reviewCounts() }.onSuccess { alerts = it.unreviewedAlerts } }
    val content: @Composable () -> Unit = {
        when (tab) {
            0 -> CamerasScreen(settings, graph.settings, onOpen = onOpenCamera)
            1 -> ReviewScreen(onOpen = onOpenReview, onAlertCount = { alerts = it })
            else -> SystemScreen(graph)
        }
    }
    val icon: @Composable (Int) -> Unit = { i ->
        val t = mainTabs[i]
        if (i == 1 && alerts > 0) {
            BadgedBox(badge = {
                Badge(Modifier.semantics { contentDescription = "$alerts unreviewed alerts" }) { Text(if (alerts > 99) "99+" else alerts.toString()) }
            }) { Icon(t.icon, null) }
        } else {
            Icon(t.icon, null)
        }
    }
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    if (wide) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Spacer(Modifier.weight(1f))
                mainTabs.forEachIndexed { i, t ->
                    NavigationRailItem(
                        selected = tab == i, onClick = { tab = i }, icon = { icon(i) }, label = { Text(t.label) },
                        modifier = Modifier.padding(vertical = 4.dp).testTag(t.tag),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            Box(Modifier.weight(1f).consumeWindowInsets(NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start))) { content() }
        }
    } else {
        Scaffold(
            bottomBar = {
                ShortNavigationBar {
                    mainTabs.forEachIndexed { i, t ->
                        ShortNavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { icon(i) }, label = { Text(t.label) }, modifier = Modifier.testTag(t.tag))
                    }
                }
            },
        ) { padding ->
            // Consume only the bottom bar's inset: each tab's own TopAppBar still needs the status bar inset.
            Box(Modifier.padding(bottom = padding.calculateBottomPadding()).consumeWindowInsets(PaddingValues(bottom = padding.calculateBottomPadding()))) {
                content()
            }
        }
    }
}
