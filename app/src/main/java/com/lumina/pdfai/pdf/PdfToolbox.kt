package com.lumina.pdfai.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Offline PDF operations. Sources are never modified: every result is written
 * to a new file that the user chose.
 */
class PdfToolbox(private val context: Context) {

    private val resolver = PdfSourceResolver(context)

    private fun scratch() = MemoryUsageSetting.setupMixed(32L * 1024 * 1024)
        .setTempDir(context.cacheDir)

    private fun load(file: File): PDDocument = PDDocument.load(file, scratch())

    suspend fun pageCount(uri: Uri): Int = withContext(Dispatchers.IO) {
        load(resolver.resolve(uri)).use { it.numberOfPages }
    }

    suspend fun merge(sources: List<Uri>, target: Uri) = withContext(Dispatchers.IO) {
        require(sources.size >= 2) { "Pilih minimal dua PDF" }
        val merger = PDFMergerUtility()
        sources.forEach { merger.addSource(resolver.resolve(it)) }
        write(target) { out ->
            merger.destinationStream = out
            merger.mergeDocuments(scratch())
        }
    }

    suspend fun extractPages(source: Uri, ranges: String, target: Uri) = withContext(Dispatchers.IO) {
        load(resolver.resolve(source)).use { input ->
            val pages = PageRanges.parse(ranges, input.numberOfPages)
            PDDocument(scratch()).use { output ->
                pages.forEach {
                    ensureActive()
                    output.importPage(input.getPage(it))
                }
                write(target) { output.save(it) }
            }
        }
    }

    suspend fun rotate(source: Uri, degrees: Int, target: Uri) = withContext(Dispatchers.IO) {
        load(resolver.resolve(source)).use { document ->
            document.pages.forEach { it.rotation = (it.rotation + degrees) % 360 }
            write(target) { document.save(it) }
        }
    }

    suspend fun exportText(source: Uri, target: Uri) = withContext(Dispatchers.IO) {
        load(resolver.resolve(source)).use { document ->
            val text = PDFTextStripper().apply { sortByPosition = true }.getText(document)
            require(text.isNotBlank()) { "PDF ini tidak punya teks (hasil scan). Jalankan OCR dulu." }
            write(target) { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
    }

    suspend fun imagesToPdf(images: List<Uri>, target: Uri) = withContext(Dispatchers.IO) {
        require(images.isNotEmpty()) { "Pilih minimal satu gambar" }
        val document = PdfDocument()
        try {
            images.forEachIndexed { index, uri ->
                ensureActive()
                val bitmap = decode(uri) ?: throw IllegalStateException("Gambar ke-${index + 1} tidak bisa dibaca")
                // A4 width in points, height following the photo.
                val width = 595
                val height = (width.toFloat() * bitmap.height / bitmap.width).toInt().coerceAtLeast(1)
                val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                val matrix = Matrix().apply { setScale(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height) }
                page.canvas.drawBitmap(bitmap, matrix, null)
                document.finishPage(page)
            }
            write(target) { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    /** Writes every page as a PNG into [folder]. */
    suspend fun exportImages(source: Uri, folder: Uri, onProgress: (Int, Int) -> Unit): Int =
        withContext(Dispatchers.IO) {
            val tree = DocumentFile.fromTreeUri(context, folder)
                ?: throw IllegalStateException("Folder tidak bisa diakses")
            val total = pageCount(source)
            for (index in 0 until total) {
                ensureActive()
                val bitmap = PdfPageImages.render(context, source, index, 1600)
                    ?: throw IllegalStateException("Halaman ${index + 1} gagal dirender")
                val file = tree.createFile("image/png", "halaman_%03d".format(index + 1))
                    ?: throw IllegalStateException("Tidak bisa membuat berkas di folder itu")
                write(file.uri) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                onProgress(index + 1, total)
            }
            total
        }

    private fun write(target: Uri, block: (java.io.OutputStream) -> Unit) {
        val stream = context.contentResolver.openOutputStream(target, "wt")
            ?: throw IllegalStateException("Tidak bisa menulis berkas tujuan")
        stream.use(block)
    }

    /** Downsamples huge photos and applies the camera's rotation flag. */
    private fun decode(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 2200) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        val degrees = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
