package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A square in the control panel. Android lets an app work some of these itself; for the ones that [opens] Android's
 * own switch, the square shows whether it's on and one tap brings that switch up.
 */
enum class Control(val title: String, val icon: Int, val opens: Boolean = false) {
    WIFI("Wi-Fi", R.drawable.g_wifi, true),
    BLUETOOTH("Bluetooth", R.drawable.g_bluetooth, true),
    TORCH("torch", R.drawable.g_torch),
    ROTATE("rotation", R.drawable.g_rotate),
    DATA("internet", R.drawable.g_data, true),
    FLIGHT("flight mode", R.drawable.g_plane, true),
    QUIET("do not disturb", R.drawable.g_quiet),
    RING("sound", R.drawable.g_ring),
    PLACE("location", R.drawable.g_place, true),
    SAVER("battery saver", R.drawable.g_battery, true),
    HOTSPOT("hotspot", R.drawable.g_hotspot, true),
    NFC("NFC", R.drawable.g_nfc, true),
    SHOT("screenshot", R.drawable.g_shot);

    companion object {
        /** How many show before the panel is opened out. */
        const val ROW = 4
        fun read(s: String?): List<Control> = s?.split(',')?.mapNotNull { n -> entries.find { it.name == n.trim() } }?.distinct()?.ifEmpty { null } ?: entries.toList()
        fun write(l: List<Control>) = l.joinToString(",") { it.name }
    }
}

