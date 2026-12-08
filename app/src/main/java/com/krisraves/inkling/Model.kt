package com.krisraves.inkling

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

const val CW = 1200f
const val CH = 1600f
val MEDIA = listOf("Painting", "Drawing", "Digital", "Sculpture", "Mixed media", "Photo", "Other")

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

data class Pt(val x: Float, val y: Float, val p: Float)
data class Stroke(
    val tool: String = "pen",
    val color: Int = 0,
    val size: Float = 5f,
    val pressure: Boolean = false,
    val pts: List<Pt> = emptyList(),
    val clear: Boolean = false,
    val opacity: Float = 1f,
)
data class CheckItem(val text: String, val done: Boolean)
data class Swatch(val color: Int, val label: String)
data class Memo(val id: String, val created: Long, val durMs: Long, val transcript: String)

class Idea(val id: String, val created: Long) {
    var title by mutableStateOf("")
    var medium by mutableStateOf("")
    var notes by mutableStateOf("")
    var paper by mutableStateOf("dark")
    var updated by mutableLongStateOf(created)
    var rev by mutableIntStateOf(0)
    var thumbRev by mutableIntStateOf(0)
    val checklist = mutableStateListOf<CheckItem>()
    val palette = mutableStateListOf<Swatch>()
    val strokes = mutableStateListOf<Stroke>()
    val memos = mutableStateListOf<Memo>()
    val photos = mutableStateListOf<String>()

    fun touch() {
        updated = System.currentTimeMillis(); rev++
    }

    fun hasSketch() = strokes.isNotEmpty() && !strokes.last().clear

    fun isEmpty() = title.isBlank() && notes.isBlank() && strokes.none { !it.clear } &&
        checklist.isEmpty() && palette.isEmpty() && memos.isEmpty() && photos.isEmpty()

    fun searchText(): String = buildString {
        append(title).append(' ').append(notes).append(' ').append(medium).append(' ')
        checklist.forEach { append(it.text).append(' ') }
        palette.forEach { append(it.label).append(' ') }
        memos.forEach { append(it.transcript).append(' ') }
    }.lowercase()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("created", created); put("updated", updated)
        put("title", title); put("medium", medium); put("notes", notes); put("paper", paper)
        put("checklist", JSONArray().also { a -> checklist.forEach { a.put(JSONObject().put("t", it.text).put("d", it.done)) } })
        put("palette", JSONArray().also { a -> palette.forEach { a.put(JSONObject().put("c", it.color).put("l", it.label)) } })
        put("memos", JSONArray().also { a ->
            memos.forEach { a.put(JSONObject().put("id", it.id).put("c", it.created).put("dur", it.durMs).put("t", it.transcript)) }
        })
        put("photos", JSONArray().also { a -> photos.forEach { a.put(it) } })
        put("strokes", JSONArray().also { a ->
            strokes.forEach { s ->
                val o = JSONObject()
                if (s.clear) o.put("clear", true) else {
                    o.put("tool", s.tool); o.put("c", s.color); o.put("s", s.size.toDouble()); o.put("pr", s.pressure); o.put("o", s.opacity.toDouble())
                    val p = JSONArray()
                    s.pts.forEach { pt -> p.put(r1(pt.x)); p.put(r1(pt.y)); p.put(r2(pt.p)) }
                    o.put("p", p)
                }
                a.put(o)
            }
        })
    }

    companion object {
        private fun r1(v: Float) = (v * 10).roundToInt() / 10.0
        private fun r2(v: Float) = (v * 100).roundToInt() / 100.0

        fun fromJson(o: JSONObject): Idea {
            val i = Idea(o.getString("id"), o.optLong("created", System.currentTimeMillis()))
            i.title = o.optString("title"); i.medium = o.optString("medium"); i.notes = o.optString("notes")
            i.paper = o.optString("paper", "dark").ifBlank { "dark" }
            i.updated = o.optLong("updated", i.created)
            o.optJSONArray("checklist")?.let { a ->
                for (k in 0 until a.length()) a.getJSONObject(k).let { i.checklist.add(CheckItem(it.optString("t"), it.optBoolean("d"))) }
            }
            o.optJSONArray("palette")?.let { a ->
                for (k in 0 until a.length()) a.getJSONObject(k).let { i.palette.add(Swatch(it.optInt("c"), it.optString("l"))) }
            }
            o.optJSONArray("memos")?.let { a ->
                for (k in 0 until a.length()) a.getJSONObject(k).let {
                    i.memos.add(Memo(it.getString("id"), it.optLong("c"), it.optLong("dur"), it.optString("t")))
                }
            }
            o.optJSONArray("photos")?.let { a -> for (k in 0 until a.length()) i.photos.add(a.getString(k)) }
            o.optJSONArray("strokes")?.let { a ->
                for (k in 0 until a.length()) {
                    val s = a.getJSONObject(k)
                    if (s.optBoolean("clear")) { i.strokes.add(Stroke(clear = true)); continue }
                    val p = s.optJSONArray("p") ?: JSONArray()
                    val pts = ArrayList<Pt>(p.length() / 3)
                    for (n in 0 until p.length() / 3) {
                        pts.add(Pt(p.getDouble(n * 3).toFloat(), p.getDouble(n * 3 + 1).toFloat(), p.getDouble(n * 3 + 2).toFloat()))
                    }
                    i.strokes.add(Stroke(s.optString("tool", "pen"), s.optInt("c"), s.optDouble("s", 5.0).toFloat(), s.optBoolean("pr"), pts, opacity = s.optDouble("o", 1.0).toFloat()))
                }
            }
            return i
        }
    }
}

