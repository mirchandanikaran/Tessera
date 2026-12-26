package app.tessera.launcher

import android.Manifest
import android.app.Notification
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.provider.CalendarContract
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Size
import java.util.concurrent.Executors

/** Unread count and the latest line for one app's tile. */
class Note(val count: Int, val title: String, val text: String)
/** What an app is playing, for its tile. */
class NowPlaying(val title: String, val artist: String, val art: Bitmap?)
/** What is playing right now, with its buttons, for the lock screen and the shade. */
class Track(val title: String, val artist: String, val playing: Boolean, val controls: MediaController.TransportControls)
/** The next calendar event. */
class Event(val title: String, val place: String, val begin: Long, val allDay: Boolean)

/** Everything the tiles can show. Lives in memory only and is never written to disk. */
object Live {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    var notes: Map<String, Note> = emptyMap()
    /** Unread texts and missed calls, for Tessera's own two tiles. */
    private var own: Map<Role, Note> = emptyMap()
    fun setOwn(r: Role, n: Note?) { own = if (n == null) own - r else own + (r to n); changed() }

    /** What's new in an app. Tessera's pages share one package, so its notices are told apart by page. */
    fun noteFor(a: AppEntry): Note? = if (a.ours) a.role?.let(own::get) else notes[noteKey(a.pkg, a.serial)]
    var playing: Map<String, NowPlaying> = emptyMap()
    var track: Track? = null
    var event: Event? = null
    var photos: List<Bitmap> = emptyList()
    /** Everything in the notification shade, in Android's own order. */
    var alerts: List<Alert> = emptyList()
    val listeners = LinkedHashSet<() -> Unit>()

    fun noteKey(pkg: String, serial: Long) = "$pkg#$serial"

    fun changed() { main.post { listeners.toList().forEach { it() } } }

    fun canReadCalendar(c: Context) = granted(c, Manifest.permission.READ_CALENDAR)

    fun photoPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun canReadPhotos(c: Context) = photoPermissions().any { granted(c, it) }

    private fun granted(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun refresh(context: Context) {
        val c = context.applicationContext
        Weather.refresh()
        worker.execute {
            event = if (Prefs.liveCalendar && canReadCalendar(c)) runCatching { nextEvent(c) }.getOrNull() else null
            photos = if (Prefs.livePhotos && canReadPhotos(c)) runCatching { recentPhotos(c) }.getOrDefault(emptyList()) else emptyList()
            changed()
        }
    }

    private fun nextEvent(c: Context): Event? {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, now); ContentUris.appendId(it, now + 36 * 3600_000L); it.build()
        }
        val cols = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY,
        )
        c.contentResolver.query(uri, cols, "${CalendarContract.Instances.VISIBLE}=1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use {
            if (it.moveToFirst()) return Event(it.getString(0).orEmpty().ifBlank { "(no title)" }, it.getString(1).orEmpty(), it.getLong(2), it.getInt(3) == 1)
        }
        return null
    }

    /** For the photos tile. Always from the camera folder, whichever way the favourites setting is. */
    private fun recentPhotos(c: Context): List<Bitmap> {
        val pick = (if (Prefs.photoFavourites) Photos.query(c, favourites = true, limit = 8, camera = true) else emptyList()).ifEmpty { Photos.query(c, limit = 6, camera = true) }
        return pick.mapNotNull { runCatching { c.contentResolver.loadThumbnail(it, Size(1000, 1000), null) }.getOrNull() }
    }
}

