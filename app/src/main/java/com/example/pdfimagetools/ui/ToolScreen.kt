package com.example.pdfimagetools.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.pdfimagetools.core.Fx
import com.example.pdfimagetools.core.Pdf
import com.example.pdfimagetools.tools.*
import com.example.pdfimagetools.vm.ToolViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(vm: ToolViewModel, onBack: () -> Unit) {
    val t = vm.tool ?: return
    val snack = remember { SnackbarHostState() }
    val actions = rememberFileActions { vm.message = it }
    LaunchedEffect(vm.message) { vm.message?.let { snack.showSnackbar(it); vm.message = null } }
    val ctx = LocalContext.current
    var pickingFor by remember { mutableStateOf<PFile?>(null) }
    val pickAux = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val p = pickingFor
        if (uri != null && p != null) { vm.params[p.key] = uri.toString(); vm.params[p.key + ".name"] = Fx.displayName(ctx, uri) }
    }
    val mimes = if (t.input == In.PDF) arrayOf("application/pdf") else arrayOf("image/*")
    val pickMulti = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.add(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.add(listOf(it)) }
    val res = vm.result

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(title = { Text(t.title) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        },
        bottomBar = {
            if (res == null && t.implemented) Surface(color = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Hairline()
                    Column(Modifier.padding(16.dp)) {
                        if (vm.running) {
                            if (vm.progress <= 0f) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ vm.progress }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(vm::cancel, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text("Cancel") }
                        } else {
                            Button(vm::run, Modifier.fillMaxWidth(), enabled = vm.inputs.isNotEmpty() && !vm.adding, shape = MaterialTheme.shapes.small) { Text(t.action) }
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!t.implemented) {
                Text(t.desc, style = MaterialTheme.typography.bodyLarge)
                Text(t.unavailable!!, color = MaterialTheme.colorScheme.error)
            } else if (res != null) {
                ResultView(vm, res, actions)
            } else {
                Text(t.desc, style = MaterialTheme.typography.bodyLarge)
                t.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                Text(if (t.multi) "Files" else "File", style = MaterialTheme.typography.titleMedium)
                InputList(vm, t.reorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ if (t.multi) pickMulti.launch(mimes) else pickOne.launch(mimes) }, enabled = !vm.running, shape = MaterialTheme.shapes.small) {
                        Text(when { vm.inputs.isEmpty() -> "Select ${if (t.multi) "files" else "file"}"; t.multi -> "Add more files"; else -> "Choose a different file" })
                    }
                    if (vm.adding) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Reading file...") }
                }

                val visible = t.params.filter { it.show(vm.params) }
                if (visible.isNotEmpty()) {
                    Hairline()
                    Text("Options", style = MaterialTheme.typography.titleMedium)
                    visible.forEach { p -> ParamField(p, vm.params) { pf -> pickingFor = pf; pickAux.launch(arrayOf("image/*")) } }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun InputList(vm: ToolViewModel, reorder: Boolean) {
    val rowH = 64.dp
    val rowPx = with(LocalDensity.current) { rowH.toPx() }
    var dragId by remember { mutableLongStateOf(-1L) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val ctx = LocalContext.current
    Column {
        vm.inputs.forEach { inp ->
            key(inp.id) {
                val dragging = dragId == inp.id
                val thumb by produceState<android.graphics.Bitmap?>(null, inp.id) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { if (inp.isPdf) Pdf.thumbnail(inp.file!!, 0, 120) else com.example.pdfimagetools.core.Img.decode(ctx, inp.uri, 120) }.getOrNull()
                    }
                }
                Row(Modifier.fillMaxWidth().height(rowH).zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragY else 0f }
                    .background(if (dragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (reorder && vm.inputs.size > 1) {
                        Box(Modifier.size(40.dp).pointerInput(inp.id) {
                            detectDragGestures(
                                onDragStart = { dragId = inp.id; dragY = 0f },
                                onDragEnd = { dragId = -1L; dragY = 0f },
                                onDragCancel = { dragId = -1L; dragY = 0f }
                            ) { change, amt ->
                                change.consume(); dragY += amt.y
                                val idx = vm.inputs.indexOfFirst { it.id == inp.id }
                                if (dragY > rowPx / 2 && idx < vm.inputs.lastIndex) { vm.move(idx, idx + 1); dragY -= rowPx }
                                else if (dragY < -rowPx / 2 && idx > 0) { vm.move(idx, idx - 1); dragY += rowPx }
                            }
                        }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.DragHandle, "Drag to reorder") }
                    }
                    Thumb(thumb, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(inp.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text(Fx.human(inp.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ vm.remove(inp.id) }, enabled = !vm.running) { Icon(Icons.Filled.Close, "Remove ${inp.name}") }
                }
                Hairline()
            }
        }
    }
}

@Composable
private fun ResultView(vm: ToolViewModel, res: com.example.pdfimagetools.vm.ResultUi, actions: FileActions) {
    var renaming by remember { mutableStateOf(-1) }
    val files = res.files
    Text(if (files.isEmpty()) "Result" else "Finished", style = MaterialTheme.typography.titleLarge)
    if (res.compare && files.isNotEmpty() && res.orig.size == files.size) {
        val o = res.orig.sum(); val n = files.sumOf { it.length() }
        if (o > 0) {
            val pct = ((1.0 - n.toDouble() / o) * 100).toInt()
            Text("${Fx.human(o)} to ${Fx.human(n)}  -  " + if (pct >= 0) "$pct% smaller" else "${-pct}% larger",
                style = MaterialTheme.typography.titleMedium, color = if (pct >= 0) (if (MaterialTheme.colorScheme.background.luminanceDark()) SuccessDark else Success) else MaterialTheme.colorScheme.error)
        }
    }
    res.text?.let {
        SelectionContainer {
            Text(it, Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surface).padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    Column {
        files.forEachIndexed { i, f ->
            Hairline()
            OutputRow(f, res.orig.getOrNull(i).takeIf { res.compare }, actions) { renaming = i }
        }
        if (files.isNotEmpty()) Hairline()
    }
    if (files.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ actions.saveAll(files.toList()) }, shape = MaterialTheme.shapes.small) { Text("Save all to folder") }
            OutlinedButton({ actions.share(files.toList()) }, shape = MaterialTheme.shapes.small) { Text("Share all") }
        }
    }
    if (files.isNotEmpty()) Text("Your original files were not changed. Results are kept in this app until you delete them in Recent Files.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(vm::backToOptions, shape = MaterialTheme.shapes.small) { Text("Back to options") }
    if (renaming >= 0 && renaming < files.size) RenameDialog(files[renaming].name, { renaming = -1 }) { vm.rename(renaming, it) }
}

private fun androidx.compose.ui.graphics.Color.luminanceDark() = this.red + this.green + this.blue < 1.5f