/** Everything lives in the app's private folder on the phone. */
object Store {
    lateinit var root: File
    val ideas = mutableStateListOf<Idea>()
    private val io = Executors.newSingleThreadExecutor()
    private var ready = false

    private fun dir(name: String) = File(root, name).apply { mkdirs() }
    val ideasDir get() = dir("ideas")
    val audioDir get() = dir("audio")
    val photosDir get() = dir("photos")
    val thumbsDir get() = dir("thumbs")

    fun audio(id: String) = File(audioDir, "$id.wav")
    fun thumb(id: String) = File(thumbsDir, "$id.png")
    fun photo(name: String) = File(photosDir, name)

    /** The row of pen colors under the canvas. Shared by every idea; hold one to change it. */
    val pens = mutableStateListOf<Int>()
    private val pensFile get() = File(root, "pens.json")

    fun init(filesDir: File) {
        if (ready) return
        root = filesDir; ready = true; load()
        val saved = runCatching { JSONArray(pensFile.readText()) }.getOrNull()
        pens.clear()
        if (saved != null && saved.length() > 0) for (k in 0 until saved.length()) pens.add(saved.getInt(k))
        else pens.addAll(PRESET)
    }

    fun savePens() {
        val json = JSONArray().also { a -> pens.forEach { a.put(it) } }.toString()
        io.execute { runCatching { pensFile.writeText(json) } }
    }

    fun load() {
        ideas.clear()
        ideasDir.listFiles()?.filter { it.extension == "json" }?.forEach { f ->
            runCatching { ideas.add(Idea.fromJson(JSONObject(f.readText()))) }
        }
    }

    fun save(i: Idea) {
        val json = i.toJson().toString()
        val id = i.id
        io.execute {
            runCatching {
                val tmp = File(ideasDir, "$id.tmp")
                tmp.writeText(json)
                tmp.renameTo(File(ideasDir, "$id.json"))
            }
        }
    }

    fun delete(i: Idea) {
        ideas.remove(i)
        val memoIds = i.memos.map { it.id }
        val photos = i.photos.toList()
        io.execute {
            File(ideasDir, "${i.id}.json").delete()
            thumb(i.id).delete()
            memoIds.forEach { audio(it).delete() }
            photos.forEach { photo(it).delete() }
        }
    }

    fun duplicate(src: Idea): Idea {
        val o = src.toJson()
        o.put("id", newId())
        val now = System.currentTimeMillis()
        o.put("created", now); o.put("updated", now)
        o.put("title", (src.title.ifBlank { "Untitled idea" }) + " copy")
        val memos = o.getJSONArray("memos")
        for (k in 0 until memos.length()) {
            val m = memos.getJSONObject(k)
            val nid = newId()
            runCatching { audio(m.getString("id")).copyTo(audio(nid), true) }
            m.put("id", nid)
        }
        val photos = o.getJSONArray("photos")
        for (k in 0 until photos.length()) {
            val nn = newId() + ".jpg"
            runCatching { photo(photos.getString(k)).copyTo(photo(nn), true) }
            photos.put(k, nn)
        }
        val copy = Idea.fromJson(o)
        ideas.add(copy)
        save(copy)
        return copy
    }

    fun usageBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
