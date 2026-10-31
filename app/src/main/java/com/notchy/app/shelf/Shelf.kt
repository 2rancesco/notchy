package com.notchy.app.shelf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * The drop shelf: a small stash of text, images and files kept on the island until removed,
 * like NotchNook's tray on the Mac. Items are copied into app-private storage, so they stay
 * usable after the source app's permission grant expires. Listeners run on the main thread.
 */
object Shelf {

    data class Item(
        val id: String,
        val kind: Kind,
        /** Display name: file name, or the first words of a text. */
        val name: String,
        val mime: String,
        /** File in the shelf folder (images and files). */
        val fileName: String? = null,
        val text: String? = null,
        val addedAt: Long = System.currentTimeMillis(),
    ) {
        enum class Kind { TEXT, IMAGE, FILE }
    }

    fun interface Listener {
        fun onShelfChanged(items: List<Item>)
    }

    const val MAX_ITEMS = 12
    private const val INDEX = "index.json"
    private const val FILE_AUTHORITY = "com.notchy.app.files"

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<Listener>()
    private val thumbnails = LruCache<String, Bitmap>(MAX_ITEMS)
    private var loaded = false

    var items: List<Item> = emptyList()
        private set

    private fun dir(context: Context) = File(context.filesDir, "shelf").apply { mkdirs() }

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        items = runCatching {
            val json = JSONArray(File(dir(context), INDEX).readText())
            (0 until json.length()).map { json.getJSONObject(it).toItem() }
        }.getOrDefault(emptyList())
    }

    fun addListener(listener: Listener) {
        listeners += listener
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    fun addText(context: Context, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val name = trimmed.lineSequence().first().take(40)
        commit(context, items + Item(UUID.randomUUID().toString(), Item.Kind.TEXT, name, "text/plain", text = trimmed))
    }

    /**
     * Copies [uris] into the shelf off the main thread. [done] gets how many were added; a
     * source we may not read (e.g. a drag without a permission grant) is skipped.
     */
    fun addUris(context: Context, uris: List<Uri>, mimeHint: String?, done: (Int) -> Unit) {
        val app = context.applicationContext
        io.execute {
            val added = uris.mapNotNull { uri -> runCatching { copy(app, uri, mimeHint) }.getOrNull() }
            main.post {
                load(app)
                if (added.isNotEmpty()) commit(app, items + added)
                done(added.size)
            }
        }
    }

    private fun copy(context: Context, uri: Uri, mimeHint: String?): Item {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: mimeHint ?: "application/octet-stream"
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "item"
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        val id = UUID.randomUUID().toString()
        val fileName = if (ext != null) "$id.$ext" else id
        resolver.openInputStream(uri)!!.use { input ->
            File(dir(context), fileName).outputStream().use { input.copyTo(it) }
        }
        val kind = if (mime.startsWith("image/")) Item.Kind.IMAGE else Item.Kind.FILE
        return Item(id, kind, name, mime, fileName = fileName)
    }

    fun remove(context: Context, id: String) {
        val item = items.firstOrNull { it.id == id } ?: return
        item.fileName?.let { File(dir(context), it).delete() }
        thumbnails.remove(id)
        commit(context, items - item)
    }

    /** A content URI other apps can read (granted per share or drag). */
    fun uriFor(context: Context, item: Item): Uri? = item.fileName?.let {
        FileProvider.getUriForFile(context, FILE_AUTHORITY, File(dir(context), it))
    }

    /** A small thumbnail for image items, decoded once and cached. */
    fun thumbnail(context: Context, item: Item, sizePx: Int): Bitmap? {
        if (item.kind != Item.Kind.IMAGE) return null
        thumbnails.get(item.id)?.let { return it }
        val file = File(dir(context), item.fileName ?: return null)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        bitmap?.let { thumbnails.put(item.id, it) }
        return bitmap
    }

    /** Newest last; beyond [MAX_ITEMS] the oldest items (and their files) go. */
    private fun commit(context: Context, next: List<Item>) {
        val overflow = next.dropLast(MAX_ITEMS)
        overflow.forEach { old -> old.fileName?.let { File(dir(context), it).delete() } }
        items = next.takeLast(MAX_ITEMS)
        val json = JSONArray().apply { items.forEach { put(it.toJson()) } }
        File(dir(context), INDEX).writeText(json.toString())
        listeners.toList().forEach { it.onShelfChanged(items) }
    }

    private fun Item.toJson() = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("name", name)
        put("mime", mime)
        put("fileName", fileName)
        put("text", text)
        put("addedAt", addedAt)
    }

    private fun JSONObject.toItem() = Item(
        id = getString("id"),
        kind = Item.Kind.valueOf(getString("kind")),
        name = getString("name"),
        mime = getString("mime"),
        fileName = optString("fileName").takeIf { has("fileName") && !isNull("fileName") },
        text = optString("text").takeIf { has("text") && !isNull("text") },
        addedAt = optLong("addedAt"),
    )
}
