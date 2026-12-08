package com.krisraves.inkling

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.max

private val LEGACY_PAPER = mapOf("dark" to 0xFF111014.toInt(), "cream" to 0xFFF4ECDC.toInt())

/** Background colors used to be "dark"/"cream"; now any hex color like #1E2A44. */
fun paperColor(p: String): Int = LEGACY_PAPER[p]
    ?: runCatching { android.graphics.Color.parseColor(p) }.getOrDefault(LEGACY_PAPER.getValue("dark"))

fun isLight(c: Int): Boolean {
    val r = android.graphics.Color.red(c); val g = android.graphics.Color.green(c); val b = android.graphics.Color.blue(c)
    return (0.299 * r + 0.587 * g + 0.114 * b) > 150
}

val BG_PRESETS = listOf(
    0xFF111014, 0xFF000000, 0xFFF4ECDC, 0xFFFFFFFF, 0xFF2B1B3D,
    0xFF1E2A44, 0xFFA8D8FF, 0xFF3A0F18, 0xFF6B6B6B, 0xFFE9D5B5,
).map { it.toInt() }
val PRESET = listOf(
    0xFFFFFFFF, 0xFF111111, 0xFFE8442E, 0xFFF5C542, 0xFF3F7BE0,
    0xFF8B5CF6, 0xFFA8D8FF, 0xFFEFE4CF, 0xFF3AA76D, 0xFF7A1F2B,
).map { it.toInt() }

/** Draws strokes with Android's own canvas so the eraser can truly erase. */
object Pen {
    private val paint = Paint()

    fun draw(c: Canvas, s: Stroke) {
        if (s.clear) { c.drawColor(0, PorterDuff.Mode.CLEAR); return }
        if (s.pts.isEmpty()) return
        if (s.tool == "eraser") { drawRaw(c, s); return }
        // Opacity is applied to the whole stroke at once, so overlapping bits don't get darker.
        val a = ((if (s.tool == "marker") 0.42f else 1f) * s.opacity.coerceIn(0.05f, 1f) * 255).toInt()
        if (a >= 255) { drawRaw(c, s); return }
        val pad = width(s) + 4f
        val save = c.saveLayerAlpha(
            s.pts.minOf { it.x } - pad, s.pts.minOf { it.y } - pad,
            s.pts.maxOf { it.x } + pad, s.pts.maxOf { it.y } + pad, a,
        )
        drawRaw(c, s)
        c.restoreToCount(save)
    }

    private fun width(s: Stroke) = when (s.tool) { "marker" -> s.size * 3f; "eraser" -> s.size * 2.5f; else -> s.size }

    private fun drawRaw(c: Canvas, s: Stroke) {
        val pts = s.pts
        val p = paint
        p.reset()
        p.isAntiAlias = true
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = if (s.tool == "eraser") android.graphics.Color.BLACK else s.color
        if (s.tool == "eraser") p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        val w = width(s)
        if (pts.size == 1) {
            p.style = Paint.Style.FILL
            c.drawCircle(pts[0].x, pts[0].y, w / 2f, p)
            return
        }
        p.style = Paint.Style.STROKE
        if (s.tool == "marker" || !s.pressure) {
            p.strokeWidth = w
            val path = Path()
            path.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size - 1) {
                path.quadTo(pts[i].x, pts[i].y, (pts[i].x + pts[i + 1].x) / 2f, (pts[i].y + pts[i + 1].y) / 2f)
            }
            path.lineTo(pts.last().x, pts.last().y)
            c.drawPath(path, p)
        } else {
            var mx = pts[0].x
            var my = pts[0].y
            for (i in 1 until pts.size) {
                val nx = if (i < pts.size - 1) (pts[i].x + pts[i + 1].x) / 2f else pts[i].x
                val ny = if (i < pts.size - 1) (pts[i].y + pts[i + 1].y) / 2f else pts[i].y
                p.strokeWidth = max(0.6f, w * (0.25f + pts[i].p * 1.25f))
                val path = Path()
                path.moveTo(mx, my)
                path.quadTo(pts[i].x, pts[i].y, nx, ny)
                c.drawPath(path, p)
                mx = nx; my = ny
            }
        }
    }

    /** Renders strokes to a bitmap. With [paper] set, the paper color is filled in behind. */
    fun render(strokes: List<Stroke>, w: Int, h: Int, paper: Int?): Bitmap {
        val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(layer)
        c.scale(w / CW, h / CH)
        strokes.forEach { draw(c, it) }
        if (paper == null) return layer
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c2 = Canvas(out)
        c2.drawColor(paper)
        c2.drawBitmap(layer, 0f, 0f, null)
        layer.recycle()
        return out
    }
}

class SketchState(val idea: Idea) {
    var tool by mutableStateOf("pen")
    var color by mutableIntStateOf(if (isLight(paperColor(idea.paper))) PRESET[1] else PRESET[0])
    var size by mutableFloatStateOf(5f)
    var opacity by mutableFloatStateOf(1f)
    val redo = mutableStateListOf<Stroke>()
    var tick by mutableIntStateOf(0)
        private set

