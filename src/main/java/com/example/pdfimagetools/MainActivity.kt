package com.example.pdfimagetools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.example.pdfimagetools.tools.ToolDef
import com.example.pdfimagetools.ui.*
import com.example.pdfimagetools.vm.EditorViewModel
import com.example.pdfimagetools.vm.MainViewModel
import com.example.pdfimagetools.vm.ToolViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val main: MainViewModel = viewModel()
            val toolVm: ToolViewModel = viewModel()
            val editorVm: EditorViewModel = viewModel()
            val theme by main.theme.collectAsState()
            val dark = when (theme) { "Dark" -> true; "Light" -> false; else -> isSystemInDarkTheme() }
            AppTheme(dark) { Root(main, toolVm, editorVm) }
        }
    }
}

private class Tab(val route: String, val label: String, val icon: ImageVector)

@Composable
private fun Root(main: MainViewModel, toolVm: ToolViewModel, editorVm: EditorViewModel) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val tabs = listOf(Tab("home", "Home", Icons.Outlined.Home), Tab("pdf", "PDF Tools", Icons.Outlined.PictureAsPdf),
        Tab("image", "Image Tools", Icons.Outlined.Image), Tab("recent", "Recent", Icons.Outlined.History), Tab("settings", "Settings", Icons.Outlined.Settings))

    fun goTab(r: String) = nav.navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
    fun open(t: ToolDef, uris: List<android.net.Uri>) {
        if (t.route == "editor") { uris.firstOrNull()?.let { editorVm.load(it) }; nav.navigate("editor") }
        else { toolVm.open(t, uris); nav.navigate("tool") }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (route in tabs.map { it.route }) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        tabs.forEach { t ->
                            NavigationBarItem(selected = route == t.route, onClick = { goTab(t.route) },
                                icon = { Icon(t.icon, null) }, label = { Text(t.label) })
                        }
                    }
                }
            }
        }
    ) { pad ->
        NavHost(nav, "home", Modifier.padding(pad)) {
            composable("home") { HomeScreen(main, ::open, ::goTab) { goTab("recent") } }
            composable("pdf") { ToolListScreen(true) { open(it, emptyList()) } }
            composable("image") { ToolListScreen(false) { open(it, emptyList()) } }
            composable("recent") { RecentScreen(main) }
            composable("settings") { SettingsScreen(main) }
            composable("tool") { ToolScreen(toolVm) { nav.popBackStack() } }
            composable("editor") { PageEditorScreen(editorVm) { nav.popBackStack() } }
        }
    }
}
