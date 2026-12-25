package io.github.revocx35.frigatemobile.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/**
 * Live view source. [Full] plays the camera's own stream through go2rtc (full resolution and frame rate) and
 * falls back to MJPEG when the camera has no go2rtc stream. The MJPEG options re-encode Frigate's detect stream,
 * so they are capped at the detect resolution and frame rate.
 */
enum class LiveQuality(val label: String, val height: Int, val fps: Int, val full: Boolean = false) {
    Full("Full · camera stream via go2rtc", 720, 10, full = true),
    Low("MJPEG low · 360p, up to 3 fps", 360, 3),
    Medium("MJPEG medium · 480p, up to 5 fps", 480, 5),
    High("MJPEG high · 720p, up to 10 fps", 720, 10),
}

data class AppSettings(
    val theme: ThemeMode = ThemeMode.System,
    val liveQuality: LiveQuality = LiveQuality.Full,
    val showBoxes: Boolean = false,
    /** Camera grid plays each visible camera live (go2rtc sub stream) instead of a frame every 2 s. */
    val liveGrid: Boolean = true,
    /** The live grid also on mobile data and other metered networks. */
    val liveGridOnMetered: Boolean = false,
    val alertNotifications: Boolean = false,
    val notifyDetections: Boolean = false,
    val icon: IconChoice = IconChoice.Default,
    /** Material You colors from the wallpaper (Android 12+); off: the app's own colors. */
    val wallpaperColors: Boolean = true,
    /** Camera grid columns on a phone held upright: 1 (big pictures) or 2 (more cameras at once). */
    val gridColumns: Int = 1,
)

class SettingsStore(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load() = AppSettings(
        theme = enumOr(sp.getString("theme", null), ThemeMode.System),
        liveQuality = enumOr(sp.getString("live_mode", null), LiveQuality.Full),
        showBoxes = sp.getBoolean("show_boxes", false),
        liveGrid = sp.getBoolean("live_grid", true),
        liveGridOnMetered = sp.getBoolean("live_grid_metered", false),
        alertNotifications = sp.getBoolean("alert_notifications", false),
        notifyDetections = sp.getBoolean("notify_detections", false),
        icon = enumOr(sp.getString("icon", null), IconChoice.Default),
        wallpaperColors = sp.getBoolean("wallpaper_colors", true),
        gridColumns = sp.getInt("grid_columns", 1).coerceIn(1, 2),
    )

    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(_settings.value)
        sp.edit {
            putString("theme", s.theme.name)
            putString("live_mode", s.liveQuality.name)
            putBoolean("show_boxes", s.showBoxes)
            putBoolean("live_grid", s.liveGrid)
            putBoolean("live_grid_metered", s.liveGridOnMetered)
            putBoolean("alert_notifications", s.alertNotifications)
            putBoolean("notify_detections", s.notifyDetections)
            putString("icon", s.icon.name)
            putBoolean("wallpaper_colors", s.wallpaperColors)
            putInt("grid_columns", s.gridColumns)
        }
        _settings.value = s
    }

    /** The live stream label (`live.streams` key) last chosen for [camera], if any. */
    fun liveStream(camera: String): String? = sp.getString("stream_$camera", null)

    fun setLiveStream(camera: String, label: String) = sp.edit { putString("stream_$camera", label) }

    /** Start time of the newest review item already notified (epoch seconds). */
    var lastNotified: Double
        get() = sp.getString("last_notified", null)?.toDoubleOrNull() ?: 0.0
        set(v) = sp.edit { putString("last_notified", v.toString()) }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}
