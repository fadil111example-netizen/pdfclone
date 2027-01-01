package com.lumina.pdfai.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * One pen or highlighter line. [points] are x,y pairs relative to the page
 * (0..1), so they stay put at every zoom level and screen size.
 */
@Serializable
data class Stroke(
    val page: Int,
    val color: Int,
    val width: Float,
    val highlight: Boolean,
    val points: List<Float>
)

/** Annotations are kept next to the app's data; the PDF itself is untouched. */
class AnnotationStore(context: Context) {

    private val directory = File(context.filesDir, "annotations")
    private val mutex = Mutex()
    private val serializer = ListSerializer(Stroke.serializer())

    private fun fileFor(uri: String): File {
        val key = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory.apply { mkdirs() }, "$key.json")
    }

    suspend fun load(uri: String): List<Stroke> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { Json.decodeFromString(serializer, fileFor(uri).readText()) }
                .getOrDefault(emptyList())
        }
    }

    suspend fun save(uri: String, strokes: List<Stroke>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val target = fileFor(uri)
                val part = File(target.path + ".part")
                part.writeText(Json.encodeToString(serializer, strokes))
                part.renameTo(target)
            }
        }
    }
}
