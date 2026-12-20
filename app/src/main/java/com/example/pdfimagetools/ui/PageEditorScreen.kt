package com.example.pdfimagetools.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.pdfimagetools.vm.EditorViewModel
import com.example.pdfimagetools.vm.PItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageEditorScreen(vm: EditorViewModel, onBack: () -> Unit) {
    val snack = remember { SnackbarHostState() }
    var msg by remember { mutableStateOf<String?>(null) }
    val actions = rememberFileActions { msg = it }
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); msg = null } }
    LaunchedEffect(vm.error) { vm.error?.let { snack.showSnackbar(it); vm.error = null } }
    var insertAfter by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    val pickMain = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.load(it) }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.insertPdf(it, insertAfter) }
    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.insertImage(it, insertAfter) }
    val has = vm.selected.isNotEmpty()

    Scaffold(
        snackbarHost = { SnackbarHost(snack) }, containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(title = { Text("Page editor") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (vm.loaded) { TextButton(vm::undo, enabled = vm.canUndo) { Text("Undo") }; TextButton({ exportDialog = true }, enabled = !vm.busy) { Text("Export") } } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!vm.loaded) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Open a PDF to add, delete, rotate, duplicate and reorder its pages.", style = MaterialTheme.typography.bodyLarge)
                    Button({ pickMain.launch(arrayOf("application/pdf")) }, shape = MaterialTheme.shapes.small) { Text("Select PDF") }
                }
                return@Column
            }
            vm.exported?.let { f ->
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text("Exported", style = MaterialTheme.typography.titleMedium)
                    OutputRow(f, null, actions, null)
                    Hairline()
                }
            }
            Text(if (has) "${vm.selected.size} of ${vm.items.size} selected" else "${vm.items.size} pages. Tap pages to select them.",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                TextButton({ vm.rotate(-90) }, enabled = has) { Text("Rotate left") }
                TextButton({ vm.rotate(90) }, enabled = has) { Text("Rotate right") }
                TextButton(vm::duplicate, enabled = has) { Text("Duplicate") }
                TextButton({ vm.move(-1) }, enabled = has) { Text("Move earlier") }
                TextButton({ vm.move(1) }, enabled = has) { Text("Move later") }
                TextButton(vm::deleteSelected, enabled = has) { Text("Delete", color = if (has) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                Box {
                    TextButton({ menu = true }) { Text("Insert") }
                    DropdownMenu(menu, { menu = false }) {
                        val hint = if (has) "selected page" else "end"
                        DropdownMenuItem({ Text("Blank page before ($hint)") }, { menu = false; vm.addBlank(false) })
                        DropdownMenuItem({ Text("Blank page after ($hint)") }, { menu = false; vm.addBlank(true) })
                        DropdownMenuItem({ Text("Pages from a PDF, before") }, { menu = false; insertAfter = false; pickPdf.launch(arrayOf("application/pdf")) })
                        DropdownMenuItem({ Text("Pages from a PDF, after") }, { menu = false; insertAfter = true; pickPdf.launch(arrayOf("application/pdf")) })
                        DropdownMenuItem({ Text("Image as a page, before") }, { menu = false; insertAfter = false; pickImg.launch(arrayOf("image/*")) })
                        DropdownMenuItem({ Text("Image as a page, after") }, { menu = false; insertAfter = true; pickImg.launch(arrayOf("image/*")) })
                    }
                }
                TextButton({ if (vm.selected.size == vm.items.size) vm.clearSelection() else vm.selectAll() }) { Text(if (vm.selected.size == vm.items.size) "Select none" else "Select all") }
            }
            Hairline()
            LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(vm.items.toList(), key = { it.id }) { it -> PageCell(vm, it, vm.items.indexOf(it) + 1, it.id in vm.selected) }
            }
        }
    }

    if (exportDialog) {
        var name by remember { mutableStateOf(vm.title + "_edited") }
        AlertDialog(onDismissRequest = { exportDialog = false }, title = { Text("Export as new PDF") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("File name") }, singleLine = true, shape = MaterialTheme.shapes.small) },
            confirmButton = { TextButton({ exportDialog = false; vm.export(name) }) { Text("Export") } },
            dismissButton = { TextButton({ exportDialog = false }) { Text("Cancel") } })
    }
}

@Composable
private fun PageCell(vm: EditorViewModel, it: PItem, number: Int, selected: Boolean) {
    val thumb by produceState<android.graphics.Bitmap?>(null, it.src, it.page) { value = vm.thumb(it.src, it.page) }
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.clickable { vm.toggle(it.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f)
            .border(if (selected) 3.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .background(androidx.compose.ui.graphics.Color.White).clipToBounds(), contentAlignment = Alignment.Center) {
            val b = thumb
            if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, Modifier.fillMaxSize().rotate(it.rot.toFloat()), contentScale = ContentScale.Fit)
            else if (it.src < 0) Text("Blank", color = androidx.compose.ui.graphics.Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        Text("$number" + if (it.rot != 0) "  (${it.rot}°)" else "", style = MaterialTheme.typography.bodySmall,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
