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
    val listeners = LinkedHashSet<() -> Unit>()

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    operator fun get(key: String) = byKey[key]
    val favourites get() = all.filter { it.starred }

    fun load(context: Context) {
        val c = context.applicationContext
        if (!allowed(c)) { if (loaded) publish(emptyList(), false); return }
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
            main.post { publish(list, true) }
        }
    }

    private fun publish(list: List<Person>, ok: Boolean) {
        all = list; byKey = list.associateBy { it.key }; loaded = ok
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
                        out.putIfAbsent(it.getString(3) ?: n.filter(Char::isDigit), n to
                            if (it.getInt(1) == Phone.TYPE_CUSTOM && it.getString(2).orEmpty().trim().lowercase() in setOf("", "custom")) "" // Android would call this one "custom"
                            else Phone.getTypeLabel(c.resources, it.getInt(1), it.getString(2)).toString().lowercase())
                    }
                }
            }
            main.post { done(out.values.toList()) }
        }
    }

    /** Opens the dialler with the number filled in; the call itself is always the owner's tap. */
    fun dial(c: Context, number: String) = open(c, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    fun text(c: Context, number: String) = open(c, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))
    fun card(c: Context, p: Person) = open(c, Intent(Intent.ACTION_VIEW, p.uri))

    private fun open(c: Context, i: Intent) { runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}
