package com.example.pdfimagetools.vm

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pdfimagetools.App
import com.example.pdfimagetools.core.Fx
import com.example.pdfimagetools.core.Pdf
import com.example.pdfimagetools.data.HistoryItem
import com.example.pdfimagetools.tools.*
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

private fun friendly(e: Throwable): String = when (e) {
    is OutOfMemoryError -> "Not enough memory for this file. Try a smaller file or fewer files at once."
    is SecurityException -> "Android denied access to the file. Please select it again."
    else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong (${e.javaClass.simpleName})."
}

class ResultUi(val files: SnapshotStateList<File>, val orig: List<Long>, val text: String?, val compare: Boolean)

/** App-wide: theme preference and processing history. */
class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = (app as App).db.history()
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val theme = MutableStateFlow(prefs.getString("theme", "System") ?: "System")
    val history: StateFlow<List<HistoryItem>> = dao.all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var message by mutableStateOf<String?>(null)

    init { viewModelScope.launch(Dispatchers.IO) { dao.list().filter { !File(it.path).exists() }.forEach { dao.delete(it.id) } } }

    fun setTheme(t: String) { theme.value = t; prefs.edit().putString("theme", t).apply() }

    fun delete(item: HistoryItem) = viewModelScope.launch(Dispatchers.IO) { File(item.path).delete(); dao.delete(item.id) }

    fun clear() = viewModelScope.launch(Dispatchers.IO) {
        Fx.outRoot(app).listFiles()?.forEach { it.deleteRecursively() }
        dao.clear()
    }

    fun rename(item: HistoryItem, newName: String) = viewModelScope.launch(Dispatchers.IO) {
        val old = File(item.path)
        val clean = Fx.sanitize(newName)
        val ext = old.extension
        val name = if (ext.isEmpty() || clean.endsWith(".$ext", true)) clean else "$clean.$ext"
        val dest = File(old.parentFile, name)
        if (dest.exists() && dest != old) { message = "A file with that name already exists."; return@launch }
        if (old.renameTo(dest)) dao.rename(item.id, name, dest.absolutePath) else message = "Could not rename the file."
    }
}

class ToolViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = (app as App).db.history()
    var tool by mutableStateOf<ToolDef?>(null); private set
    val inputs = mutableStateListOf<Input>()
    val params = mutableStateMapOf<String, String>()
    var adding by mutableStateOf(false); private set
    var running by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<ResultUi?>(null); private set
    var message by mutableStateOf<String?>(null)
    private var job: Job? = null
    private var nextId = 1L

    fun open(t: ToolDef, uris: List<Uri> = emptyList()) {
        job?.cancel()
        tool = t; inputs.clear(); params.clear(); params.putAll(t.defaults())
        result = null; error = null; running = false; progress = 0f
        Fx.inCache(app).listFiles()?.forEach { it.delete() }
        if (uris.isNotEmpty()) add(uris)
    }

    fun add(uris: List<Uri>) {
        val t = tool ?: return
        viewModelScope.launch {
            adding = true; error = null
            try {
                val list = withContext(Dispatchers.IO) {
                    uris.map { u ->
                        val name = Fx.displayName(app, u)
                        val pdf = Fx.isPdf(app, u, name)
                        val id = nextId++
                        val file = if (pdf) File(Fx.inCache(app), "${id}_${Fx.sanitize(name)}").also { Fx.copyUri(app, u, it) } else null
                        Input(id, u, name, Fx.sizeOf(app, u).takeIf { it > 0 } ?: file?.length() ?: 0L, pdf, file)
                    }
                }
                val ok = list.filter { it.isPdf == (t.input == In.PDF) }
                if (ok.size < list.size) error = "Some files were skipped: this tool needs ${if (t.input == In.PDF) "PDF" else "image"} files."
                if (!t.multi) inputs.clear()
                inputs.addAll(if (t.multi) ok else ok.take(1))
            } catch (e: Throwable) { error = friendly(e) } finally { adding = false }
        }
    }

    fun remove(id: Long) { inputs.removeAll { it.id == id } }
    fun move(from: Int, to: Int) { if (from in inputs.indices && to in inputs.indices) inputs.add(to, inputs.removeAt(from)) }

    fun run() {
        val t = tool ?: return
        if (inputs.isEmpty()) { error = "Select a file first."; return }
        val snapshot = inputs.toList(); val p = params.toMap()
        job = viewModelScope.launch {
            running = true; error = null; result = null; progress = 0f
            try {
                val res = withContext(Dispatchers.Default) {
                    val ctx = RunCtx(app, snapshot, p, Fx.outDir(app, t.id), coroutineContext[Job]) { progress = it }
                    t.run(ctx)
                }
                if (res.files.isNotEmpty()) {
                    dao.insert(res.files.map { HistoryItem(name = it.name, path = it.absolutePath, mime = Fx.mimeOf(it),
                        size = it.length(), time = System.currentTimeMillis(), tool = t.title) })
                }
                result = ResultUi(res.files.toMutableStateList(), res.orig, res.text, t.compare)
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) { error = friendly(e) } finally { running = false }
        }
    }

    fun cancel() { job?.cancel(); running = false; message = "Cancelled." }
    fun backToOptions() { result = null }

    fun rename(index: Int, newName: String) {
        val r = result ?: return
        val old = r.files[index]
        val clean = Fx.sanitize(newName); val ext = old.extension
        val name = if (clean.endsWith(".$ext", true)) clean else "$clean.$ext"
        val dest = File(old.parentFile, name)
        if (dest.exists() && dest != old) { message = "A file with that name already exists."; return }
        if (old.renameTo(dest)) {
            r.files[index] = dest
            viewModelScope.launch(Dispatchers.IO) { dao.renameByPath(old.absolutePath, name, dest.absolutePath) }
        } else message = "Could not rename the file."
    }
}