    private var cache: Bitmap? = null
    private var cw = 0
    private var ch = 0
    private var activePts: ArrayList<Pt>? = null
    private var activeTool = "pen"
    private var activeColor = 0
    private var activeSize = 5f
    private var activeOpacity = 1f
    private var activePressure = false

    fun cacheFor(w: Int, h: Int): Bitmap? {
        if (w <= 0 || h <= 0) return null
        if (cache == null || cw != w || ch != h) build(w, h)
        return cache
    }

    private fun build(w: Int, h: Int) {
        cache?.recycle()
        cache = Pen.render(idea.strokes, w, h, null)
        cw = w; ch = h
    }

    private fun rebuild() {
        if (cw > 0) build(cw, ch)
        tick++
    }

    private fun cacheCanvas(): Canvas? = cache?.let { Canvas(it).apply { scale(cw / CW, ch / CH) } }

    fun active(): Stroke? = activePts?.let { Stroke(activeTool, activeColor, activeSize, activePressure, it, opacity = activeOpacity) }

    fun begin(p: Pt, stylus: Boolean) {
        activeTool = tool; activeColor = color; activeSize = size; activePressure = stylus; activeOpacity = opacity
        activePts = arrayListOf(p)
        if (activeTool == "eraser") cacheCanvas()?.let { Pen.draw(it, active()!!) }
        tick++
    }

    fun add(p: Pt) {
        val pts = activePts ?: return
        pts.add(p)
        if (activeTool == "eraser") {
            val n = pts.size
            cacheCanvas()?.let { Pen.draw(it, Stroke("eraser", 0, activeSize, false, pts.subList(max(0, n - 3), n).toList())) }
        }
        tick++
    }

    fun end() {
        val s = active() ?: return
        activePts = null
        idea.strokes.add(s.copy(pts = ArrayList(s.pts)))
        redo.clear()
        if (s.tool != "eraser") cacheCanvas()?.let { Pen.draw(it, s) }
        tick++
        idea.touch()
    }

    fun cancel() {
        val wasEraser = activeTool == "eraser" && activePts != null
        activePts = null
        if (wasEraser) rebuild() else tick++
    }

    fun undo() {
        if (idea.strokes.isEmpty()) return
        redo.add(idea.strokes.removeAt(idea.strokes.lastIndex))
        rebuild(); idea.touch()
    }

    fun redoOne() {
        if (redo.isEmpty()) return
        idea.strokes.add(redo.removeAt(redo.lastIndex))
        rebuild(); idea.touch()
    }

    /** Clearing is a stroke too, so Undo brings the drawing back. */
    fun clear(): Boolean {
        if (idea.strokes.isEmpty() || idea.strokes.last().clear) return false
        idea.strokes.add(Stroke(clear = true))
        redo.clear(); rebuild(); idea.touch()
        return true
    }

    fun setPaper(c: Int) {
        idea.paper = hex(c)
        // Keep the pen visible: swap plain white/black ink when the background flips light/dark.
        if (isLight(c) && color == PRESET[0]) color = PRESET[1]
        if (!isLight(c) && color == PRESET[1]) color = PRESET[0]
        idea.touch()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SketchPad(st: SketchState, modifier: Modifier = Modifier) {
    val paper = Color(paperColor(st.idea.paper))
    val shape = RoundedCornerShape(6.dp)
    androidx.compose.foundation.Canvas(
        modifier
            .clip(shape)
            .background(paper, shape)
            .pointerInput(st) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val stylus = down.type == PointerType.Stylus
                    fun at(c: PointerInputChange) =
                        Pt(c.position.x / w * CW, c.position.y / h * CH, if (stylus) c.pressure else 0.5f)
                    down.consume()
                    st.begin(at(down), stylus)
                    var finished = false
                    while (!finished) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } > 1) {
                            // A second finger means a pinch or a palm: drop this stroke.
                            st.cancel()
                            ev.changes.forEach { it.consume() }
                            return@awaitEachGesture
                        }
                        val c = ev.changes.firstOrNull { it.id == down.id }
                        if (c == null) { st.cancel(); return@awaitEachGesture }
                        c.historical.forEach { hc ->
                            st.add(Pt(hc.position.x / w * CW, hc.position.y / h * CH, if (stylus) c.pressure else 0.5f))
                        }
                        st.add(at(c))
                        c.consume()
                        if (!c.pressed) finished = true
                    }
                    st.end()
                }
            }
    ) {
        st.tick // redraw whenever the sketch changes
        val w = size.width.toInt()
        val h = size.height.toInt()
        val bmp = st.cacheFor(w, h) ?: return@Canvas
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.drawBitmap(bmp, 0f, 0f, null)
            val a = st.active()
            if (a != null && a.tool != "eraser") {
                nc.save()
                nc.scale(w / CW, h / CH)
                Pen.draw(nc, a)
                nc.restore()
            }
        }
    }
}
