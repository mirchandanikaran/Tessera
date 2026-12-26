package app.tessera.launcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Process
import java.io.File
import java.util.Date

/** Process-wide setup: settings, the crash notebook and the screen-off watcher behind the lock screen. */
class TesseraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Trouble.watch(this)
        Prefs.init(this)
        Widgets.init(this)
        if (BuildConfig.FULL) { Texts.start(this); History.start(this) }
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = LockActivity.cover(c)
        }, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }
}

/**
 * Keeps the last failure in a private file so the settings page can show it. Nothing is sent anywhere;
 * the owner decides whether to copy it.
 */
object Trouble {
    private lateinit var file: File

    fun watch(ctx: Context) {
        file = File(ctx.filesDir, "trouble.txt")
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            note("crash in ${t.name}", e)
            next?.uncaughtException(t, e) ?: Process.killProcess(Process.myPid())
        }
    }

    fun note(where: String, e: Throwable) {
        runCatching {
            val phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.DISPLAY})"
            file.writeText("Tessera ${BuildConfig.VERSION_NAME}\n$phone\n${Date()}\n$where\n\n${e.stackTraceToString().take(6000)}")
        }
    }

    /** Runs [block], recording a failure instead of letting it take the launcher down. */
    inline fun <T> guard(where: String, fallback: T, block: () -> T): T = try { block() } catch (e: Exception) { note(where, e); fallback }

    fun read(): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear() { runCatching { file.delete() } }
}