/** Android's link to notifications and to what is playing. Declared only in the full build; what it reads goes to [Live] and nowhere else. */
class NotifService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var sessions: MediaSessionManager? = null
    private val watched = ArrayList<Pair<MediaController, MediaController.Callback>>()
    private val onSessions = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }
    private val scan = Runnable { scan() }

    override fun onListenerConnected() {
        live = this
        scan()
        sessions = getSystemService(MediaSessionManager::class.java)
        val me = ComponentName(this, NotifService::class.java)
        runCatching {
            sessions?.addOnActiveSessionsChangedListener(onSessions, me, main)
            watch(sessions?.getActiveSessions(me).orEmpty())
        }
    }

    override fun onListenerDisconnected() {
        live = null
        Live.alerts = emptyList()
        main.removeCallbacks(scan)
        sessions?.removeOnActiveSessionsChangedListener(onSessions)
        watch(emptyList())
        Live.notes = emptyMap()
        Live.playing = emptyMap()
        Live.track = null
        Live.changed()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = later()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = later()
    override fun onNotificationRankingUpdate(map: RankingMap?) = later()

    private fun later() { main.removeCallbacks(scan); main.postDelayed(scan, 250) }

    private fun scan() {
        Trouble.guard("notifications", Unit) { collect() }
    }

    private fun collect() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val users = getSystemService(UserManager::class.java)
        val rank = Ranking()
        Live.notes = active.filter { s ->
            val n = s.notification
            s.isClearable && n.flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
                !(currentRanking.getRanking(s.key, rank) && rank.importance <= android.app.NotificationManager.IMPORTANCE_MIN)
        }.groupBy { Live.noteKey(it.packageName, users.getSerialNumberForUser(it.user)) }.mapValues { (_, list) ->
            val x = list.maxBy { it.postTime }.notification.extras
            Note(
                list.size,
                x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty(),
            )
        }
        val parents = active.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.map { it.groupKey }.toSet()
        Live.alerts = active.filter { s ->
            val n = s.notification
            // A summary only repeats what its own notices say; players have their own row; the quietest ones Android tucks away too.
            !(n.flags and Notification.FLAG_GROUP_SUMMARY != 0 && s.groupKey in parents) && !n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) &&
                !(currentRanking.getRanking(s.key, rank) && rank.importance <= android.app.NotificationManager.IMPORTANCE_MIN)
        }.map { s -> alert(s, Live.noteKey(s.packageName, users.getSerialNumberForUser(s.user))) }
        Live.changed()
    }

    private fun alert(s: StatusBarNotification, group: String): Alert {
        val x = s.notification.extras
        fun word(k: String) = x.getCharSequence(k)?.toString()?.trim().orEmpty()
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n").orEmpty()
        @Suppress("DEPRECATION") val info = x.getParcelable<android.content.pm.ApplicationInfo>("android.appInfo")
        // Tessera's pages share one name with Android, so say which of them is speaking.
        val page = if (s.packageName != packageName) null else when (s.notification.category) { Notification.CATEGORY_MESSAGE -> "Messages"; Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL -> "Phone"; else -> null }
        val app = page ?: runCatching { packageManager.getApplicationLabel(info ?: packageManager.getApplicationInfo(s.packageName, 0)).toString() }.getOrDefault(s.packageName)
        val most = x.getInt(Notification.EXTRA_PROGRESS_MAX)
        return Alert(
            s.key, if (page != null) "$group $page" else group, app, word(Notification.EXTRA_TITLE), lines.ifEmpty { word(Notification.EXTRA_BIG_TEXT).ifEmpty { word(Notification.EXTRA_TEXT) } },
            if (x.getBoolean(Notification.EXTRA_SHOW_WHEN, true)) s.notification.`when` else 0, s.isClearable,
            if (most > 0 && !x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) (x.getInt(Notification.EXTRA_PROGRESS) / most.toFloat()).coerceIn(0f, 1f) else null, s.notification,
        )
    }

    companion object { var live: NotifService? = null; private set }

    private fun watch(list: List<MediaController>) {
        watched.forEach { (c, cb) -> c.unregisterCallback(cb) }
        watched.clear()
        for (c in list) {
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(m: MediaMetadata?) = media()
                override fun onPlaybackStateChanged(s: PlaybackState?) = media()
            }
            c.registerCallback(cb, main)
            watched += c to cb
        }
        media()
    }

    private fun media() {
        Live.playing = watched.map { it.first }.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }.mapNotNull { c ->
            val m = c.metadata ?: return@mapNotNull null
            val title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return@mapNotNull null
            c.packageName to NowPlaying(
                title, m.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
                m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART),
            )
        }.toMap()
        // The lock screen keeps its buttons while paused, so remember whichever player was last in use.
        val c = watched.map { it.first }.let { l -> l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED } }
        Live.track = c?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.let { t ->
            Track(t, c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(), c.playbackState?.state == PlaybackState.STATE_PLAYING, c.transportControls)
        }
        Live.changed()
    }
}
