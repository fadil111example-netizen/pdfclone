package com.lumina.pdfai.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumina.pdfai.data.PdfEntry
import com.lumina.pdfai.pdf.PdfPageImages
import com.lumina.pdfai.ui.theme.paperGradient
import com.lumina.pdfai.util.Format

/** Things that can be done with a document from the library. */
class DocumentActions(
    val open: (PdfEntry) -> Unit,
    val listen: (PdfEntry) -> Unit,
    val ask: (PdfEntry) -> Unit,
    val favorite: (PdfEntry) -> Unit,
    val share: (PdfEntry) -> Unit,
    val remove: (PdfEntry) -> Unit
)

/** The real first page, with a colourful placeholder while (or if not) rendered. */
@Composable
fun DocumentCover(entry: PdfEntry, modifier: Modifier = Modifier, corner: Int = 16) {
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null, entry.uri) {
        value = PdfPageImages.thumbnail(context, entry.uri)
    }
    val shape = RoundedCornerShape(corner.dp)
    Box(
        modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(paperGradient(Format.coverSeed(entry.uri)))
    ) {
        val current = image
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter
            )
        } else {
            Text(
                Format.initials(entry.name),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (entry.progressFraction > 0.01f) {
            LinearProgressIndicator(
                progress = { entry.progressFraction },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp),
                trackColor = Color.Black.copy(alpha = 0.18f),
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
        }
    }
}

@Composable
private fun DocumentMenu(entry: PdfEntry, actions: DocumentActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Opsi", modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(label: String, icon: ImageVector, action: (PdfEntry) -> Unit) {
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = { open = false; action(entry) }
                )
            }
            item("Dengarkan", Icons.Filled.Headphones, actions.listen)
            item("Tanya AI", Icons.Filled.AutoAwesome, actions.ask)
            item(
                if (entry.favorite) "Hapus dari favorit" else "Jadikan favorit",
                if (entry.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                actions.favorite
            )
            item("Bagikan", Icons.Filled.Share, actions.share)
            item("Hapus dari pustaka", Icons.Filled.Delete, actions.remove)
        }
    }
}

private fun details(entry: PdfEntry): String = listOfNotNull(
    entry.pageCount.takeIf { it > 0 }?.let { "$it hal" },
    entry.sizeBytes.takeIf { it > 0 }?.let { Format.bytes(it) },
    entry.progressFraction.takeIf { it > 0.01f }?.let { Format.percent(it) }
).joinToString(" · ")

@Composable
fun DocumentGridItem(entry: PdfEntry, actions: DocumentActions) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable { actions.open(entry) }.padding(6.dp)) {
        Box {
            DocumentCover(entry, Modifier.fillMaxWidth().aspectRatio(0.72f))
            if (entry.favorite) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                ) {
                    Icon(Icons.Filled.Favorite, "Favorit", Modifier.padding(5.dp).size(13.dp), tint = Color(0xFFFF6B8A))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    Format.fileStem(entry.name),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    details(entry),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            DocumentMenu(entry, actions)
        }
    }
}

@Composable
fun DocumentListItem(entry: PdfEntry, actions: DocumentActions) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { actions.open(entry) }
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentCover(entry, Modifier.width(52.dp).height(70.dp), corner = 10)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    Format.fileStem(entry.name),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    details(entry),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (entry.favorite) {
                Icon(Icons.Filled.Favorite, "Favorit", Modifier.size(14.dp), tint = Color(0xFFFF6B8A))
            }
            DocumentMenu(entry, actions)
        }
    }
}
