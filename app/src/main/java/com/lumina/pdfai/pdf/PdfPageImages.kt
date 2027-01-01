package com.lumina.pdfai.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * One-off page images (covers, thumbnails, sharing, vision AI) rendered with
 * their own [PdfRenderer], so the reader's open document is never disturbed.
 */
object PdfPageImages {

    private val mutex = Mutex()
    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun render(context: Context, uri: Uri, page: Int, width: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = PdfSourceResolver(context).resolve(uri)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (page !in 0 until renderer.pageCount) return@use null
                        renderer.openPage(page).use { source ->
                            val height = (width.toFloat() * source.height / source.width.coerceAtLeast(1))
                                .roundToInt().coerceIn(1, width * 4)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            source.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }
                    }
                }
            }.getOrNull()
        }

    /** Small cached image of one page. Serialised to keep memory flat while scrolling. */
    suspend fun thumbnail(context: Context, uri: String, page: Int = 0, width: Int = 260): Bitmap? {
        val key = "$uri#$page@$width"
        memory.get(key)?.let { return it }
        return mutex.withLock {
            memory.get(key) ?: withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, "thumbs").apply { mkdirs() }
                val file = File(directory, "${key.hashCode().toUInt().toString(16)}.jpg")
                val stored = if (file.exists()) {
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                } else null
                val bitmap = stored ?: render(context, Uri.parse(uri), page, width)?.also { made ->
                    runCatching {
                        file.outputStream().use { made.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    }
                }
                bitmap?.also { memory.put(key, it) }
            }
        }
    }
}
