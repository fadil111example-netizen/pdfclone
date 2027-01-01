package com.lumina.pdfai.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumina.pdfai.ui.components.AuroraBackground
import com.lumina.pdfai.ui.components.MarkdownText
import com.lumina.pdfai.ui.theme.BrandGradient
import com.lumina.pdfai.ui.theme.isDark
import com.lumina.pdfai.util.ShareUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(
    documentUri: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val viewModel: AssistantViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val narration by viewModel.narrationState.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    LaunchedEffect(documentUri) { viewModel.open(documentUri) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshConfig() }
    // Switching tabs or leaving the screen ends the reading of an answer.
    DisposableEffect(Unit) { onDispose { viewModel.stopSpeaking() } }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    val actions = QuickAction.entries.filter { it.needsDocument == state.hasDocument }

    AuroraBackground(dark = MaterialTheme.colorScheme.background.isDark()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        state.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        state.model,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (state.hasDocument && state.pageCount > 0) {
                    IconButton(onClick = { viewModel.setPage(state.page - 1) }) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = "Halaman sebelumnya")
                    }
                    Text("${state.page + 1}/${state.pageCount}", style = MaterialTheme.typography.labelMedium)
                    IconButton(onClick = { viewModel.setPage(state.page + 1) }) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = "Halaman berikutnya")
                    }
                }
                IconButton(onClick = viewModel::clear, enabled = state.messages.isNotEmpty()) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = "Hapus obrolan")
                }
            }

            if (!state.configured) {
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Aktifkan DeepSeek", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Asisten memakai API key milik Anda (OpenRouter atau DeepInfra).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onOpenSettings) { Text("Isi API key") }
                    }
                }
            }
            state.notice?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (state.loading) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                } else if (state.messages.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier.size(68.dp).clip(RoundedCornerShape(22.dp)).background(BrandGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (state.hasDocument) "Tanya apa saja tentang dokumen ini" else "Mulai mengobrol",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                            actions.forEach { action ->
                                AssistChip(onClick = { viewModel.run(action) }, label = { Text(action.label) })
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(state.messages) { index, bubble ->
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = if (bubble.fromUser) Alignment.End else Alignment.Start
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        topEnd = 20.dp,
                                        bottomStart = if (bubble.fromUser) 20.dp else 6.dp,
                                        bottomEnd = if (bubble.fromUser) 6.dp else 20.dp
                                    ),
                                    color = when {
                                        bubble.error -> MaterialTheme.colorScheme.errorContainer
                                        bubble.fromUser -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    modifier = Modifier.widthIn(max = 560.dp)
                                ) {
                                    Box(Modifier.padding(14.dp)) {
                                        if (bubble.text.isEmpty()) {
                                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        } else if (bubble.fromUser) {
                                            Text(bubble.text, style = MaterialTheme.typography.bodyMedium)
                                        } else {
                                            SelectionContainer { MarkdownText(bubble.text) }
                                        }
                                    }
                                }
                                if (!bubble.fromUser && !bubble.error && bubble.text.isNotEmpty() &&
                                    !(state.busy && index == state.messages.lastIndex)
                                ) {
                                    Row {
                                        IconButton(onClick = { viewModel.speak(index) }) {
                                            val speaking = state.speakingIndex == index && narration.isPlaying
                                            Icon(
                                                if (speaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                                contentDescription = "Bacakan",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(onClick = { clipboard.setText(AnnotatedString(bubble.text)) }) {
                                            Icon(Icons.Filled.ContentCopy, "Salin", Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = {
                                            ShareUtils.shareText(context, state.title, bubble.text)
                                        }) {
                                            Icon(Icons.Filled.Share, "Bagikan", Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.messages.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    actions.forEach { action ->
                        AssistChip(
                            onClick = { viewModel.run(action) },
                            enabled = !state.busy,
                            label = { Text(action.label) }
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Tulis pertanyaan…") },
                    shape = RoundedCornerShape(26.dp),
                    maxLines = 5,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.size(8.dp))
                FilledIconButton(
                    onClick = {
                        if (state.busy) {
                            viewModel.stop()
                        } else if (state.configured && !state.loading && draft.isNotBlank()) {
                            viewModel.send(draft)
                            draft = ""
                        }
                    },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        if (state.busy) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (state.busy) "Hentikan" else "Kirim"
                    )
                }
            }
        }
    }
}
