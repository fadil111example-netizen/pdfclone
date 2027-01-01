package com.lumina.pdfai.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumina.pdfai.data.PageFilter
import com.lumina.pdfai.data.PaperTone
import com.lumina.pdfai.data.ReadingLayout
import com.lumina.pdfai.ui.theme.BrandGradient
import com.lumina.pdfai.ui.theme.Ember500
import com.lumina.pdfai.util.Format

/** Actions the reader chrome can trigger. */
internal class ReaderActions(
    val back: () -> Unit,
    val search: () -> Unit,
    val outline: () -> Unit,
    val thumbnails: () -> Unit,
    val goToPage: () -> Unit,
    val listen: () -> Unit,
    val assistant: () -> Unit,
    val sharePage: () -> Unit
)

@Composable
private fun FloatingPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f),
        shadowElevation = 10.dp,
        content = content
    )
}

@Composable
internal fun ReaderTopBar(state: ReaderUiState, viewModel: ReaderViewModel, actions: ReaderActions) {
    var menu by remember { mutableStateOf(false) }
    val bookmarked = state.bookmarks.any { it.page == state.currentPage }
    val settings = state.settings

    FloatingPanel(Modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    state.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    Format.pageLabel(state.currentPage, state.pageCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = actions.search) {
                Icon(Icons.Filled.Search, contentDescription = "Cari")
            }
            IconButton(onClick = {
                if (bookmarked) viewModel.removeBookmark(state.currentPage)
                else viewModel.addBookmark("Halaman ${state.currentPage + 1}")
            }) {
                Icon(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    contentDescription = if (bookmarked) "Hapus penanda" else "Tandai halaman",
                    tint = if (bookmarked) Ember500 else MaterialTheme.colorScheme.onSurface
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun item(label: String, icon: ImageVector, action: () -> Unit) {
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = { Icon(icon, contentDescription = null) },
                            onClick = { menu = false; action() }
                        )
                    }
                    item("Daftar isi & penanda", Icons.AutoMirrored.Filled.FormatListBulleted, actions.outline)
                    item("Lompat ke halaman", Icons.Filled.Pin, actions.goToPage)
                    item("Bagikan halaman ini", Icons.Filled.Share, actions.sharePage)
                    val paged = settings.layout == ReadingLayout.PAGED
                    item(if (paged) "Mode gulir" else "Mode per halaman", Icons.Filled.ViewAgenda) {
                        viewModel.updateSettings(
                            settings.copy(layout = if (paged) ReadingLayout.CONTINUOUS else ReadingLayout.PAGED)
                        )
                    }
                    val tones = listOf("Terang", "Sepia", "Redup", "Hitam")
                    val nextTone = PaperTone.entries[(settings.tone.ordinal + 1) % PaperTone.entries.size]
                    item("Latar: ${tones[settings.tone.ordinal]}", Icons.Filled.Brightness6) {
                        viewModel.setTone(nextTone)
                    }
                    val filters = listOf("Normal", "Malam (invert)", "Abu-abu", "Kontras tinggi")
                    val nextFilter = PageFilter.entries[(settings.filter.ordinal + 1) % PageFilter.entries.size]
                    item("Filter: ${filters[settings.filter.ordinal]}", Icons.Filled.Contrast) {
                        viewModel.setFilter(nextFilter)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderBottomBar(state: ReaderUiState, viewModel: ReaderViewModel, actions: ReaderActions) {
    FloatingPanel(Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (state.pageCount > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${state.currentPage + 1}", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = state.currentPage.toFloat(),
                        onValueChange = { viewModel.onPageScrubbed(it.toInt()) },
                        onValueChangeFinished = viewModel::commitScrub,
                        valueRange = 0f..(state.pageCount - 1).toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                    )
                    Text("${state.pageCount}", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.drawMode) DrawTools(state, viewModel) else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BarButton("Halaman", Icons.Filled.GridView, onClick = actions.thumbnails)
                    BarButton("Coret", Icons.Filled.Draw) { viewModel.setDrawMode(true) }
                    BarButton("Dengar", Icons.Filled.Headphones, primary = true, onClick = actions.listen)
                    BarButton("Tanya AI", Icons.Filled.AutoAwesome, onClick = actions.assistant)
                    BarButton(
                        if (state.autoScroll) "Berhenti" else "Gulir",
                        if (state.autoScroll) Icons.Filled.Pause else Icons.Filled.SwapVert
                    ) { viewModel.setAutoScroll(!state.autoScroll) }
                }
            }
        }
    }
}

@Composable
private fun BarButton(label: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .then(if (primary) Modifier.background(BrandGradient) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = if (primary) Color.White else MaterialTheme.colorScheme.onSurface)
        }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private val penColors = listOf(0xFFFFD60A, 0xFF30D158, 0xFF0A84FF, 0xFFFF375F, 0xFF111111).map { it.toInt() }

@Composable
private fun DrawTools(state: ReaderUiState, viewModel: ReaderViewModel) {
    Column {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            penColors.forEach { color ->
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(
                            width = if (state.penColor == color) 3.dp else 1.dp,
                            color = if (state.penColor == color) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { viewModel.setPen(color, state.highlighter) }
                )
            }
            FilterChip(
                selected = state.highlighter,
                onClick = { viewModel.setPen(state.penColor, true) },
                label = { Text("Stabilo") }
            )
            FilterChip(
                selected = !state.highlighter,
                onClick = { viewModel.setPen(state.penColor, false) },
                label = { Text("Pena") }
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = viewModel::undoStroke) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Urungkan")
            }
            IconButton(onClick = viewModel::clearPageStrokes) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = "Bersihkan halaman ini")
            }
            IconButton(onClick = { viewModel.setDrawMode(false) }) {
                Icon(Icons.Filled.Check, contentDescription = "Selesai")
            }
        }
    }
}
