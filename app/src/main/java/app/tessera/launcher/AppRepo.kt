package app.tessera.launcher

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.View
import android.widget.Toast
import java.text.Collator
import java.text.Normalizer
import java.util.concurrent.Executors

/** What an app is for. Drives the glyph, the default layout and which live content a tile shows. */
enum class Role(val glyph: Int, val preferGlyph: Boolean) {
    PHONE(R.drawable.g_phone, true),
    MESSAGES(R.drawable.g_messages, true),
    PEOPLE(R.drawable.g_people, true),
    CAMERA(R.drawable.g_camera, true),
    PHOTOS(R.drawable.g_photos, true),
    CALENDAR(R.drawable.g_calendar, true),
    CLOCK(R.drawable.g_clock, true),
    CALCULATOR(R.drawable.g_calculator, true),
    SETTINGS(R.drawable.g_settings, true),
    FILES(R.drawable.g_files, true),
    MAIL(R.drawable.g_mail, false),
    BROWSER(R.drawable.g_browser, false),
    MAPS(R.drawable.g_maps, false),
    MUSIC(R.drawable.g_music, false),
    STORE(R.drawable.g_store, false),
    WEATHER(R.drawable.g_w_partly, true),
}

/** One launchable app. [serial] is the profile it belongs to, so a cloned app counts as its own entry. [key] names it in layouts and backups. */
class AppEntry(val info: LauncherActivityInfo, val serial: Long, val label: String, val role: Role?, twin: Boolean = false) {
    /** Its name in the app list, where Tessera's Phone may sit right beside the phone's own. */
    val listed = if (twin) "$label (Tessera)" else label
    val component: ComponentName = info.componentName
    val user: UserHandle = info.user
    val pkg: String = component.packageName
    val key = "${component.flattenToString()}#$serial"
    /** One of Tessera's own pages, and not a copy of it in a cloned or work profile. */
    val ours = pkg == BuildConfig.APPLICATION_ID && user == Process.myUserHandle()

    val section: Char = run {
        val c = Normalizer.normalize(label.trim().take(1), Normalizer.Form.NFD).firstOrNull()?.lowercaseChar() ?: '#'
        when {
            c in 'a'..'z' -> c
            c.isLetter() -> OTHER
            else -> '#'
        }
    }

    companion object { const val OTHER = '\u2026' }
}

/** Every app on the phone, in every profile. Kept current by Android's own callbacks; [listeners] hear about each change on the main thread. */
object AppRepo {
    private lateinit var ctx: Context
    private lateinit var launcher: LauncherApps
    private lateinit var users: UserManager
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    var apps: List<AppEntry> = emptyList()
        private set
    /** What the app list shows: everything except apps the owner has hidden. */
    val visible get() = Prefs.hidden.let { h -> if (h.isEmpty()) apps else apps.filter { it.key !in h } }
    private var byKey: Map<String, AppEntry> = emptyMap()
    var loaded = false
        private set
    val listeners = LinkedHashSet<() -> Unit>()

