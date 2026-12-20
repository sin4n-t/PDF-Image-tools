package com.example.pdfimagetools.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import com.example.pdfimagetools.core.Fx
import com.example.pdfimagetools.core.Img
import com.example.pdfimagetools.core.Pdf
import com.example.pdfimagetools.core.Share
import com.example.pdfimagetools.tools.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun Hairline() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)

@Composable
fun Thumb(bmp: Bitmap?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
fun fileThumb(file: File, px: Int): State<Bitmap?> = produceState<Bitmap?>(null, file.absolutePath) {
    value = withContext(Dispatchers.IO) {
        runCatching { if (file.extension.equals("pdf", true)) Pdf.thumbnail(file, 0, px) else if (Fx.mimeOf(file).startsWith("image/")) Img.decodeFile(file, px) else null }.getOrNull()
    }
}

@Composable
fun ToolTile(t: ToolDef, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
        .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
        .clickable(onClick = onClick).padding(16.dp)) {
        Text(t.title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(t.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DropdownField(label: String, value: String, options: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                .clickable { open = true }.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onSelect(o); open = false }) }
            }
        }
    }
}

@Composable
fun ParamField(p: Param, params: MutableMap<String, String>, pickFile: (PFile) -> Unit) {
    val v = params[p.key].orEmpty()
    when (p) {
        is PChoice -> DropdownField(p.label, v, p.options) { params[p.key] = it }
        is PText -> OutlinedTextField(v, { params[p.key] = it }, Modifier.fillMaxWidth(), label = { Text(p.label) },
            singleLine = true, shape = MaterialTheme.shapes.small,
            placeholder = if (p.hint.isNotEmpty()) ({ Text(p.hint) }) else null,
            supportingText = if (p.hint.isNotEmpty() && v.isNotEmpty()) ({ Text(p.hint) }) else null,
            visualTransformation = if (p.secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (p.number) KeyboardType.Number else if (p.secret) KeyboardType.Password else KeyboardType.Text))
        is PToggle -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(p.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(v == "true", { params[p.key] = it.toString() })
        }
        is PSlider -> Column {
            val x = v.toFloatOrNull() ?: p.def
            Text("${p.label}: ${x.toInt()}${p.unit}", style = MaterialTheme.typography.bodyMedium)
            Slider(x, { params[p.key] = it.toInt().toString() }, valueRange = p.min..p.max)
        }
        is PFile -> Column {
            Text(p.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ pickFile(p) }, shape = MaterialTheme.shapes.small) { Text("Choose image") }
                Spacer(Modifier.width(12.dp))
                Text(params[p.key + ".name"].takeUnless { it.isNullOrEmpty() } ?: "None selected", Modifier.weight(1f), maxLines = 1)
                if (v.isNotEmpty()) TextButton({ params[p.key] = ""; params[p.key + ".name"] = "" }) { Text("Clear") }
            }
        }
    }
}

@Composable
fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Rename file") },
        text = { OutlinedTextField(t, { t = it }, singleLine = true, shape = MaterialTheme.shapes.small) },
        confirmButton = { TextButton({ if (t.isNotBlank()) onConfirm(t); onDismiss() }) { Text("Rename") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** Save to a user-chosen location (system picker), share and open. Nothing is written outside the app without the picker. */
class FileActions(val save: (File) -> Unit, val saveAll: (List<File>) -> Unit, val share: (List<File>) -> Unit, val open: (File) -> Unit)

private class CreateAnyDocument : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>) =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.first).putExtra(Intent.EXTRA_TITLE, input.second)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent.takeIf { resultCode == Activity.RESULT_OK }?.data
}

@Composable
fun rememberFileActions(onMessage: (String) -> Unit): FileActions {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var single by remember { mutableStateOf<File?>(null) }
    var many by remember { mutableStateOf<List<File>>(emptyList()) }
    val msg by rememberUpdatedState(onMessage)
    val create = rememberLauncherForActivityResult(CreateAnyDocument()) { uri ->
        val f = single
        if (uri != null && f != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { Share.copyTo(ctx, f, uri) } }
                .onSuccess { msg("Saved ${f.name}") }.onFailure { msg("Could not save: ${it.message}") }
        }
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { Share.copyToTree(ctx, many, uri) } }
                .onSuccess { msg("Saved $it files") }.onFailure { msg("Could not save: ${it.message}") }
        }
    }
    return remember {
        FileActions(
            save = { single = it; create.launch(Fx.mimeOf(it) to it.name) },
            saveAll = { many = it; tree.launch(null) },
            share = { runCatching { Share.share(ctx, it) }.onFailure { e -> msg("Could not share: ${e.message}") } },
            open = { if (!Share.open(ctx, it)) msg("No app is installed that can open this file type.") }
        )
    }
}

/** One output file: preview, name, size, and Save / Share / Open / Rename. */
@Composable
fun OutputRow(file: File, orig: Long?, actions: FileActions, onRename: (() -> Unit)?) {
    val thumb by fileThumb(file, 200)
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Thumb(thumb, 72.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            val size = file.length()
            val extra = if (orig != null && orig > 0) {
                val pct = ((1.0 - size.toDouble() / orig) * 100).toInt()
                "  (was ${Fx.human(orig)}, " + if (pct >= 0) "$pct% smaller)" else "${-pct}% larger)"
            } else ""
            Text(Fx.human(size) + extra, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                val pad = PaddingValues(horizontal = 8.dp)
                TextButton({ actions.save(file) }, contentPadding = pad) { Text("Save") }
                TextButton({ actions.share(listOf(file)) }, contentPadding = pad) { Text("Share") }
                TextButton({ actions.open(file) }, contentPadding = pad) { Text("Open") }
                if (onRename != null) TextButton(onRename, contentPadding = pad) { Text("Rename") }
            }
        }
    }
}