data class PItem(val id: Long, val src: Int, val page: Int, val rot: Int)

class EditorViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = (app as App).db.history()
    private val sources = mutableListOf<File>()
    val items = mutableStateListOf<PItem>()
    val selected = mutableStateListOf<Long>()
    var title by mutableStateOf("document"); private set
    var loaded by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var exported by mutableStateOf<File?>(null)
    var canUndo by mutableStateOf(false); private set
    private var nextId = 1L
    private var fileNo = 0
    private val undo = ArrayDeque<List<PItem>>()
    private val renderers = HashMap<Int, Pair<PdfRenderer, ParcelFileDescriptor>>()
    private val lock = Mutex()
    private val cache = LruCache<String, Bitmap>(60)

    private fun newSource(): File = File(Fx.editorCache(app), "ed_${fileNo++}.pdf")

    private fun closeRenderers() { renderers.values.forEach { runCatching { it.first.close(); it.second.close() } }; renderers.clear() }

    fun load(uri: Uri) {
        viewModelScope.launch {
            busy = true; error = null
            try {
                withContext(Dispatchers.IO) { lock.withLock { closeRenderers() } }
                val (f, n, name) = withContext(Dispatchers.IO) {
                    Fx.editorCache(app).listFiles()?.forEach { it.delete() }
                    fileNo = 0
                    val name = Fx.displayName(app, uri)
                    val f = newSource(); Fx.copyUri(app, uri, f)
                    Triple(f, Pdf.pageCount(f), name)
                }
                sources.clear(); sources.add(f); cache.evictAll(); undo.clear(); canUndo = false
                items.clear(); selected.clear(); exported = null
                items.addAll((0 until n).map { PItem(nextId++, 0, it, 0) })
                title = Fx.stem(name); loaded = true
            } catch (e: Throwable) { error = friendly(e) } finally { busy = false }
        }
    }

    private fun push() { undo.addLast(items.toList()); if (undo.size > 30) undo.removeFirst(); canUndo = true }
    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        items.clear(); items.addAll(prev); selected.retainAll(prev.map { it.id }.toSet()); canUndo = undo.isNotEmpty()
    }

    fun toggle(id: Long) { if (!selected.remove(id)) selected.add(id) }
    fun selectAll() { selected.clear(); selected.addAll(items.map { it.id }) }
    fun clearSelection() = selected.clear()

    private fun selIdx() = items.indices.filter { items[it].id in selected }
    private fun insertIndex(after: Boolean): Int { val s = selIdx(); return if (s.isEmpty()) items.size else if (after) s.last() + 1 else s.first() }

    fun deleteSelected() { if (selected.isEmpty()) return; push(); items.removeAll { it.id in selected }; selected.clear() }
    fun rotate(delta: Int) { if (selected.isEmpty()) return; push(); selIdx().forEach { items[it] = items[it].copy(rot = ((items[it].rot + delta) % 360 + 360) % 360) } }
    fun duplicate() {
        if (selected.isEmpty()) return; push()
        for (i in selIdx().reversed()) items.add(i + 1, items[i].copy(id = nextId++))
        selected.clear()
    }
    fun move(dir: Int) {
        if (selected.isEmpty()) return; push()
        val idx = if (dir < 0) selIdx() else selIdx().reversed()
        for (i in idx) { val j = i + dir; if (j in items.indices && items[j].id !in selected) { val t = items[i]; items[i] = items[j]; items[j] = t } }
    }
    fun addBlank(after: Boolean) { push(); items.add(insertIndex(after), PItem(nextId++, -1, 0, 0)) }

    fun insertPdf(uri: Uri, after: Boolean) {
        viewModelScope.launch {
            busy = true; error = null
            try {
                val (f, n) = withContext(Dispatchers.IO) { val f = newSource(); Fx.copyUri(app, uri, f); f to Pdf.pageCount(f) }
                push(); sources.add(f)
                items.addAll(insertIndex(after), (0 until n).map { PItem(nextId++, sources.size - 1, it, 0) })
            } catch (e: Throwable) { error = friendly(e) } finally { busy = false }
        }
    }

    fun insertImage(uri: Uri, after: Boolean) {
        viewModelScope.launch {
            busy = true; error = null
            try {
                val f = withContext(Dispatchers.IO) {
                    newSource().also { Pdf.imagesToPdf(app, listOf(uri), it, "A4", 0f, 0f, "Auto", 0f, "Fit", "Center", 90, {}, {}) }
                }
                push(); sources.add(f)
                items.add(insertIndex(after), PItem(nextId++, sources.size - 1, 0, 0))
            } catch (e: Throwable) { error = friendly(e) } finally { busy = false }
        }
    }

    suspend fun thumb(src: Int, page: Int): Bitmap? {
        if (src < 0) return null
        val key = "$src:$page"
        cache.get(key)?.let { return it }
        return lock.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val (r, _) = renderers.getOrPut(src) {
                        val pfd = ParcelFileDescriptor.open(sources[src], ParcelFileDescriptor.MODE_READ_ONLY)
                        PdfRenderer(pfd) to pfd
                    }
                    r.openPage(page).use { p ->
                        val h = (260 * p.height / p.width.toFloat()).toInt().coerceAtLeast(1)
                        val b = Bitmap.createBitmap(260, h, Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
                    }
                }.getOrNull()?.also { cache.put(key, it) }
            }
        }
    }

    fun export(name: String) {
        val snapshot = items.toList()
        viewModelScope.launch {
            busy = true; error = null
            try {
                val f = withContext(Dispatchers.IO) { doExport(snapshot, name) }
                dao.insert(listOf(HistoryItem(name = f.name, path = f.absolutePath, mime = "application/pdf", size = f.length(),
                    time = System.currentTimeMillis(), tool = "Page editor")))
                exported = f
            } catch (e: Throwable) { error = friendly(e) } finally { busy = false }
        }
    }

    private fun doExport(list: List<PItem>, name: String): File {
        if (list.isEmpty()) throw IllegalStateException("The document has no pages. Undo a deletion or add a page first.")
        val dest = Fx.uniqueFile(Fx.outDir(app, "page_editor"), Fx.sanitize(name.ifBlank { "edited" }), "pdf")
        val docs = HashMap<Int, PDDocument>()
        fun docOf(s: Int) = docs.getOrPut(s) { PDDocument.load(sources[s], MemoryUsageSetting.setupTempFileOnly()) }
        try {
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
                val ref = list.firstOrNull { it.src >= 0 }?.let { docOf(it.src).getPage(it.page).mediaBox } ?: PDRectangle.A4
                for (it in list) {
                    if (it.src < 0) out.addPage(PDPage(PDRectangle(ref.width, ref.height)))
                    else {
                        val pg = out.importPage(docOf(it.src).getPage(it.page))
                        pg.rotation = ((pg.rotation + it.rot) % 360 + 360) % 360
                    }
                }
                out.save(dest)
            }
        } finally { docs.values.forEach { runCatching { it.close() } } }
        return dest
    }

    override fun onCleared() { runBlocking { lock.withLock { closeRenderers() } } }
}
