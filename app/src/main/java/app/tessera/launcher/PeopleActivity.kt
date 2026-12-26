package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Everyone in your contacts, with favourites on their own page. */
class PeopleActivity : PivotActivity() {
    override val over = "TESSERA"
    private val lists = ArrayList<RecyclerView>()
    private val onPeople: () -> Unit = { rebuild() }

    override fun onCreate(state: Bundle?) { super.onCreate(state); rebuild(); People.listeners += onPeople; People.load(this) }
    override fun onDestroy() { People.listeners -= onPeople; super.onDestroy() }
    override fun onInsets(bottom: Int) = lists.forEach { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, bottom + px(16)) }

    override fun pages(): List<Pair<String, View>> {
        lists.clear()
        if (!People.allowed(this)) return listOf("people" to notice("Allow contacts to see everyone here and to pin people to Start. Tessera only reads them on this phone.", "allow contacts") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1)
        })
        if (!People.loaded) return listOf("people" to notice("Loading\u2026"))
        val fav = People.favourites
        return listOf(
            "all" to if (People.all.isEmpty()) notice("There are no contacts on this phone yet.") else list(),
            "favourites" to if (fav.isEmpty()) notice("Star someone in your phone's contacts app and they'll appear here.") else grid(fav),
        )
    }

    private fun show(p: Person) = startActivity(Intent(this, PersonActivity::class.java).putExtra("key", p.key))

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private fun list(): View = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(context); clipToPadding = false; setPadding(0, 0, 0, bottomInset + px(16)); lists += this
        val rows = People.all
        adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = rows.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), px(5), px(16), px(5)); dips()
                addView(FaceView(context), LinearLayout.LayoutParams(px(50), px(50)))
                addView(TextView(context).apply { textSize = 23f; typeface = LIGHT; setTextColor(skin.fg); isSingleLine = true; setPadding(px(14), 0, 0, 0); ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            })
            override fun onBindViewHolder(h: Holder, i: Int) = (h.itemView as ViewGroup).run {
                (getChildAt(0) as FaceView).bind(rows[i]); (getChildAt(1) as TextView).text = rows[i].name
                setOnClickListener { show(rows[i]) }
            }
        }
    }

    private fun grid(people: List<Person>): View = RecyclerView(this).apply {
        layoutManager = GridLayoutManager(context, 3); clipToPadding = false; setPadding(px(16), px(6), px(8), bottomInset + px(16)); lists += this
        adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = people.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(FrameLayout(context).apply {
                setPadding(0, 0, px(8), px(8)); addView(FaceView(context, square = true, showName = true)); dips(); layoutParams = RecyclerView.LayoutParams(-1, -2)
            })
            override fun onBindViewHolder(h: Holder, i: Int) = (h.itemView as ViewGroup).run {
                (getChildAt(0) as FaceView).bind(people[i]); contentDescription = people[i].name; setOnClickListener { show(people[i]) }
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (People.allowed(this)) People.load(this)
        else if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
            Toast.makeText(this, "Allow Contacts under Permissions", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }
}

/** One person: call, text, open their card, or pin them to Start. */
class PersonActivity : PageActivity() {
    private var numbers: List<Pair<String, String>> = emptyList()
    private val key get() = intent.getStringExtra("key").orEmpty()
    private val onPeople: () -> Unit = { fetch() }

    override fun onCreate(state: Bundle?) { super.onCreate(state); People.listeners += onPeople; if (People.loaded) fetch() else People.load(this) }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); intent = i; numbers = emptyList(); fetch() }
    override fun onStart() { super.onStart(); render() }
    override fun onDestroy() { People.listeners -= onPeople; super.onDestroy() }

    private fun fetch() { People[key]?.let { p -> People.numbers(this, p) { numbers = it; if (!isDestroyed) render() } } ?: render() }

    @SuppressLint("SetTextI18n")
    override fun build() {
        val p = People[key]
        val pinned = Prefs.tiles.orEmpty().let { Grid.holds(it, key) }
        if (p == null) {
            heading("PEOPLE", if (People.loaded) "not found" else "\u2026")
            if (People.loaded) text("This contact is no longer on your phone.", 20f, skin.dim, 16)
        } else {
            heading("PEOPLE", p.name)
            body.addView(FaceView(this).apply { bind(p) }, LinearLayout.LayoutParams(px(170), px(170)).apply { topMargin = px(18); bottomMargin = px(14) })
            for ((n, kind) in numbers) {
                action("call $kind".trim(), n) { if (Defaults.phone(this)) Sims.call(this, skin, n) else People.dial(this, n) }
                action("text $kind".trim(), n) { People.text(this, n) }
            }
            if (People.loaded && numbers.isEmpty()) text("No phone number saved.", 18f, skin.dim, 6)
            action("contact card", "edit, email and other details") { People.card(this, p) }
        }
        if (p != null || pinned) button(if (pinned) "unpin from start" else "pin to start") {
            val now = Prefs.tiles.orEmpty()
            Prefs.tiles = if (pinned) Grid.without(now, key, Prefs.cols) else Grid.add(now, key, TileSize.MEDIUM, Prefs.cols, p!!.name)
            Prefs.touch()
            Toast.makeText(this, if (pinned) "Unpinned" else "${p!!.name} is on Start", Toast.LENGTH_SHORT).show()
            render()
        }
    }
}
