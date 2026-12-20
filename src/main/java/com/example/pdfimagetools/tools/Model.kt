package com.example.pdfimagetools.tools

import android.content.Context
import android.net.Uri
import com.example.pdfimagetools.core.Fx
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.roundToInt

enum class In { PDF, IMAGE }

class Input(val id: Long, val uri: Uri, val name: String, val size: Long, val isPdf: Boolean, val file: File?)

class Result(val files: List<File> = emptyList(), val text: String? = null, val orig: List<Long> = emptyList())

typealias Vis = (Map<String, String>) -> Boolean

sealed class Param {
    abstract val key: String
    abstract val label: String
    abstract val show: Vis
    abstract fun default(): String
}
class PChoice(override val key: String, override val label: String, val options: List<String>,
              val def: String = options.first(), override val show: Vis = { true }) : Param() {
    override fun default() = def
}
class PText(override val key: String, override val label: String, val def: String = "", val number: Boolean = false,
            val secret: Boolean = false, val hint: String = "", override val show: Vis = { true }) : Param() {
    override fun default() = def
}
class PToggle(override val key: String, override val label: String, val def: Boolean = false,
              override val show: Vis = { true }) : Param() {
    override fun default() = def.toString()
}
class PSlider(override val key: String, override val label: String, val min: Float, val max: Float, val def: Float,
              val unit: String = "", override val show: Vis = { true }) : Param() {
    override fun default() = def.toString()
}
/** Optional or required secondary file (watermark logo, signature image). Stores the Uri in [key] and the name in "[key].name". */
class PFile(override val key: String, override val label: String, val mimes: Array<String>,
            override val show: Vis = { true }) : Param() {
    override fun default() = ""
}

class RunCtx(val app: Context, val inputs: List<Input>, private val p: Map<String, String>, val outDir: File,
             private val job: Job?, private val report: (Float) -> Unit) {
    fun s(k: String) = p[k].orEmpty()
    fun i(k: String) = s(k).toFloatOrNull()?.roundToInt() ?: 0
    fun f(k: String) = s(k).toFloatOrNull() ?: 0f
    fun b(k: String) = s(k) == "true"
    fun uri(k: String): Uri? = s(k).takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    fun check() { job?.ensureActive() }
    fun progress(f: Float) = report(f.coerceIn(0f, 1f))
    fun out(stem: String, ext: String) = Fx.uniqueFile(outDir, Fx.sanitize(stem), ext)
}

class ToolDef(
    val id: String, val title: String, val desc: String, val isPdf: Boolean, val input: In,
    val multi: Boolean = false, val reorder: Boolean = false, val params: List<Param> = emptyList(),
    val note: String? = null, val compare: Boolean = false, val action: String = "Process",
    val frequent: Boolean = false, val route: String? = null, val unavailable: String? = null,
    val run: suspend RunCtx.() -> Result = { Result() }
) {
    val implemented get() = unavailable == null
    fun defaults(): Map<String, String> = params.associate { it.key to it.default() }
}
