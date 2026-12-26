package app.tessera.launcher

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.PhoneLookup
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.absoluteValue

/** Prefix of a pinned contact's tile key; the rest is Android's stable lookup key. */
const val PERSON = "person:"

class Person(val lookup: String, val id: Long, val name: String, val starred: Boolean, val photo: String?) {
    val key = PERSON + lookup
    val uri: Uri get() = Contacts.getLookupUri(id, lookup)
    val initials = name.split(' ').filter { it.isNotBlank() }.let { w -> listOfNotNull(w.firstOrNull(), w.drop(1).lastOrNull()) }
        .joinToString("") { it.take(1) }.uppercase()

    /** A steady colour per person, from Tessera's palette, for people without a photo. */
    val color get() = ACCENTS[(lookup.hashCode().absoluteValue) % ACCENTS.size].color
}

/** One phone number of one person. */
class Line(val person: Person, val number: String, val kind: String)

/** Reads contacts on the phone. Nothing here is stored or sent. */
object People {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val faces = ConcurrentHashMap<String, Bitmap>()

    var all: List<Person> = emptyList()
        private set
    private var byKey: Map<String, Person> = emptyMap()
    var loaded = false
        private set
    /** Every number, for the dialler and messages. Only the full build has those. */
    var lines: List<Line> = emptyList()
        private set
    private var byNumber: Map<String, Line> = emptyMap()
    val listeners = LinkedHashSet<() -> Unit>()

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    operator fun get(key: String) = byKey[key]
    val favourites get() = all.filter { it.starred }

    fun load(context: Context) {
        val c = context.applicationContext
        country = runCatching { c.getSystemService(android.telephony.TelephonyManager::class.java).run { networkCountryIso.ifBlank { simCountryIso } } }.getOrNull().orEmpty().ifBlank { java.util.Locale.getDefault().country }.uppercase()
        if (!allowed(c)) { if (loaded) publish(emptyList(), emptyList(), false); return }
        worker.execute {
            val list = Trouble.guard("contacts", emptyList<Person>()) {
                val out = ArrayList<Person>()
                c.contentResolver.query(
                    Contacts.CONTENT_URI,
                    arrayOf(Contacts.LOOKUP_KEY, Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED, Contacts.PHOTO_THUMBNAIL_URI),
                    "${Contacts.IN_VISIBLE_GROUP}=1", null, "${Contacts.SORT_KEY_PRIMARY} ASC",
                )?.use {
                    while (it.moveToNext()) {
                        val name = it.getString(2) ?: continue
                        out += Person(it.getString(0) ?: continue, it.getLong(1), name, it.getInt(3) == 1, it.getString(4))
                    }
                }
                out
            }
            val numbers = if (BuildConfig.FULL) Trouble.guard("phone numbers", emptyList<Line>()) { lines(c, list) } else emptyList()
            main.post { publish(list, numbers, true) }
        }
    }

    private fun lines(c: Context, list: List<Person>): List<Line> {
        val who = list.associateBy { it.lookup }
        val out = LinkedHashMap<String, Line>()
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.LOOKUP_KEY, Phone.NUMBER, Phone.TYPE, Phone.LABEL), null, null, "${Phone.SORT_KEY_PRIMARY} ASC, ${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC")?.use {
            while (it.moveToNext()) {
                val p = who[it.getString(0) ?: continue] ?: continue
                val n = it.getString(1) ?: continue
                out.putIfAbsent(p.key + Num.key(n), Line(p, n, kind(c, it.getInt(2), it.getString(3))))
            }
        }
        return out.values.toList()
    }

    /** "mobile", "work"; nothing for a label Android would only call "custom". */
    private fun kind(c: Context, type: Int, label: String?) =
        if (type == Phone.TYPE_CUSTOM && label.orEmpty().trim().lowercase() in setOf("", "custom")) ""
        else Phone.getTypeLabel(c.resources, type, label).toString().lowercase()

    /** Whose number this is, if it's anyone's. */
    fun who(number: String): Line? = Num.key(number).takeIf { it.isNotEmpty() }?.let(byNumber::get)

    /** The same, straight from Android, for when a text arrives before contacts have loaded. Not for the main thread. */
    fun find(c: Context, number: String): Person? = who(number)?.person ?: if (!allowed(c) || !Num.canReply(number)) null else runCatching {
        c.contentResolver.query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(PhoneLookup.LOOKUP_KEY, PhoneLookup.CONTACT_ID, PhoneLookup.DISPLAY_NAME, PhoneLookup.STARRED, PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)?.use {
            if (it.moveToFirst()) Person(it.getString(0), it.getLong(1), it.getString(2) ?: number, it.getInt(3) == 1, it.getString(4)) else null
        }
    }.getOrNull()

    /** A number spaced the way it's written where the phone is. */
    fun pretty(number: String): String =
        if (!Num.canReply(number)) number else runCatching { android.telephony.PhoneNumberUtils.formatNumber(number, country) }.getOrNull() ?: number
    private var country = "US"

    private fun publish(list: List<Person>, numbers: List<Line>, ok: Boolean) {
        all = list; byKey = list.associateBy { it.key }; loaded = ok
        lines = numbers; byNumber = HashMap<String, Line>().apply { for (l in numbers) putIfAbsent(Num.key(l.number), l) }
        listeners.toList().forEach { it() }
    }

    fun face(p: Person) = faces[p.key]

    fun loadFace(context: Context, p: Person, done: () -> Unit) {
        if (p.photo == null) return
        if (faces.containsKey(p.key)) { done(); return }
        val c = context.applicationContext
        worker.execute {
            val b = runCatching {
                (Contacts.openContactPhotoInputStream(c.contentResolver, ContentUris.withAppendedId(Contacts.CONTENT_URI, p.id), true)
                    ?: c.contentResolver.openInputStream(Uri.parse(p.photo)))?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute
            faces[p.key] = if (b.width > 480) Bitmap.createScaledBitmap(b, 480, 480 * b.height / b.width, true) else b
            main.post(done)
        }
    }

    fun forgetFaces() = faces.clear()

    /** Phone numbers with their kind ("mobile", "work"), without repeats. */
    fun numbers(context: Context, p: Person, done: (List<Pair<String, String>>) -> Unit) {
        val c = context.applicationContext
        worker.execute {
            val out = LinkedHashMap<String, Pair<String, String>>()
            runCatching {
                c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.NORMALIZED_NUMBER), "${Phone.LOOKUP_KEY}=?", arrayOf(p.lookup), null)?.use {
                    while (it.moveToNext()) {
                        val n = it.getString(0) ?: continue
                        out.putIfAbsent(it.getString(3) ?: n.filter(Char::isDigit), n to kind(c, it.getInt(1), it.getString(2)))
                    }
                }
            }
            main.post { done(out.values.toList()) }
        }
    }

    /** Opens the dialler with the number filled in; the call itself is always the owner's tap. */
    fun dial(c: Context, number: String) = open(c, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    /** Opens a conversation, in Tessera if it is the SMS app and in whichever app is otherwise. */
    fun text(c: Context, number: String) = open(c, if (Defaults.texts(c)) Intent(c, ChatActivity::class.java).putExtra("number", number) else Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))
    fun card(c: Context, p: Person) = open(c, Intent(Intent.ACTION_VIEW, p.uri))

    private fun open(c: Context, i: Intent) { runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}
