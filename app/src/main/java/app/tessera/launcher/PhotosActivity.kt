package app.tessera.launcher

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

/** A folder of pictures, with its newest as the cover. */
class Album(val id: Long, val name: String, val cover: Uri, var count: Int)

/** Finds pictures through Android's media store and loads small copies of them. Nothing is copied to disk. */
object Photos {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbs = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<Uri, Bitmap>(32 * 1024) { override fun sizeOf(k: Uri, v: Bitmap) = v.byteCount / 1024 }
    private val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    /** Where Android's cameras save what they take, on the phone or on a memory card. */
    private const val CAMERA = "DCIM/Camera/"

    /** Newest first. [camera] keeps to pictures taken with the camera: no screenshots, downloads or other apps' pictures. */
    fun query(c: Context, favourites: Boolean = false, album: Long? = null, limit: Int = Int.MAX_VALUE, camera: Boolean = false): List<Uri> {
        val where = listOfNotNull(if (favourites) "${MediaStore.MediaColumns.IS_FAVORITE}=1" else null, album?.let { "${MediaStore.Images.Media.BUCKET_ID}=$it" }, if (camera) "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE '$CAMERA%'" else null)
        val out = ArrayList<Uri>()
        c.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID), where.joinToString(" AND ").ifEmpty { null }, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use {
            while (it.moveToNext() && out.size < limit) out += ContentUris.withAppendedId(base, it.getLong(0))
        }
        return out
    }

    fun albums(c: Context): List<Album> {
        val out = LinkedHashMap<Long, Album>()
        c.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME), null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use {
            while (it.moveToNext()) out.getOrPut(it.getLong(1)) { Album(it.getLong(1), it.getString(2) ?: "other", ContentUris.withAppendedId(base, it.getLong(0)), 0) }.count++
        }
        return out.values.toList()
    }

    fun <T> async(work: () -> T, done: (T?) -> Unit) = worker.execute { val r = runCatching(work).getOrNull(); main.post { done(r) } }

    fun into(v: ImageView, uri: Uri, size: Int) {
        v.tag = uri
        cache[uri]?.let { v.setImageBitmap(it); return }
        v.setImageDrawable(null)
        val c = v.context.applicationContext
        thumbs.execute {
            if (v.tag != uri) return@execute // scrolled away already
            val b = runCatching { c.contentResolver.loadThumbnail(uri, Size(size, size), null) }.getOrNull() ?: return@execute
            cache.put(uri, b)
            main.post { if (v.tag == uri) { v.alpha = 0f; v.setImageBitmap(b); v.animate().alpha(1f).setDuration(120).start() } }
        }
    }
}

/** Your pictures: everything, by album, and the ones you've marked as favourites. */
class PhotosActivity : PivotActivity() {
    override val over = "TESSERA"
    private var all: List<Uri>? = null
    private var favourites: List<Uri> = emptyList()
    private var albums: List<Album> = emptyList()
    private val lists = ArrayList<RecyclerView>()
    private val album get() = if (intent.hasExtra("album")) intent.getLongExtra("album", 0) else null

    override fun onCreate(state: Bundle?) { super.onCreate(state); rebuild() }
    override fun onStart() { super.onStart(); load() }
    override fun onInsets(bottom: Int) = lists.forEach { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, bottom + px(16)) }

    private fun load() {
        if (!Live.canReadPhotos(this)) return
        val c = applicationContext; val a = album
        Photos.async({ Triple(Photos.query(c, album = a), if (a == null) Photos.query(c, favourites = true) else emptyList(), if (a == null) Photos.albums(c) else emptyList()) }) { r ->
            if (isDestroyed) return@async
            val changed = r?.first != all || r?.second != favourites
            all = r?.first.orEmpty(); favourites = r?.second.orEmpty(); albums = r?.third.orEmpty()
            if (changed) rebuild()
        }
    }

    override fun pages(): List<Pair<String, View>> {
        lists.clear()
        if (!Live.canReadPhotos(this)) return listOf("photos" to notice("Allow photos to browse them here and show them on your photos tile. They stay on this phone.", "allow photos") {
            requestPermissions(Live.photoPermissions(), 1)
        })
        val pics = all ?: return listOf("photos" to notice("Loading\u2026"))
        album?.let { return listOf(intent.getStringExtra("name").orEmpty().lowercase() to grid(pics)) }
        return listOf(
            "all" to if (pics.isEmpty()) notice("There are no photos on this phone yet.") else grid(pics),
            "albums" to if (albums.isEmpty()) notice("No albums yet.") else albumGrid(),
            "favourites" to if (favourites.isEmpty()) notice("Photos you mark as favourites in your gallery appear here.") else grid(favourites),
        )
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)
    private fun recycler(span: Int) = RecyclerView(this).apply {
        layoutManager = GridLayoutManager(context, span); clipToPadding = false; setHasFixedSize(true)
        setPadding(px(16), px(6), px(12), bottomInset + px(16)); lists += this
    }

    private fun square() = @SuppressLint("ViewConstructor") object : ImageView(this) {
        init { scaleType = ScaleType.CENTER_CROP; setBackgroundColor(skin.faint) }
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
    }

    private fun grid(pics: List<Uri>): View = recycler(4).apply {
        adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = pics.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(FrameLayout(context).apply { setPadding(0, 0, px(4), px(4)); addView(square()); dips(); layoutParams = RecyclerView.LayoutParams(-1, -2) })
            override fun onBindViewHolder(h: Holder, i: Int) = (h.itemView as ViewGroup).run {
                Photos.into(getChildAt(0) as ImageView, pics[i], 320); contentDescription = "Photo ${i + 1}"
                setOnClickListener { runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(pics[i], "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
            }
        }
    }

    private fun albumGrid(): View = recycler(2).apply {
        adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = albums.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, 0, px(8), px(14)); dips(); layoutParams = RecyclerView.LayoutParams(-1, -2)
                addView(square())
                addView(TextView(context).apply { textSize = 18f; typeface = LIGHT; setTextColor(skin.fg); isSingleLine = true; setPadding(0, px(5), 0, 0) })
                addView(TextView(context).apply { textSize = 13f; typeface = PLAIN; setTextColor(skin.dim) })
            })
            override fun onBindViewHolder(h: Holder, i: Int) = (h.itemView as ViewGroup).run {
                val a = albums[i]
                Photos.into(getChildAt(0) as ImageView, a.cover, 640)
                (getChildAt(1) as TextView).text = a.name.lowercase(); (getChildAt(2) as TextView).text = if (a.count == 1) "1 photo" else "${a.count} photos"
                setOnClickListener { startActivity(Intent(context, PhotosActivity::class.java).putExtra("album", a.id).putExtra("name", a.name)) }
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (Live.canReadPhotos(this)) { Prefs.livePhotos = true; load() }
    }
}
