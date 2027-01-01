package com.lumina.pdfai.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumina.pdfai.data.PdfEntry
import com.lumina.pdfai.di.Services
import com.lumina.pdfai.ui.components.DocumentActions
import com.lumina.pdfai.ui.components.DocumentCover
import com.lumina.pdfai.ui.components.DocumentGridItem
import com.lumina.pdfai.ui.components.DocumentListItem
import com.lumina.pdfai.ui.components.EmptyState
import com.lumina.pdfai.ui.viewmodel.LibrarySort
import com.lumina.pdfai.ui.viewmodel.LibraryViewModel
import com.lumina.pdfai.util.Format

@Composable
fun HomeScreen(
    viewModel: LibraryViewModel,
    onOpenDocument: (String) -> Unit,
    onListenDocument: (String) -> Unit,
    onAskDocument: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<PdfEntry?>(null) }
    var grid by rememberSaveable { mutableStateOf(Services.settings.gridLibrary) }
    var showAccessDialog by remember { mutableStateOf(false) }
    var waitingForAccess by rememberSaveable { mutableStateOf(false) }

    fun persist(uri: android.net.Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    val pickSingle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            persist(uri)
            viewModel.import(uri) { key -> onOpenDocument(key) }
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persist(uri)
            viewModel.importFolder(uri)
        }
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.scanDevice() else showAccessDialog = true
    }

    // Scanning needs real storage access; without it the list always comes back empty.
    val startScan: () -> Unit = {
        when {
            hasAllFilesAccess(context) -> viewModel.scanDevice()
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R -> showAccessDialog = true
            else -> legacyPermission.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    // Back from the system settings screen: continue with the scan automatically.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waitingForAccess && hasAllFilesAccess(context)) {
            waitingForAccess = false
            viewModel.scanDevice()
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        viewModel.consumeMessage()
    }

    if (showAccessDialog) {
        AlertDialog(
            onDismissRequest = { showAccessDialog = false },
            title = { Text("Izinkan akses ke berkas") },
            text = {
                Text(
                    "Agar PDF di folder Download dan folder lain bisa ditemukan, Lumina memerlukan " +
                        "izin “Akses semua file”. Aktifkan, lalu kembali ke aplikasi — pemindaian " +
                        "berjalan otomatis. Atau pilih satu folder saja tanpa izin tambahan."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccessDialog = false
                    waitingForAccess = true
                    openAllFilesSettings(context)
                }) { Text("Buka pengaturan") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAccessDialog = false
                    pickFolder.launch(null)
                }) { Text("Pilih folder") }
            }
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Hapus dari pustaka?") },
            text = { Text("“${entry.name}” akan dihapus dari daftar. Berkas aslinya tidak disentuh.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(entry.uri)
                    pendingDelete = null
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Batal") } }
        )
    }

    val actions = DocumentActions(
        open = { onOpenDocument(it.uri) },
        listen = { onListenDocument(it.uri) },
        ask = { onAskDocument(it.uri) },
        favorite = { viewModel.toggleFavorite(it.uri) },
        share = { sharePdf(context, it) },
        remove = { pendingDelete = it }
    )
    val continueEntry = state.recent.firstOrNull()

    Scaffold(
        containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { pickSingle.launch(arrayOf("application/pdf")) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Buka PDF") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    ) { insets ->
        LazyVerticalGrid(
            columns = if (grid) GridCells.Adaptive(150.dp) else GridCells.Adaptive(340.dp),
            modifier = Modifier.fillMaxSize().padding(bottom = insets.calculateBottomPadding()).statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 100.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            fun full(content: @Composable () -> Unit) {
                item(span = { GridItemSpan(maxLineSpan) }) { content() }
            }

            full {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Lumina PDF", style = MaterialTheme.typography.headlineLarge)
                        Text(
                            "${state.all.size} dokumen · ${state.totalPages} halaman · " +
                                Format.duration(state.totalListeningSeconds) + " membaca",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.scanning) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    IconButton(onClick = startScan, enabled = !state.scanning) {
                        Icon(Icons.Filled.Radar, contentDescription = "Pindai PDF di HP")
                    }
                    IconButton(onClick = { pickFolder.launch(null) }) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = "Tambah dari folder")
                    }
                }
            }

            full {
                TextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = { Text("Cari judul atau penulis") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setQuery("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Hapus pencarian")
                            }
                        }
                    },
                    shape = RoundedCornerShape(28.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (continueEntry != null && state.query.isBlank()) {
                full { ContinueHero(continueEntry, actions) }
            }

            if (state.all.isNotEmpty()) {
                full {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !state.onlyFavorites && !state.onlyFinished,
                                onClick = {
                                    if (state.onlyFavorites) viewModel.toggleFavorites()
                                    if (state.onlyFinished) viewModel.toggleFinished()
                                },
                                label = { Text("Semua") }
                            )
                            FilterChip(
                                selected = state.onlyFavorites,
                                onClick = viewModel::toggleFavorites,
                                label = { Text("Favorit") }
                            )
                            FilterChip(
                                selected = state.onlyFinished,
                                onClick = viewModel::toggleFinished,
                                label = { Text("Selesai") }
                            )
                        }
                        SortButton(state.sort, viewModel::setSort)
                        IconButton(onClick = {
                            grid = !grid
                            Services.settings.gridLibrary = grid
                        }) {
                            Icon(
                                if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                                contentDescription = "Ganti tampilan"
                            )
                        }
                    }
                }
            }

            when {
                !state.loaded -> full {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.all.isEmpty() -> full {
                    EmptyState(
                        icon = Icons.Filled.FolderOpen,
                        title = "Pustaka masih kosong",
                        message = "Buka satu PDF, atau pindai HP untuk menemukan semuanya sekaligus.",
                        actionLabel = "Pindai HP",
                        onAction = startScan
                    )
                }
                state.visible.isEmpty() -> full {
                    EmptyState(
                        icon = Icons.Filled.Search,
                        title = "Tidak ada yang cocok",
                        message = "Coba kata kunci atau filter lain."
                    )
                }
                else -> items(state.visible, key = { it.uri }) { entry ->
                    if (grid) DocumentGridItem(entry, actions) else DocumentListItem(entry, actions)
                }
            }
        }
    }
}