    operator fun get(key: String) = byKey[key]

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        launcher = ctx.getSystemService(LauncherApps::class.java)
        users = ctx.getSystemService(UserManager::class.java)
        Trouble.guard("app watcher", Unit) { launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) { IconStore.forget(p); reload() }
            override fun onPackageAdded(p: String, u: UserHandle) = reload()
            override fun onPackageChanged(p: String, u: UserHandle) { IconStore.forget(p); reload() }
            override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = reload()
            override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = Unit
        }, main) }
        reload()
    }

    fun reload() {
        worker.execute {
            // One odd profile or package must never cost the owner their whole home screen.
            val roles = Trouble.guard("app roles", emptyMap()) { resolveRoles() }
            val order = Collator.getInstance()
            val profiles = Trouble.guard("profiles", listOf(Process.myUserHandle())) { launcher.profiles }
            val list = profiles.flatMap { user ->
                Trouble.guard("apps of $user", emptyList()) {
                    val serial = users.getSerialNumberForUser(user)
                    val kind = kindOf(user)
                    launcher.getActivityList(null, user).mapNotNull { info ->
                        runCatching {
                            val c = info.componentName
                            val label = info.label?.toString().orEmpty().ifBlank { c.packageName }.let { if (kind == null) it else "$it ($kind)" }
                            AppEntry(info, serial, label, roles[c.flattenToString()] ?: roles[c.packageName])
                        }.getOrNull()
                    }
                }
            }.distinctBy { it.key }.let { all ->
                val names = all.filter { it.pkg != ctx.packageName }.map { it.label.lowercase() }.toSet()
                all.map { if (it.pkg == ctx.packageName && it.label.lowercase() in names) AppEntry(it.info, it.serial, it.label, it.role, twin = true) else it }
            }.sortedWith { a, b ->
                val s = rank(a.section).compareTo(rank(b.section))
                if (s != 0) s else order.compare(a.label, b.label)
            }
            main.post {
                apps = list
                byKey = list.associateBy { it.key }
                loaded = true
                listeners.toList().forEach { it() }
            }
        }
    }

    /** Apps from a second profile look the same as the first, so their names say which they are. Null for the owner's own. */
    private fun kindOf(user: UserHandle): String? {
        if (user == Process.myUserHandle()) return null
        val type = if (Build.VERSION.SDK_INT >= 35) runCatching { launcher.getLauncherUserInfo(user)?.userType }.getOrNull().orEmpty() else ""
        return when {
            type.endsWith("CLONE") -> "clone"
            type.endsWith("MANAGED") -> "work"
            type.endsWith("PRIVATE") -> "private"
            else -> "2nd"
        }
    }

    private fun rank(c: Char) = when (c) { '#' -> 0; AppEntry.OTHER -> 99; else -> 1 + (c - 'a') }

    /** Maps both exact components and package names to a role; earlier roles win. */
    private fun resolveRoles(): Map<String, Role> {
        val pm = ctx.packageManager
        val out = HashMap<String, Role>()
        fun category(c: String) = Intent(Intent.ACTION_MAIN).addCategory(c)
        fun own(role: Role, page: Class<*>) { out[ComponentName(ctx, page).flattenToString()] = role }
        own(Role.WEATHER, WeatherActivity::class.java); own(Role.PEOPLE, PeopleActivity::class.java); own(Role.PHOTOS, PhotosActivity::class.java)
        if (BuildConfig.FULL) { own(Role.PHONE, PhoneActivity::class.java); own(Role.MESSAGES, MessagesActivity::class.java) }
        out[ComponentName(ctx, SettingsActivity::class.java).flattenToString()] = Role.SETTINGS
        fun claim(role: Role, intent: Intent, builtIn: Boolean = false) = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList()).filter {
            !builtIn || it.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        }.forEach {
            out.putIfAbsent(ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString(), role)
            out.putIfAbsent(it.activityInfo.packageName, role)
        }
        runCatching { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()?.takeIf { it != ctx.packageName }?.let { out[it] = Role.PHONE }
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()?.takeIf { it != ctx.packageName }?.let { out[it] = Role.MESSAGES }
        // Social apps answer these three as well (Snapchat takes photos, Truecaller dials) and should keep their own icons.
        claim(Role.PHONE, Intent(Intent.ACTION_DIAL), builtIn = true)
        claim(Role.MESSAGES, category(Intent.CATEGORY_APP_MESSAGING), builtIn = true)
        claim(Role.PEOPLE, category(Intent.CATEGORY_APP_CONTACTS))
        claim(Role.CAMERA, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), builtIn = true)
        claim(Role.PHOTOS, category(Intent.CATEGORY_APP_GALLERY))
        claim(Role.CALENDAR, category(Intent.CATEGORY_APP_CALENDAR))
        claim(Role.CLOCK, Intent(AlarmClock.ACTION_SHOW_ALARMS))
        claim(Role.CALCULATOR, category(Intent.CATEGORY_APP_CALCULATOR))
        claim(Role.SETTINGS, Intent(Settings.ACTION_SETTINGS))
        claim(Role.FILES, category(Intent.CATEGORY_APP_FILES))
        claim(Role.MAIL, category(Intent.CATEGORY_APP_EMAIL))
        claim(Role.BROWSER, category(Intent.CATEGORY_APP_BROWSER))
        claim(Role.MAPS, category(Intent.CATEGORY_APP_MAPS))
        claim(Role.MUSIC, category(Intent.CATEGORY_APP_MUSIC))
        claim(Role.STORE, category(Intent.CATEGORY_APP_MARKET))
        return out
    }

    /** First-run Start screen, built from whatever is actually installed. */
    fun starterTiles(cols: Int): List<Tile> {
        val taken = LinkedHashMap<String, TileSize>()
        fun role(r: Role, s: TileSize) {
            val fit = apps.filter { it.role == r && it.key !in taken }
            // Tessera's own people and photos pages have the richer tiles; everything else is the phone's app.
            (fit.firstOrNull { (it.pkg == ctx.packageName) == (r in OWN || (r == Role.PHONE && Defaults.phone(ctx)) || (r == Role.MESSAGES && Defaults.texts(ctx))) } ?: fit.firstOrNull())?.let { taken[it.key] = s }
        }
        fun pkg(p: String, s: TileSize) {
            apps.firstOrNull { it.pkg == p && it.key !in taken }?.let { taken[it.key] = s }
        }
        role(Role.CLOCK, TileSize.WIDE)
        role(Role.MESSAGES, TileSize.MEDIUM)
        role(Role.PHONE, TileSize.SMALL)
        role(Role.CAMERA, TileSize.SMALL)
        role(Role.MAIL, TileSize.SMALL)
        role(Role.BROWSER, TileSize.SMALL)
        role(Role.PHOTOS, TileSize.WIDE)
        role(Role.CALENDAR, TileSize.MEDIUM)
        role(Role.WEATHER, TileSize.MEDIUM)
        pkg("com.whatsapp", TileSize.MEDIUM)
        role(Role.PEOPLE, TileSize.MEDIUM)
        role(Role.STORE, TileSize.SMALL)
        role(Role.SETTINGS, TileSize.SMALL)
        role(Role.CALCULATOR, TileSize.SMALL)
        role(Role.FILES, TileSize.SMALL)
        role(Role.MUSIC, TileSize.MEDIUM)
        role(Role.MAPS, TileSize.MEDIUM)
        listOf("com.google.android.youtube", "com.instagram.android", "com.spotify.music", "com.twitter.android")
            .forEach { pkg(it, TileSize.MEDIUM) }
        apps.firstOrNull { it.component.className == SettingsActivity::class.java.name }?.let { taken.putIfAbsent(it.key, TileSize.MEDIUM) }
        return Grid.pack(taken.map { it.key to it.value }, cols)
    }

    private val OWN = setOf(Role.WEATHER, Role.PEOPLE, Role.PHOTOS)

    /** Puts Tessera's page for [role] where the phone's own app was on Start, or adds it. Returns false if there is no Start yet. */
    fun adopt(role: Role): Boolean {
        val mine = apps.firstOrNull { it.role == role && it.ours } ?: return false
        val t = Prefs.tiles ?: return false
        if (Grid.holds(t, mine.key)) return true
        val old = Grid.apps(t).firstOrNull { x -> this[x.key]?.let { it.role == role && it.user == Process.myUserHandle() } == true }
        Prefs.tiles = if (old != null) Grid.swap(t, old.key, mine.key) else Grid.add(t, mine.key, TileSize.MEDIUM, Prefs.cols)
        Prefs.touch()
        return true
    }

    /** Puts one of Tessera's own live pages on Start, unless it is already there. */
    fun pin(role: Role, size: TileSize = TileSize.MEDIUM) {
        val app = apps.firstOrNull { it.role == role && it.pkg == ctx.packageName } ?: return
        val t = Prefs.tiles ?: return
        if (Grid.holds(t, app.key)) return
        Prefs.tiles = Grid.add(t, app.key, size, Prefs.cols)
        Prefs.touch()
    }

    /** Restarts the app watcher's view of things after a backup is restored. */
    fun announce() = main.post { listeners.toList().forEach { it() } }

    /** Returns false if the system refused to open it. */
    fun launch(app: AppEntry, from: View): Boolean {
        val at = IntArray(2).also(from::getLocationOnScreen)
        val rect = Rect(at[0], at[1], at[0] + from.width, at[1] + from.height)
        val opts = ActivityOptions.makeCustomAnimation(from.context, R.anim.app_in, R.anim.hold).toBundle()
        return runCatching { launcher.startMainActivity(app.component, app.user, rect, opts) }
            .onFailure { Toast.makeText(ctx, "Can't open ${app.label}", Toast.LENGTH_SHORT).show() }.isSuccess
    }

    fun openInfo(app: AppEntry) {
        runCatching { launcher.startAppDetailsActivity(app.component, app.user, null, null) }
    }

    fun uninstall(host: Context, app: AppEntry) {
        runCatching {
            host.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)).putExtra(Intent.EXTRA_USER, app.user)
            )
        }
    }

    /** Long-press shortcuts published by the app; only the default home app may read them. */
    fun shortcuts(app: AppEntry) = runCatching {
        if (!launcher.hasShortcutHostPermission()) return@runCatching emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(app.pkg).setActivity(app.component).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
        )
        launcher.getShortcuts(q, app.user).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }.take(4)
    }.getOrDefault(emptyList())

    fun startShortcut(s: android.content.pm.ShortcutInfo) {
        runCatching { launcher.startShortcut(s, null, null) }
    }
}
