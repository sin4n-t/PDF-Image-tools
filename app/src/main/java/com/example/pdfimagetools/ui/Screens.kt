package com.example.pdfimagetools.ui

import android.net.Uri
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pdfimagetools.core.Fx
import com.example.pdfimagetools.data.HistoryItem
import com.example.pdfimagetools.tools.*
import com.example.pdfimagetools.vm.MainViewModel
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(main: MainViewModel, openTool: (ToolDef, List<Uri>) -> Unit, goTab: (String) -> Unit, goRecent: () -> Unit) {
    val ctx = LocalContext.current
    var picked by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) picked = it }
    val history by main.history.collectAsState()
    val snack = remember { SnackbarHostState() }
    val actions = rememberFileActions { main.message = it }
    LaunchedEffect(main.message) { main.message?.let { snack.showSnackbar(it); main.message = null } }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            Column {
                Text("PDF & Image Tools", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text("Compress, convert, resize, and edit your files.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(16.dp)) {
                Text("Select files", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Choose PDFs or images, then pick what to do with them. Files are processed on this device and are never uploaded.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Button({ picker.launch(arrayOf("application/pdf", "image/*")) }, shape = MaterialTheme.shapes.small) { Text("Select files") }
            }
        }
        item { Text("Frequently used", style = MaterialTheme.typography.titleMedium) }
        items(Tools.all.filter { it.frequent && it.implemented }.chunked(2)) { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { t -> ToolTile(t, Modifier.weight(1f).fillMaxHeight()) { openTool(t, emptyList()) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent files", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (history.isNotEmpty()) TextButton(goRecent) { Text("View all") }
                }
                if (history.isEmpty()) Text("Files you process appear here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                history.take(3).forEach { h -> Hairline(); HistoryRow(h, actions, null, null) }
            }
        }
        item {
            Column {
                Text("All tools", style = MaterialTheme.typography.titleMedium)
                Hairline()
                NavRow("PDF tools", "${Tools.all.count { it.isPdf }} tools") { goTab("pdf") }
                Hairline()
                NavRow("Image tools", "${Tools.all.count { !it.isPdf }} tools") { goTab("image") }
                Hairline()
            }
        }
        item { SnackbarHost(snack) }
    }

    if (picked.isNotEmpty()) {
        val kinds = picked.map { Fx.isPdf(ctx, it, Fx.displayName(ctx, it)) }
        val allPdf = kinds.all { it }; val allImg = kinds.none { it }
        AlertDialog(onDismissRequest = { picked = emptyList() },
            title = { Text("${picked.size} file${if (picked.size > 1) "s" else ""} selected") },
            text = {
                if (!allPdf && !allImg) Text("Select either PDFs or images, not both.")
                else {
                    val tools = Tools.all.filter { it.implemented && ((allPdf && it.input == In.PDF) || (allImg && it.input == In.IMAGE)) &&
                        (it.multi || picked.size == 1) }
                    LazyColumn { items(tools) { t ->
                        Column(Modifier.fillMaxWidth().clickable { val u = picked; picked = emptyList(); openTool(t, u) }.padding(vertical = 10.dp)) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            Text(t.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } }
                }
            },
            confirmButton = {}, dismissButton = { TextButton({ picked = emptyList() }) { Text("Cancel") } })
    }
}

@Composable
private fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToolListScreen(pdf: Boolean, openTool: (ToolDef) -> Unit) {
    val tools = Tools.all.filter { it.isPdf == pdf }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text(if (pdf) "PDF Tools" else "Image Tools", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
        }
        items(tools) { t ->
            Hairline()
            Column(Modifier.fillMaxWidth().then(if (t.implemented) Modifier.clickable { openTool(t) } else Modifier).padding(vertical = 14.dp)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium,
                    color = if (t.implemented) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!t.implemented) Text(t.unavailable!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        item { Hairline() }
    }
}

@Composable
fun HistoryRow(h: HistoryItem, actions: FileActions, onDelete: ((HistoryItem) -> Unit)?, onRename: ((HistoryItem) -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    val f = File(h.path)
    val thumb by fileThumb(f, 120)
    Row(Modifier.fillMaxWidth().clickable { actions.open(f) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumb(thumb, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            val type = when { h.mime == "application/pdf" -> "PDF"; h.mime.startsWith("image/") -> Fx.ext(h.name).uppercase(); else -> Fx.ext(h.name).uppercase() }
            Text("$type  |  ${Fx.human(h.size)}  |  ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(h.time))}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(h.tool, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More actions for ${h.name}") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Open") }, { menu = false; actions.open(f) })
                DropdownMenuItem({ Text("Share") }, { menu = false; actions.share(listOf(f)) })
                DropdownMenuItem({ Text("Save a copy") }, { menu = false; actions.save(f) })
                if (onRename != null) DropdownMenuItem({ Text("Rename") }, { menu = false; onRename(h) })
                if (onDelete != null) DropdownMenuItem({ Text("Delete") }, { menu = false; onDelete(h) })
            }
        }
    }
}

@Composable
fun RecentScreen(main: MainViewModel) {
    val ctx = LocalContext.current
    val history by main.history.collectAsState()
    val snack = remember { SnackbarHostState() }
    val actions = rememberFileActions { main.message = it }
    LaunchedEffect(main.message) { main.message?.let { snack.showSnackbar(it); main.message = null } }
    var toDelete by remember { mutableStateOf<HistoryItem?>(null) }
    var toRename by remember { mutableStateOf<HistoryItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val used = remember(history) { Fx.dirSize(Fx.outRoot(ctx)) }
    val free = remember(history) { runCatching { StatFs(ctx.filesDir.absolutePath).availableBytes }.getOrDefault(0L) }

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item {
                Text("Recent Files", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text("Used by this app: ${Fx.human(used)}.  Free on device: ${Fx.human(free)}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (history.isNotEmpty()) TextButton({ confirmClear = true }) { Text("Clear history", color = MaterialTheme.colorScheme.error) }
                if (history.isEmpty()) Text("Nothing here yet. Files you process are listed here.", style = MaterialTheme.typography.bodyLarge)
            }
            items(history, key = { it.id }) { h -> Hairline(); HistoryRow(h, actions, { toDelete = it }, { toRename = it }) }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }
    toDelete?.let { ConfirmDialog("Delete file?", "\"${it.name}\" will be removed from this app. Copies you saved elsewhere are not affected.", "Delete", { toDelete = null }) { main.delete(it) } }
    toRename?.let { RenameDialog(it.name, { toRename = null }) { n -> main.rename(it, n) } }
    if (confirmClear) ConfirmDialog("Clear history?", "This removes the list and deletes the processed copies stored by this app. Files you saved elsewhere are not affected.", "Clear", { confirmClear = false }) { main.clear() }
}

@Composable
fun SettingsScreen(main: MainViewModel) {
    val theme by main.theme.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Column {
            listOf("System", "Light", "Dark").forEach { o ->
                Row(Modifier.fillMaxWidth().selectable(theme == o, onClick = { main.setTheme(o) }, role = Role.RadioButton).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(theme == o, null); Spacer(Modifier.width(12.dp)); Text(o, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Hairline()
        Text("Privacy", style = MaterialTheme.typography.titleMedium)
        Text("All processing happens on this device. The app has no internet permission, no account, no analytics and no ads.", style = MaterialTheme.typography.bodyMedium)
        Text("Storage", style = MaterialTheme.typography.titleMedium)
        Text("Results are kept in the app's private storage until you save them with the Save button, which uses the system file picker. Original files are never modified.", style = MaterialTheme.typography.bodyMedium)
    }
}