@Composable
private fun SortButton(sort: LibrarySort, onSort: (LibrarySort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Urutkan")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                LibrarySort.RECENT to "Terbaru",
                LibrarySort.NAME to "Nama",
                LibrarySort.SIZE to "Ukuran",
                LibrarySort.PROGRESS to "Progres"
            ).forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(if (value == sort) "✓  $label" else label) },
                    onClick = { open = false; onSort(value) }
                )
            }
        }
    }
}

@Composable
private fun ContinueHero(entry: PdfEntry, actions: DocumentActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B25A8), Color(0xFF7A5CFF), Color(0xFFE0673F))))
            .clickable { actions.open(entry) }
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DocumentCover(entry, Modifier.width(84.dp).height(118.dp), corner = 12)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("LANJUTKAN MEMBACA", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
            Text(
                Format.fileStem(entry.name),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { entry.progressFraction },
                modifier = Modifier.fillMaxWidth().clip(CircleShape),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.25f),
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
            Text(
                "Halaman ${entry.lastPage + 1} dari ${entry.pageCount}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple(Icons.Filled.PlayArrow, "Baca", actions.open),
                    Triple(Icons.Filled.Headphones, "Dengar", actions.listen),
                    Triple(Icons.Filled.AutoAwesome, "Tanya AI", actions.ask)
                ).forEach { (icon, label, action) ->
                    IconButton(
                        onClick = { action(entry) },
                        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                    ) { Icon(icon, contentDescription = label, tint = Color.White) }
                }
            }
        }
    }
}

private fun sharePdf(context: android.content.Context, entry: PdfEntry) {
    val uri = android.net.Uri.parse(entry.uri)
    // Files found by scanning are file:// paths, which other apps may not receive.
    if (uri.scheme != "content") {
        android.widget.Toast.makeText(
            context,
            "Bagikan berkas ini lewat pengelola file",
            android.widget.Toast.LENGTH_LONG
        ).show()
        return
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        clipData = android.content.ClipData.newRawUri(entry.name, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(android.content.Intent.createChooser(intent, "Bagikan PDF")) }
}

private fun hasAllFilesAccess(context: android.content.Context): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        android.os.Environment.isExternalStorageManager()
    } else {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

private fun openAllFilesSettings(context: android.content.Context) {
    val pkg = android.net.Uri.parse("package:${context.packageName}")
    val intents = ArrayList<android.content.Intent>()
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        intents.add(
            android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                pkg
            )
        )
    }
    intents.add(
        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
    )
    for (intent in intents) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}
