package com.example.pdfimagetools.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object Pdf {
    val POSITIONS = listOf("Top left", "Top center", "Top right", "Center", "Bottom left", "Bottom center", "Bottom right")
    private val SIZES = mapOf("A4" to (595f to 842f), "A3" to (842f to 1191f), "Letter" to (612f to 792f), "Legal" to (612f to 1008f))
    private fun mem() = MemoryUsageSetting.setupTempFileOnly()

    /** Position of a w x h element inside a W x H area. Returns top-left (bottomOrigin=false) or bottom-left (true). */
    fun anchor(pos: String, W: Float, H: Float, w: Float, h: Float, margin: Float, bottomOrigin: Boolean): Pair<Float, Float> {
        val x = when { pos.endsWith("left") -> margin; pos.endsWith("right") -> W - margin - w; else -> (W - w) / 2 }
        val yTop = when { pos.startsWith("Top") -> margin; pos.startsWith("Bottom") -> H - margin - h; else -> (H - h) / 2 }
        return x to (if (bottomOrigin) H - yTop - h else yTop)
    }

    fun rgb(name: String) = when (name) {
        "Red" -> Triple(200, 30, 30); "Blue" -> Triple(30, 60, 200); "Gray" -> Triple(110, 110, 110)
        "Green" -> Triple(25, 120, 70); "White" -> Triple(255, 255, 255); else -> Triple(0, 0, 0)
    }

    fun parsePages(spec: String, total: Int): List<Int> {
        val s = spec.trim().lowercase()
        if (s.isEmpty() || s == "all") return (0 until total).toList()
        val out = LinkedHashSet<Int>()
        for (part in s.split(',')) {
            val p = part.trim()
            if (p.isEmpty()) continue
            if ('-' in p) {
                val bits = p.split('-', limit = 2).map { it.trim() }
                val from = if (bits[0].isEmpty()) 1 else bits[0].toIntOrNull() ?: throw IllegalArgumentException("Invalid page range \"$p\"")
                val to = if (bits[1].isEmpty()) total else bits[1].toIntOrNull() ?: throw IllegalArgumentException("Invalid page range \"$p\"")
                if (from < 1 || to > total || from > to) throw IllegalArgumentException("Page range \"$p\" is outside 1-$total")
                for (i in from..to) out.add(i - 1)
            } else {
                val n = p.toIntOrNull() ?: throw IllegalArgumentException("Invalid page number \"$p\"")
                if (n !in 1..total) throw IllegalArgumentException("Page $n is outside 1-$total")
                out.add(n - 1)
            }
        }
        if (out.isEmpty()) throw IllegalArgumentException("No pages selected")
        return out.toList()
    }

    // ---------- rendering ----------
    fun <T> withRenderer(file: File, block: (PdfRenderer) -> T): T {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            return PdfRenderer(pfd).use(block)
        } catch (e: SecurityException) {
            throw IllegalStateException("\"${file.name.substringAfter('_')}\" is password protected. Remove the password first.")
        } finally {
            runCatching { pfd.close() }
        }
    }

    fun pageCount(file: File): Int = withRenderer(file) { it.pageCount }

    fun renderPage(r: PdfRenderer, index: Int, dpi: Float, maxPixels: Long = 36_000_000L): Bitmap =
        r.openPage(index).use { p ->
            var s = dpi / 72f
            val px = p.width.toDouble() * s * p.height * s
            if (px > maxPixels) s *= sqrt(maxPixels / px).toFloat()
            val b = Bitmap.createBitmap(max(1, (p.width * s).toInt()), max(1, (p.height * s).toInt()), Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            b
        }

    fun thumbnail(file: File, page: Int, widthPx: Int): Bitmap? = runCatching {
        withRenderer(file) { r ->
            r.openPage(page).use { p ->
                val h = max(1, (widthPx * p.height / p.width.toFloat()).toInt())
                val b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b
            }
        }
    }.getOrNull()

    // ---------- compression (re-renders pages as JPEG images) ----------
    fun compress(src: File, dest: File, dpi: Int, quality: Int, check: () -> Unit, prog: (Float) -> Unit) {
        withRenderer(src) { r ->
            PDDocument(mem()).use { doc ->
                val n = r.pageCount
                for (i in 0 until n) {
                    check(); prog(i / n.toFloat())
                    val bmp = renderPage(r, i, dpi.toFloat())
                    val (pw, ph) = r.openPage(i).use { it.width.toFloat() to it.height.toFloat() }
                    val page = PDPage(PDRectangle(pw, ph)); doc.addPage(page)
                    val img = JPEGFactory.createFromImage(doc, bmp, quality / 100f)
                    PDPageContentStream(doc, page).use { it.drawImage(img, 0f, 0f, pw, ph) }
                    bmp.recycle()
                }
                doc.save(dest)
            }
        }
    }

    /** Tries progressively stronger settings until the file fits. Returns a note if the target was not reached. */
    fun compressToTarget(src: File, dest: File, target: Long, check: () -> Unit, prog: (Float) -> Unit): String? {
        val ladder = listOf(150 to 80, 120 to 70, 100 to 60, 85 to 50, 72 to 45, 60 to 35, 50 to 30, 40 to 25)
        for ((k, s) in ladder.withIndex()) {
            compress(src, dest, s.first, s.second, check) { prog((k + it) / ladder.size) }
            if (dest.length() <= target) return null
        }
        return "Target of ${Fx.human(target)} not reached; this is the smallest result (${Fx.human(dest.length())})."
    }

    // ---------- structure ----------
    fun merge(files: List<File>, dest: File) {
        val m = PDFMergerUtility()
        files.forEach { m.addSource(it) }
        m.destinationFileName = dest.absolutePath
        try { m.mergeDocuments(mem()) } catch (e: InvalidPasswordException) {
            throw IllegalStateException("One of the documents is password protected. Remove the password first.")
        }
    }

    private inline fun <T> loadDoc(src: File, password: String = "", block: (PDDocument) -> T): T {
        val d = try { PDDocument.load(src, password, mem()) } catch (e: InvalidPasswordException) {
            throw IllegalStateException(if (password.isEmpty()) "This PDF is password protected." else "Incorrect password.")
        } catch (e: IOException) {
            throw IllegalStateException("The PDF could not be read. It may be damaged (try the Repair tool).")
        }
        return d.use(block)
    }

    fun splitInto(src: File, groups: List<List<Int>>, dests: List<File>, check: () -> Unit, prog: (Float) -> Unit) {
        loadDoc(src) { s ->
            groups.forEachIndexed { k, g ->
                check(); prog(k / groups.size.toFloat())
                PDDocument(mem()).use { d -> g.forEach { d.importPage(s.getPage(it)) }; d.save(dests[k]) }
            }
        }
    }

    fun rotate(src: File, dest: File, pages: String, deg: Int) = loadDoc(src) { d ->
        parsePages(pages, d.numberOfPages).forEach { val pg = d.getPage(it); pg.rotation = ((pg.rotation + deg) % 360 + 360) % 360 }
        d.save(dest)
    }

    fun protect(src: File, dest: File, password: String, allowPrint: Boolean, allowCopy: Boolean) = loadDoc(src) { d ->
        val ap = AccessPermission()
        ap.setCanPrint(allowPrint); ap.setCanExtractContent(allowCopy)
        val spp = StandardProtectionPolicy(password + "_owner", password, ap)
        spp.setEncryptionKeyLength(128)
        d.protect(spp)
        d.save(dest)
    }

    fun unlock(src: File, dest: File, password: String) = loadDoc(src, password) { d ->
        d.setAllSecurityToBeRemoved(true); d.save(dest)
    }

    fun repair(src: File, dest: File) = loadDoc(src) { it.save(dest) }

    fun metadata(src: File): String = loadDoc(src) { d ->
        val i = d.documentInformation
        listOf("Title" to i.title, "Author" to i.author, "Subject" to i.subject, "Keywords" to i.keywords,
            "Creator" to i.creator, "Producer" to i.producer, "Created" to i.creationDate?.time?.toString(),
            "Pages" to d.numberOfPages.toString())
            .joinToString("\n") { "${it.first}: ${it.second?.ifBlank { null } ?: "(not set)"}" }
    }

    fun editMetadata(src: File, dest: File, clear: Boolean, title: String, author: String, subject: String, keywords: String) = loadDoc(src) { d ->
        if (clear) { d.documentInformation = PDDocumentInformation(); d.documentCatalog.metadata = null }
        else d.documentInformation.apply {
            this.title = title; this.author = author; this.subject = subject; this.keywords = keywords
        }
        d.save(dest)
    }

    // ---------- stamping ----------
    fun stampText(src: File, dest: File, pages: String, text: (Int, Int) -> String, pos: String, size: Float,
                  color: Triple<Int, Int, Int>, alpha: Float, diagonal: Boolean, bold: Boolean) = loadDoc(src) { d ->
        val font = if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA
        val total = d.numberOfPages
        for (i in parsePages(pages, total)) {
            val page = d.getPage(i); val box = page.mediaBox
            val s = text(i + 1, total)
            val tw = try { font.getStringWidth(s) / 1000f * size } catch (e: IllegalArgumentException) { unsupportedText() }
            val x: Float; val y: Float; val rot: Double
            if (diagonal) {
                rot = 45.0
                val cx = box.lowerLeftX + box.width / 2; val cy = box.lowerLeftY + box.height / 2
                x = cx - (tw / 2) * Math.cos(Math.toRadians(rot)).toFloat()
                y = cy - (tw / 2) * Math.sin(Math.toRadians(rot)).toFloat() - size / 3
            } else {
                rot = 0.0
                val (ax, ay) = anchor(pos, box.width, box.height, tw, size, 36f, true)
                x = box.lowerLeftX + ax; y = box.lowerLeftY + ay
            }
            PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                if (alpha < 1f) cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { setNonStrokingAlphaConstant(alpha) })
                cs.beginText()
                cs.setFont(font, size)
                cs.setNonStrokingColor(color.first, color.second, color.third)
                cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(rot), x, y))
                try { cs.showText(s) } catch (e: IllegalArgumentException) { unsupportedText() }
                cs.endText()
            }
        }
        d.save(dest)
    }

    private fun unsupportedText(): Nothing =
        throw IllegalArgumentException("The text has characters the built-in PDF font cannot draw. Use Latin letters, digits and common punctuation.")

    fun stampImage(ctx: Context, src: File, dest: File, pages: String, img: Uri, pos: String, widthPct: Float) = loadDoc(src) { d ->
        val bmp = Img.decode(ctx, img, 1600)
        val xo = LosslessFactory.createFromImage(d, bmp)
        for (i in parsePages(pages, d.numberOfPages)) {
            val page = d.getPage(i); val box = page.mediaBox
            val w = box.width * widthPct / 100f; val h = w * bmp.height / bmp.width
            val (ax, ay) = anchor(pos, box.width, box.height, w, h, 24f, true)
            PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                it.drawImage(xo, box.lowerLeftX + ax, box.lowerLeftY + ay, w, h)
            }
        }
        bmp.recycle()
        d.save(dest)
    }

    // ---------- images to PDF ----------
    fun imagesToPdf(ctx: Context, uris: List<Uri>, dest: File, pageSize: String, customW: Float, customH: Float,
                    orient: String, marginMm: Float, fit: String, pos: String, quality: Int,
                    check: () -> Unit, prog: (Float) -> Unit) {
        PDDocument(mem()).use { doc ->
            uris.forEachIndexed { n, uri ->
                check(); prog(n / uris.size.toFloat())
                var bmp = Img.decode(ctx, uri, 3200)
                var (pw, ph) = if (pageSize == "Custom") customW to customH else (SIZES[pageSize] ?: (595f to 842f))
                val landscape = when (orient) { "Landscape" -> true; "Portrait" -> false; else -> bmp.width > bmp.height }
                if ((landscape && pw < ph) || (!landscape && pw > ph)) { val t = pw; pw = ph; ph = t }
                val m = marginMm * 72f / 25.4f
                val aw = max(10f, pw - 2 * m); val ah = max(10f, ph - 2 * m)
                val dw: Float; val dh: Float
                when {
                    fit.startsWith("Fill") -> {
                        val target = aw / ah; val cur = bmp.width / bmp.height.toFloat()
                        var cw = bmp.width; var chh = bmp.height
                        if (cur > target) cw = max(1, (bmp.height * target).toInt()) else chh = max(1, (bmp.width / target).toInt())
                        val cropped = Bitmap.createBitmap(bmp, (bmp.width - cw) / 2, (bmp.height - chh) / 2, cw, chh)
                        if (cropped !== bmp) { bmp.recycle(); bmp = cropped }
                        dw = aw; dh = ah
                    }
                    fit.startsWith("Actual") -> {
                        val w0 = bmp.width * 72f / 150f; val h0 = bmp.height * 72f / 150f
                        val s = min(1f, min(aw / w0, ah / h0)); dw = w0 * s; dh = h0 * s
                    }
                    else -> { val s = min(aw / bmp.width, ah / bmp.height); dw = bmp.width * s; dh = bmp.height * s }
                }
                val x = m + (aw - dw) / 2
                val y = when (pos) { "Top" -> ph - m - dh; "Bottom" -> m; else -> m + (ah - dh) / 2 }
                val page = PDPage(PDRectangle(pw, ph)); doc.addPage(page)
                val flat = Img.flatten(bmp)
                val img = JPEGFactory.createFromImage(doc, flat, quality / 100f)
                PDPageContentStream(doc, page).use { it.drawImage(img, x, y, dw, dh) }
                if (flat !== bmp) flat.recycle()
                bmp.recycle()
            }
            doc.save(dest)
        }
    }
}