/** Reads and changes what the squares and sliders stand for. Brightness and rotation need "modify system settings"; do not disturb is changed through the notification listener. */
object Controls {
    private var torch = false
    private var lamp: String? = null
    private var told: (() -> Unit)? = null
    private val watch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) { if (id == lamp) { torch = on; told?.invoke() } }
    }

    /** Follows the torch while the panel is open, since other apps can switch it too. */
    fun follow(c: Context, changed: (() -> Unit)?) {
        val cams = c.getSystemService(CameraManager::class.java)
        told = changed
        if (changed == null) { cams.unregisterTorchCallback(watch); return }
        if (lamp == null) lamp = runCatching { cams.cameraIdList.firstOrNull { cams.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true } }.getOrNull()
        cams.registerTorchCallback(watch, Handler(Looper.getMainLooper()))
    }

    fun mayWrite(c: Context) = Settings.System.canWrite(c)
    fun askWrite(c: Context) = c.go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", c.packageName, null)))
    private fun sys(c: Context, k: String) = Settings.System.getInt(c.contentResolver, k, 0)
    private fun Context.go(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    @SuppressLint("MissingPermission", "WifiManagerLeak")
    fun on(c: Context, k: Control): Boolean = runCatching {
        when (k) {
            Control.WIFI -> c.getSystemService(WifiManager::class.java).isWifiEnabled
            Control.BLUETOOTH -> c.getSystemService(BluetoothManager::class.java).adapter?.isEnabled == true
            Control.TORCH -> torch
            Control.ROTATE -> sys(c, Settings.System.ACCELEROMETER_ROTATION) == 1
            Control.DATA -> Settings.Global.getInt(c.contentResolver, "mobile_data", 0) == 1
            Control.FLIGHT -> Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            Control.QUIET -> c.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
            Control.RING -> ringer(c) == AudioManager.RINGER_MODE_NORMAL
            Control.PLACE -> c.getSystemService(LocationManager::class.java).isLocationEnabled
            Control.SAVER -> c.getSystemService(PowerManager::class.java).isPowerSaveMode
            Control.NFC -> NfcAdapter.getDefaultAdapter(c)?.isEnabled == true
            Control.HOTSPOT, Control.SHOT -> false
        }
    }.getOrDefault(false)

    /** During do not disturb Android tells apps the phone is silent, whatever the ringer is really set to. */
    private fun ringer(c: Context) = if (on(c, Control.QUIET)) Settings.Global.getInt(c.contentResolver, Settings.Global.MODE_RINGER, AudioManager.RINGER_MODE_NORMAL)
        else c.getSystemService(AudioManager::class.java).ringerMode

    fun label(c: Context, k: Control) = if (k == Control.RING) when (ringer(c)) { AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; AudioManager.RINGER_MODE_SILENT -> "silent"; else -> "sound on" }
        else if (k == Control.ROTATE) (if (on(c, k)) "auto-rotate" else "rotation locked") else k.title

    /** Phones without the part don't get the square. */
    fun has(c: Context, k: Control) = when (k) {
        Control.TORCH -> c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_FLASH)
        Control.NFC -> NfcAdapter.getDefaultAdapter(c) != null
        Control.DATA, Control.HOTSPOT -> c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
        else -> true
    }

    private fun later(ms: Long, job: () -> Unit) { Handler(Looper.getMainLooper()).postDelayed(job, ms) }

    /** Does the job, or opens Android's own switch for it. True when the panel should get out of the way. */
    fun tap(s: KeyService, k: Control): Boolean {
        fun open(vararg actions: String) = actions.any { s.go(Intent(it)) }
        when (k) {
            Control.WIFI -> open(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
            Control.DATA -> open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_DATA_ROAMING_SETTINGS)
            Control.BLUETOOTH -> open(Settings.ACTION_BLUETOOTH_SETTINGS)
            Control.FLIGHT -> open(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            Control.PLACE -> open(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            Control.SAVER -> open(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            Control.HOTSPOT -> open("com.android.settings.WIFI_TETHER_SETTINGS", "android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
            Control.NFC -> open(Settings.Panel.ACTION_NFC, Settings.ACTION_NFC_SETTINGS)
            Control.SHOT -> later(450) { s.shot() }
            Control.TORCH -> { lamp?.let { id -> runCatching { s.getSystemService(CameraManager::class.java).setTorchMode(id, !torch) } }; return false }
            Control.ROTATE -> {
                if (!mayWrite(s)) return askWrite(s)
                Settings.System.putInt(s.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on(s, k)) 0 else 1); return false
            }
            Control.QUIET -> {
                val ears = NotifService.live ?: return open("android.settings.ZEN_MODE_SETTINGS")
                if (!on(s, k)) { ears.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY); return false }
                ears.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_ALL)
                // That ends only what Tessera began. Setting the ringer to what it already is ends it however it began.
                later(250) {
                    if (on(s, k)) {
                        val bell = ringer(s)
                        val done = bell != AudioManager.RINGER_MODE_SILENT && runCatching { s.getSystemService(AudioManager::class.java).ringerMode = bell }.isSuccess
                        if (!done) { s.clear(); open("android.settings.ZEN_MODE_SETTINGS") }
                    }
                }
                return false
            }
            // Silent is left to the volume keys: Android ties it to Do Not Disturb and asks for yet another permission.
            Control.RING -> {
                val a = s.getSystemService(AudioManager::class.java)
                val quiet = on(s, Control.QUIET)
                if (quiet && NotifService.live == null) return open(Settings.ACTION_SOUND_SETTINGS)
                val next = if (ringer(s) == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
                if (runCatching { a.ringerMode = next }.isFailure) return open(Settings.ACTION_SOUND_SETTINGS)
                // Android takes a change of ringer as the end of do not disturb, which nobody asked for.
                if (quiet) later(300) { if (!on(s, Control.QUIET)) NotifService.live?.requestInterruptionFilter(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY) }
                return false
            }
        }
        return true
    }

    // ---- brightness and volume ----

    /** What every app counts to. OnePlus counts to 4095 inside, but turns what apps read and write into this scale by itself. */
    private const val MOST = 255
    private const val LEAST = 4

    fun autoBright(c: Context) = sys(c, Settings.System.SCREEN_BRIGHTNESS_MODE) == 1
    fun autoBright(c: Context, on: Boolean) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) 1 else 0) }
    fun bright(c: Context) = share(sys(c, Settings.System.SCREEN_BRIGHTNESS), LEAST, MOST)
    fun bright(c: Context, f: Float) { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level(f, LEAST, MOST)) }

    /** Eyes notice small changes in the dark far more than in the light, so the slider is curved to match. */
    fun level(f: Float, low: Int, high: Int) = (low + (high - low) * f.coerceIn(0f, 1f).pow(2.2f)).roundToInt()
    fun share(v: Int, low: Int, high: Int) = ((v - low).coerceIn(0, high - low) / (high - low).toFloat()).pow(1 / 2.2f)

    fun volume(c: Context) = c.getSystemService(AudioManager::class.java).let { it.getStreamVolume(AudioManager.STREAM_MUSIC) / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }
    fun volume(c: Context, f: Float) = c.getSystemService(AudioManager::class.java).let { runCatching { it.setStreamVolume(AudioManager.STREAM_MUSIC, (f * it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0) } }
}
