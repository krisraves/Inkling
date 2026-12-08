package com.krisraves.inkling

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

fun fmtDur(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun fmtDate(ctx: Context, ms: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return DateFormat.getTimeFormat(ctx).format(ms)
    val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
    val pattern = DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), if (sameYear) "MMMd" else "MMMdyyyy")
    return DateFormat.format(pattern, ms).toString()
}

fun decodeSampled(f: File, maxPx: Int): Bitmap? {
    if (!f.exists()) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var s = 1
    while (max(o.outWidth, o.outHeight) / s > maxPx * 2) s *= 2
    return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
}

@Composable
fun FileImage(file: File, key: Any, maxPx: Int, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val img by produceState<ImageBitmap?>(null, file, key) {
        value = withContext(Dispatchers.IO) { decodeSampled(file, maxPx)?.asImageBitmap() }
    }
    val i = img
    if (i != null) Image(i, contentDescription = null, modifier = modifier, contentScale = scale) else Box(modifier)
}

fun importPhoto(ctx: Context, uri: Uri): String? = runCatching {
    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
    val bmp = ImageDecoder.decodeBitmap(src) { d, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val k = min(1f, 1600f / max(w, h))
        d.setTargetSize(max(1, (w * k).toInt()), max(1, (h * k).toInt()))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val name = newId() + ".jpg"
    Store.photo(name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    name
}.getOrNull()

fun writeThumb(idea: Idea) {
    val f = Store.thumb(idea.id)
    if (!idea.hasSketch()) { f.delete(); idea.thumbRev++; return }
    val bmp = Pen.render(idea.strokes, 300, 400, paperColor(idea.paper))
    runCatching { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    bmp.recycle()
    idea.thumbRev++
}

fun saveSketchToGallery(ctx: Context, idea: Idea): Boolean = runCatching {
    val bmp = Pen.render(idea.strokes, CW.toInt(), CH.toInt(), paperColor(idea.paper))
    val name = idea.title.ifBlank { "sketch" }.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "sketch" }
    val cv = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Inkling")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
    ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bmp.recycle()
    true
}.getOrDefault(false)

private val BACKUP_DIRS = listOf("ideas", "audio", "photos", "thumbs")

fun exportBackup(out: OutputStream) {
    ZipOutputStream(out).use { z ->
        BACKUP_DIRS.forEach { d ->
            File(Store.root, d).listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.forEach { f ->
                z.putNextEntry(ZipEntry("$d/${f.name}"))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }
}

/** Merges a backup in. An idea already on the phone wins if it was edited more recently. */
fun importBackup(input: InputStream): Int {
    var n = 0
    ZipInputStream(input).use { z ->
        var e = z.nextEntry
        while (e != null) {
            val parts = e.name.split("/")
            if (!e.isDirectory && parts.size == 2 && parts[0] in BACKUP_DIRS && parts[1].isNotBlank() &&
                !parts[1].contains("..") && !parts[1].contains("\\")
            ) {
                val bytes = z.readBytes()
                val dest = File(File(Store.root, parts[0]).apply { mkdirs() }, parts[1])
                var write = true
                if (parts[0] == "ideas" && dest.exists()) {
                    val incoming = runCatching { JSONObject(String(bytes)).optLong("updated") }.getOrDefault(0L)
                    val existing = runCatching { JSONObject(dest.readText()).optLong("updated") }.getOrDefault(0L)
                    write = incoming > existing
                }
                if (write) {
                    dest.writeBytes(bytes)
                    if (parts[0] == "ideas") n++
                }
            }
            e = z.nextEntry
        }
    }
    return n
}
