package com.lumina.pdfai.ui.tools

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumina.pdfai.di.Services
import com.lumina.pdfai.pdf.PdfToolbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ToolStatus(
    val busy: Boolean = false,
    val progress: String = "",
    val message: String? = null,
    /** A freshly produced PDF that can be opened right away. */
    val result: String? = null
)

/** Keeps long jobs alive across navigation and rotation. */
class ToolsViewModel(application: Application) : AndroidViewModel(application) {

    private val toolbox = PdfToolbox(application)
    private val _status = MutableStateFlow(ToolStatus())
    val status = _status.asStateFlow()
    private var job: Job? = null

    private fun launch(result: Uri?, done: String, block: suspend PdfToolbox.() -> Unit) {
        if (_status.value.busy) return
        job = viewModelScope.launch {
            _status.value = ToolStatus(busy = true)
            _status.value = try {
                toolbox.block()
                // Newly created PDFs show up in the library.
                if (result != null) runCatching { Services.library.add(result) }
                ToolStatus(message = done, result = result?.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                ToolStatus(message = "Berkas terlalu besar untuk memori HP ini.")
            } catch (e: Throwable) {
                ToolStatus(message = "Gagal: ${e.message ?: "berkas rusak atau terkunci kata sandi"}")
            }
        }
    }

    fun merge(sources: List<Uri>, target: Uri) = launch(target, "PDF berhasil digabung") { merge(sources, target) }

    fun extract(source: Uri, ranges: String, target: Uri) =
        launch(target, "Halaman berhasil diambil") { extractPages(source, ranges, target) }

    fun rotate(source: Uri, degrees: Int, target: Uri) =
        launch(target, "Halaman berhasil diputar") { rotate(source, degrees, target) }

    fun imagesToPdf(images: List<Uri>, target: Uri) =
        launch(target, "Gambar berhasil dijadikan PDF") { imagesToPdf(images, target) }

    fun exportText(source: Uri, target: Uri) = launch(null, "Teks berhasil disimpan") { exportText(source, target) }

    fun exportImages(source: Uri, folder: Uri) = launch(null, "Semua halaman disimpan sebagai gambar") {
        exportImages(source, folder) { done, total ->
            _status.value = ToolStatus(busy = true, progress = "Halaman $done dari $total")
        }
    }

    fun cancel() {
        job?.cancel()
        _status.value = ToolStatus(message = "Dibatalkan")
    }

    fun dismiss() {
        _status.value = ToolStatus()
    }
}

private enum class Tool(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val colors: List<Color>
) {
    MERGE("Gabung PDF", "Satukan beberapa berkas", Icons.AutoMirrored.Filled.CallMerge,
        listOf(Color(0xFF6C4DF2), Color(0xFF9B7BFF))),
    SPLIT("Ambil halaman", "Pisahkan halaman tertentu", Icons.AutoMirrored.Filled.CallSplit,
        listOf(Color(0xFF0B7BD8), Color(0xFF37C6FF))),
    ROTATE("Putar halaman", "Putar 90° semua halaman", Icons.AutoMirrored.Filled.RotateRight,
        listOf(Color(0xFFD9571F), Color(0xFFFF9F59))),
    IMAGES_TO_PDF("Gambar → PDF", "Foto jadi dokumen", Icons.Filled.AddPhotoAlternate,
        listOf(Color(0xFF0E8C66), Color(0xFF3DD9B0))),
    PDF_TO_IMAGES("PDF → Gambar", "Tiap halaman jadi PNG", Icons.Filled.Collections,
        listOf(Color(0xFFB8357A), Color(0xFFFF6BB0))),
    TEXT("Ekspor teks", "Simpan isi sebagai .txt", Icons.AutoMirrored.Filled.TextSnippet,
        listOf(Color(0xFF34457F), Color(0xFF5C7CFF)))
}

@Composable
fun ToolsScreen(onOpenDocument: (String) -> Unit) {
    val viewModel: ToolsViewModel = viewModel()
    val status by viewModel.status.collectAsStateWithLifecycle()

    // Saveable: the system file picker may recreate the activity in between.
    var sources by rememberSaveable { mutableStateOf(listOf<String>()) }
    var ranges by rememberSaveable { mutableStateOf("") }
    var askRanges by rememberSaveable { mutableStateOf(false) }

    val first = { Uri.parse(sources.first()) }
    val context = LocalContext.current

    val saveMerge = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null && sources.isNotEmpty()) viewModel.merge(sources.map(Uri::parse), it)
    }
    val saveSplit = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null && sources.isNotEmpty()) viewModel.extract(first(), ranges, it)
    }
    val saveRotate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null && sources.isNotEmpty()) viewModel.rotate(first(), 90, it)
    }
    val saveImagesPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null && sources.isNotEmpty()) viewModel.imagesToPdf(sources.map(Uri::parse), it)
    }
    val saveText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        if (it != null && sources.isNotEmpty()) viewModel.exportText(first(), it)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null && sources.isNotEmpty()) viewModel.exportImages(first(), it)
    }

    val pickMerge = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.size >= 2) {
            sources = it.map(Uri::toString)
            saveMerge.launch("gabungan.pdf")
        } else if (it.isNotEmpty()) {
            android.widget.Toast.makeText(context, "Pilih minimal dua PDF", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) {
            sources = it.map(Uri::toString)
            saveImagesPdf.launch("gambar.pdf")
        }
    }
    val pickSplit = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            sources = listOf(it.toString())
            askRanges = true
        }
    }
    val pickRotate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            sources = listOf(it.toString())
            saveRotate.launch("diputar.pdf")
        }
    }
    val pickText = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            sources = listOf(it.toString())
            saveText.launch("teks.txt")
        }
    }
    val pickForImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            sources = listOf(it.toString())
            pickFolder.launch(null)
        }
    }

    val pdf = arrayOf("application/pdf")

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Alat PDF", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Semua diproses di HP. Berkas asli tidak diubah. Urutan gabung mengikuti urutan pilihan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(Tool.entries.toList()) { tool ->
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(tool.colors))
                    .clickable(enabled = !status.busy) {
                        when (tool) {
                            Tool.MERGE -> pickMerge.launch(pdf)
                            Tool.SPLIT -> pickSplit.launch(pdf)
                            Tool.ROTATE -> pickRotate.launch(pdf)
                            Tool.IMAGES_TO_PDF -> pickImages.launch(arrayOf("image/*"))
                            Tool.PDF_TO_IMAGES -> pickForImages.launch(pdf)
                            Tool.TEXT -> pickText.launch(pdf)
                        }
                    }
                    .padding(18.dp)
                    .fillMaxWidth()
                    .height(108.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) { Icon(tool.icon, null, tint = Color.White) }
                Column {
                    Text(tool.title, style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        tool.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
        if (status.busy) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(status.progress.ifBlank { "Sedang memproses…" }, Modifier.weight(1f))
                        TextButton(onClick = viewModel::cancel) { Text("Batal") }
                    }
                }
            }
        }
    }

    if (askRanges) {
        AlertDialog(
            onDismissRequest = { askRanges = false },
            title = { Text("Halaman mana?") },
            text = {
                OutlinedTextField(
                    value = ranges,
                    onValueChange = { ranges = it },
                    placeholder = { Text("contoh: 1-3, 5, 8-10") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(enabled = ranges.isNotBlank(), onClick = {
                    askRanges = false
                    saveSplit.launch("halaman-pilihan.pdf")
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { askRanges = false }) { Text("Batal") } }
        )
    }

    status.message?.let { message ->
        val result = remember(status) { status.result }
        AlertDialog(
            onDismissRequest = viewModel::dismiss,
            title = { Text("Alat PDF") },
            text = { Text(message) },
            confirmButton = {
                if (result != null) {
                    TextButton(onClick = { viewModel.dismiss(); onOpenDocument(result) }) { Text("Buka") }
                } else {
                    TextButton(onClick = viewModel::dismiss) { Text("Oke") }
                }
            },
            dismissButton = {
                if (result != null) TextButton(onClick = viewModel::dismiss) { Text("Tutup") }
            }
        )
    }
}
