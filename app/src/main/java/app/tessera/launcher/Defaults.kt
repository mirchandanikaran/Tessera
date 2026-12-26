package app.tessera.launcher

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Whether Tessera is the phone's own choice for calls and texts. Only the full build can be. */
object Defaults {
    const val PHONE = RoleManager.ROLE_DIALER
    const val TEXTS = RoleManager.ROLE_SMS
    private var askedAt = 0L
    /** True after Android or the owner said no, until it works. */
    var refused = false
        private set
    const val HOW = "Did it say access was denied? Tap here to open App info, then tap the three dots at the top, \u201cAllow restricted settings\u201d, and try again. Android asks this of any app that didn't come from a store, so only do it for apps you trust."

    fun info(a: Activity) = runCatching { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", a.packageName, null))) }

    private fun holds(c: Context, role: String) = BuildConfig.FULL && runCatching { c.getSystemService(RoleManager::class.java).isRoleHeld(role) }.getOrDefault(false)
    fun phone(c: Context) = holds(c, PHONE)
    fun texts(c: Context) = holds(c, TEXTS)

    /** Opens Android's own box; the choice is always the owner's. */
    @Suppress("DEPRECATION")
    fun ask(a: Activity, role: String, code: Int) {
        askedAt = SystemClock.elapsedRealtime()
        runCatching { a.startActivityForResult(a.getSystemService(RoleManager::class.java).createRequestRoleIntent(role), code) }.onFailure { list(a) }
    }

    fun list(a: Activity) {
        Toast.makeText(a, "Choose your phone and SMS apps here", Toast.LENGTH_LONG).show()
        runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    /** After the box closes. Android stops showing it once it has been turned down twice, and then answers "no" at once. */
    fun answered(a: Activity, role: String) {
        refused = !holds(a, role)
        if (refused) { if (SystemClock.elapsedRealtime() - askedAt < 900) list(a); return }
        sync(a)
        if (Build.VERSION.SDK_INT >= 33 && !a.has(Manifest.permission.POST_NOTIFICATIONS)) a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 90)
    }

    /** The first time Tessera takes a job over, its tile takes the old app's place on Start. */
    fun sync(c: Context) {
        if (!BuildConfig.FULL || !AppRepo.loaded) return
        for ((role, held) in listOf(Role.PHONE to phone(c), Role.MESSAGES to texts(c))) {
            val done = role.name in Prefs.adopted
            if (held && !done && AppRepo.adopt(role)) Prefs.adopted += role.name
            if (!held && done) Prefs.adopted -= role.name
        }
        for (link in listOf("CallLinks", "TelLinks")) runCatching {
            val name = ComponentName(c, "app.tessera.launcher.$link")
            val want = if (phone(c)) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (c.packageManager.getComponentEnabledSetting(name) != want) c.packageManager.setComponentEnabledSetting(name, want, PackageManager.DONT_KILL_APP)
        }
        Texts.start(c); History.start(c)
    }
}
