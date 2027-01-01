package com.lumina.pdfai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.lumina.pdfai.ui.assistant.AssistantScreen
import com.lumina.pdfai.ui.components.AuroraBackground
import com.lumina.pdfai.ui.home.HomeScreen
import com.lumina.pdfai.ui.settings.SettingsScreen
import com.lumina.pdfai.ui.theme.isDark
import com.lumina.pdfai.ui.tools.ToolsScreen
import com.lumina.pdfai.ui.viewmodel.LibraryViewModel

private val tabs = listOf(
    "Pustaka" to Icons.Filled.LibraryBooks,
    "Asisten" to Icons.Filled.AutoAwesome,
    "Alat" to Icons.Filled.Build,
    "Pengaturan" to Icons.Filled.Settings
)

/** The four top level destinations behind one bottom bar. */
@Composable
fun MainShell(navController: NavController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = tab != 0) { tab = 0 }

    AuroraBackground(dark = MaterialTheme.colorScheme.background.isDark()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)) {
                    tabs.forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
                when (tab) {
                    0 -> {
                        val viewModel: LibraryViewModel = viewModel()
                        HomeScreen(
                            viewModel = viewModel,
                            onOpenDocument = { navController.navigate(Routes.reader(it)) },
                            onListenDocument = { navController.navigate(Routes.aiReader(it)) },
                            onAskDocument = { navController.navigate(Routes.assistant(it)) }
                        )
                    }
                    1 -> AssistantScreen(
                        documentUri = "",
                        onBack = { tab = 0 },
                        onOpenSettings = { tab = 3 }
                    )
                    2 -> ToolsScreen(onOpenDocument = { navController.navigate(Routes.reader(it)) })
                    else -> SettingsScreen(
                        onBack = { tab = 0 },
                        onOpenAbout = { navController.navigate(Routes.ABOUT) }
                    )
                }
            }
        }
    }
}
