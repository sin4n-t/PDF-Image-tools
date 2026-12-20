package com.example.pdfimagetools.tools

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import com.example.pdfimagetools.core.Fx
import com.example.pdfimagetools.core.Img
import com.example.pdfimagetools.core.Pdf
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

private val FORMATS = listOf("Same as input", "JPG", "PNG", "WebP")
private val COLORS = listOf("Black", "Gray", "Red", "Blue", "Green")

private fun parseRatio(t: String): Pair<Float, Float> {
    val bits = t.split(':', 'x', 'X', '/').map { it.trim().toFloatOrNull() }
    if (bits.size != 2 || bits.any { it == null || it <= 0f })
        throw IllegalArgumentException("Enter the ratio as width:height, for example 4:3")
    return bits[0]!! to bits[1]!!
}

private fun RunCtx.pdfIn(i: Input) = i.file ?: throw IllegalStateException("Missing file")

/** Decode -> transform -> encode for every selected image. */
private fun RunCtx.imgBatch(suffix: String, fmtChoice: String, quality: Int, dpi: Int = 0,
                            tf: (Bitmap, Input) -> Bitmap): Result {
    val files = mutableListOf<File>()
    inputs.forEachIndexed { n, inp ->
        check(); progress(n / inputs.size.toFloat())
        val src = Img.decode(app, inp.uri)
        val dst = tf(src, inp)
        val f = Img.formatFor(fmtChoice, inp.name)
        var bytes = Img.encode(dst, f, quality)
        if (dpi > 0) bytes = Img.setDpi(bytes, f, dpi)
        val file = out(Fx.stem(inp.name) + suffix, Img.ext(f))
        file.writeBytes(bytes); files += file
        if (dst !== src) dst.recycle()
        src.recycle()
    }
    progress(1f)
    return Result(files)
}

private val PRESETS = listOf(
    "Custom",
    "1080 x 1920 (portrait)", "1920 x 1080 (landscape)", "1000 x 1000 (square)",
    "1080 x 2400 (tall phone screenshot)", "1080 x 1350 (social post, 4:5)",
    "Passport 35 x 45 mm, 300 dpi (413 x 531)", "Passport / visa 2 x 2 in, 300 dpi (600 x 600)",
    "ID card photo 25 x 35 mm, 300 dpi (295 x 413)"
)

private fun resizeTool(id: String, title: String, desc: String, defPreset: String, frequent: Boolean = false, defMethod: String = "Fit") = ToolDef(
    id, title, desc, false, In.IMAGE, multi = true, frequent = frequent, action = "Resize",
    note = "Fit pads the image to the exact size, Fill covers the size and crops the overflow, Stretch distorts, Crop cuts the centre at the original scale. Presets with a DPI also write that DPI into JPG and PNG files.",
    params = listOf(
        PChoice("preset", "Size preset", PRESETS, defPreset),
        PText("width", "Width (px)", "1080", number = true, show = { it["preset"] == "Custom" }),
        PChoice("aspect", "Aspect ratio", listOf("Unlocked (exact width x height)", "Locked to image", "Locked to custom ratio"),
            show = { it["preset"] == "Custom" }),
        PText("height", "Height (px)", "1920", number = true,
            show = { it["preset"] == "Custom" && it["aspect"]!!.startsWith("Unlocked") }),
        PText("ratio", "Ratio (width:height)", "4:3", show = { it["preset"] == "Custom" && it["aspect"]!!.startsWith("Locked to custom") }),
        PChoice("method", "Resize method", listOf("Fit", "Fill", "Stretch", "Crop"), defMethod,
            show = { it["preset"] != "Custom" || it["aspect"]!!.startsWith("Unlocked") }),
        PChoice("format", "Output format", FORMATS),
        PSlider("quality", "Quality (JPG / WebP)", 40f, 100f, 90f, "%"),
        PText("dpi", "DPI to write (optional)", "", number = true, hint = "Leave empty to keep as is; JPG and PNG only",
            show = { !it["preset"]!!.contains("dpi") })
    )
) {
    val preset = s("preset")
    val dims = Regex("(\\d+)\\s*x\\s*(\\d+)").findAll(preset).lastOrNull()
    val dpi = Regex("(\\d+) dpi").find(preset)?.groupValues?.get(1)?.toInt() ?: (s("dpi").toIntOrNull() ?: 0)
    imgBatch("_resized", s("format"), i("quality"), dpi) { bmp, inp ->
        val w: Int; val h: Int
        if (dims != null) { w = dims.groupValues[1].toInt(); h = dims.groupValues[2].toInt() }
        else {
            w = s("width").toIntOrNull() ?: throw IllegalArgumentException("Enter a valid width in pixels")
            h = when {
                s("aspect").startsWith("Unlocked") -> s("height").toIntOrNull() ?: throw IllegalArgumentException("Enter a valid height in pixels")
                s("aspect").startsWith("Locked to image") -> (w * bmp.height / bmp.width.toFloat()).roundToInt()
                else -> { val (rw, rh) = parseRatio(s("ratio")); (w * rh / rw).roundToInt() }
            }
        }
        if (w < 1 || h < 1 || w > 12000 || h > 12000 || w.toLong() * h > 60_000_000L)
            throw IllegalArgumentException("Size $w x $h px is out of range (1 to 12000 px per side, at most 60 megapixels).")
        Img.resize(bmp, w, h, s("method"), Img.formatFor(s("format"), inp.name) != "JPG")
    }
}

object Tools {
    val all: List<ToolDef> = listOf(
        // ---------------- PDF ----------------
        ToolDef("compress_pdf", "Compress PDF", "Reduce the file size of one or more PDFs.", true, In.PDF,
            multi = true, compare = true, frequent = true, action = "Compress",
            note = "Pages are re-rendered as images, so selectable text and links are not kept. If the result is not smaller, the original is kept.",
            params = listOf(
                PChoice("preset", "Compression (High = smallest file)", listOf("Low", "Medium", "High", "Custom size"), "Medium"),
                PText("target", "Target size", "500", number = true, show = { it["preset"] == "Custom size" }),
                PChoice("unit", "Unit", listOf("KB", "MB"), "KB", show = { it["preset"] == "Custom size" })
            )) {
            val files = mutableListOf<File>(); val orig = mutableListOf<Long>(); val notes = mutableListOf<String>()
            inputs.forEachIndexed { n, inp ->
                check()
                val src = pdfIn(inp)
                val dest = out(Fx.stem(inp.name) + "_compressed", "pdf")
                val base = n / inputs.size.toFloat(); val span = 1f / inputs.size
                val prog = { f: Float -> progress(base + f * span) }
                var msg: String? = null
                if (s("preset") == "Custom size") {
                    val t = s("target").toDoubleOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("Enter a valid target size")
                    msg = Pdf.compressToTarget(src, dest, (t * (if (s("unit") == "MB") 1048576 else 1024)).toLong(), { check() }, prog)
                } else {
                    val (dpi, q) = when (s("preset")) { "Low" -> 150 to 85; "High" -> 72 to 50; else -> 110 to 70 }
                    Pdf.compress(src, dest, dpi, q, { check() }, prog)
                }
                if (dest.length() >= src.length()) { src.copyTo(dest, overwrite = true); notes += "${inp.name}: could not be made smaller, original kept." }
                else if (msg != null) notes += "${inp.name}: $msg"
                files += dest; orig += src.length()
            }
            Result(files, notes.joinToString("\n").ifBlank { null }, orig)
        },

        ToolDef("image_to_pdf", "Image to PDF", "Combine images into one PDF.", true, In.IMAGE,
            multi = true, reorder = true, frequent = true, action = "Create PDF",
            params = listOf(
                PText("name", "File name", "images"),
                PChoice("size", "Page size", listOf("A4", "A3", "Letter", "Legal", "Custom")),
                PText("cw", "Width (mm)", "210", number = true, show = { it["size"] == "Custom" }),
                PText("ch", "Height (mm)", "297", number = true, show = { it["size"] == "Custom" }),
                PChoice("orient", "Orientation", listOf("Auto (follow each image)", "Portrait", "Landscape")),
                PText("margin", "Margin (mm)", "10", number = true),
                PChoice("fit", "Image scaling", listOf("Fit (keep proportions)", "Fill (crop to page)", "Actual size (150 dpi)")),
                PChoice("pos", "Vertical position", listOf("Center", "Top", "Bottom")),
                PSlider("quality", "Image quality", 50f, 100f, 85f, "%")
            )) {
            val dest = out(s("name").ifBlank { "images" }, "pdf")
            Pdf.imagesToPdf(app, inputs.map { it.uri }, dest, s("size"), f("cw") * 72f / 25.4f, f("ch") * 72f / 25.4f,
                s("orient").substringBefore(' '), f("margin").coerceAtLeast(0f), s("fit"), s("pos"), i("quality"), { check() }, { progress(it) })
            Result(listOf(dest))
        },

        ToolDef("pdf_to_image", "PDF to image", "Save pages of a PDF as JPG, PNG or WebP images.", true, In.PDF,
            frequent = true, action = "Convert",
            params = listOf(
                PText("pages", "Pages", "all", hint = "all, or for example 1-3,5,8-"),
                PChoice("format", "Format", listOf("JPG", "PNG", "WebP")),
                PSlider("quality", "Quality (JPG / WebP)", 40f, 100f, 90f, "%"),
                PSlider("dpi", "Resolution", 72f, 300f, 150f, " dpi"),
                PText("width", "Width in pixels (optional, overrides resolution)", "", number = true),
                PChoice("output", "Save as", listOf("Separate image files", "ZIP archive"))
            )) {
            val inp = inputs.first(); val src = pdfIn(inp); val stem = Fx.stem(inp.name)
            val fmt = s("format").uppercase(); val widthPx = s("width").toIntOrNull()?.takeIf { it > 0 }
            val files = mutableListOf<File>()
            Pdf.withRenderer(src) { r ->
                val pages = Pdf.parsePages(s("pages"), r.pageCount)
                pages.forEachIndexed { n, idx ->
                    check(); progress(n / pages.size.toFloat())
                    val d = if (widthPx != null) r.openPage(idx).use { widthPx / (it.width / 72f) } else f("dpi")
                    val bmp = Pdf.renderPage(r, idx, d)
                    val file = out("${stem}_page_${(idx + 1).toString().padStart(3, '0')}", Img.ext(fmt))
                    file.writeBytes(Img.encode(bmp, fmt, i("quality"))); files += file
                    bmp.recycle()
                }
            }
            if (s("output").startsWith("ZIP")) {
                val zip = out(stem + "_images", "zip")
                ZipOutputStream(FileOutputStream(zip).buffered()).use { z ->
                    files.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                }
                files.forEach { it.delete() }
                Result(listOf(zip))
            } else Result(files)
        },

        ToolDef("merge_pdf", "Merge PDF", "Join several PDFs into one. Drag to set the order.", true, In.PDF,
            multi = true, reorder = true, frequent = true, action = "Merge",
            params = listOf(PText("name", "File name", "merged"))) {
            if (inputs.size < 2) throw IllegalArgumentException("Select at least two PDFs to merge.")
            val dest = out(s("name").ifBlank { "merged" }, "pdf")
            Pdf.merge(inputs.map { pdfIn(it) }, dest)
            Result(listOf(dest))
        },

        ToolDef("page_editor", "Page editor", "Add, delete, rotate, duplicate and reorder pages with thumbnails.", true, In.PDF,
            route = "editor", frequent = false),

        ToolDef("split_pdf", "Split PDF", "Cut a PDF into several files.", true, In.PDF, action = "Split",
            params = listOf(
                PChoice("mode", "Split by", listOf("Every page", "Every N pages", "Custom ranges")),
                PText("n", "Pages per file", "5", number = true, show = { it["mode"] == "Every N pages" }),
                PText("ranges", "Ranges (one file per comma)", "1-3, 4-6", show = { it["mode"] == "Custom ranges" })
            )) {
            val inp = inputs.first(); val src = pdfIn(inp); val stem = Fx.stem(inp.name)
            val total = Pdf.pageCount(src)
            val groups: List<List<Int>> = when (s("mode")) {
                "Every page" -> (0 until total).map { listOf(it) }
                "Every N pages" -> (0 until total).chunked(i("n").coerceAtLeast(1))
                else -> s("ranges").split(',').filter { it.isNotBlank() }.map { Pdf.parsePages(it, total) }
            }
            if (groups.isEmpty()) throw IllegalArgumentException("No ranges given")
            if (groups.size > 500) throw IllegalArgumentException("That would create ${groups.size} files; use larger groups.")
            val dests = groups.indices.map { out("${stem}_part_${(it + 1).toString().padStart(2, '0')}", "pdf") }
            Pdf.splitInto(src, groups, dests, { check() }, { progress(it) })
            Result(dests)
        },

        ToolDef("extract_pages", "Extract pages", "Save selected pages as a new PDF.", true, In.PDF, action = "Extract",
            params = listOf(PText("pages", "Pages", "1", hint = "for example 1-3,5,8-"))) {
            val inp = inputs.first(); val src = pdfIn(inp)
            val pages = Pdf.parsePages(s("pages"), Pdf.pageCount(src))
            val dest = out(Fx.stem(inp.name) + "_pages", "pdf")
            Pdf.splitInto(src, listOf(pages), listOf(dest), { check() }, { })
            Result(listOf(dest))
        },

        ToolDef("rotate_pdf", "Rotate pages", "Rotate all or selected pages.", true, In.PDF, multi = true, action = "Rotate",
            params = listOf(
                PText("pages", "Pages", "all", hint = "all, or for example 1-3,5"),
                PChoice("angle", "Rotation", listOf("90 clockwise", "180", "90 counter-clockwise"))
            )) {
            val deg = when (s("angle")) { "180" -> 180; "90 counter-clockwise" -> 270; else -> 90 }
            val files = inputs.mapIndexed { n, inp ->
                check(); progress(n / inputs.size.toFloat())
                out(Fx.stem(inp.name) + "_rotated", "pdf").also { Pdf.rotate(pdfIn(inp), it, s("pages"), deg) }
            }
            Result(files)
        },

        ToolDef("protect_pdf", "Protect with password", "Encrypt a PDF so a password is needed to open it.", true, In.PDF, action = "Protect",
            note = "Uses 128-bit encryption. There is no way to recover a forgotten password.",
            params = listOf(
                PText("pw", "Password", secret = true), PText("pw2", "Repeat password", secret = true),
                PToggle("print", "Allow printing", true), PToggle("copy", "Allow copying text", true)
            )) {
            if (s("pw").isEmpty()) throw IllegalArgumentException("Enter a password")
            if (s("pw") != s("pw2")) throw IllegalArgumentException("The passwords do not match")
            val inp = inputs.first()
            val dest = out(Fx.stem(inp.name) + "_protected", "pdf")
            Pdf.protect(pdfIn(inp), dest, s("pw"), b("print"), b("copy")); Result(listOf(dest))
        },

        ToolDef("unlock_pdf", "Remove password", "Save a copy without password protection. You must know the password.", true, In.PDF, action = "Remove password",
            params = listOf(
                PText("pw", "Current password", secret = true),
                PToggle("auth", "I am allowed to remove the protection from this document", false)
            )) {
            if (!b("auth")) throw IllegalArgumentException("Confirm that you are allowed to modify this document.")
            val inp = inputs.first()
            val dest = out(Fx.stem(inp.name) + "_unlocked", "pdf")
            Pdf.unlock(pdfIn(inp), dest, s("pw")); Result(listOf(dest))
        },

        ToolDef("watermark_pdf", "Watermark", "Add a text watermark to pages.", true, In.PDF, action = "Add watermark",
            params = listOf(
                PText("text", "Text", "CONFIDENTIAL"),
                PText("pages", "Pages", "all"),
                PChoice("layout", "Layout", listOf("Diagonal across the page", "Horizontal at position")),
                PChoice("pos", "Position", Pdf.POSITIONS, "Center", show = { it["layout"]!!.startsWith("Horizontal") }),
                PSlider("size", "Font size", 16f, 120f, 64f, " pt"),
                PSlider("opacity", "Opacity", 5f, 100f, 25f, "%"),
                PChoice("color", "Colour", COLORS, "Gray")
            )) {
            if (s("text").isBlank()) throw IllegalArgumentException("Enter the watermark text")
            val inp = inputs.first(); val dest = out(Fx.stem(inp.name) + "_watermarked", "pdf")
            val t = s("text")
            Pdf.stampText(pdfIn(inp), dest, s("pages"), { _, _ -> t }, s("pos"), f("size"), Pdf.rgb(s("color")),
                f("opacity") / 100f, s("layout").startsWith("Diagonal"), true)
            Result(listOf(dest))
        },

        ToolDef("page_numbers", "Add page numbers", "Print page numbers on pages.", true, In.PDF, action = "Add numbers",
            params = listOf(
                PChoice("fmt", "Format", listOf("1", "Page 1", "Page 1 of N", "1 / N"), "Page 1 of N"),
                PChoice("pos", "Position", Pdf.POSITIONS, "Bottom center"),
                PSlider("size", "Font size", 8f, 24f, 11f, " pt"),
                PText("pages", "Pages", "all")
            )) {
            val inp = inputs.first(); val dest = out(Fx.stem(inp.name) + "_numbered", "pdf")
            val fmt = s("fmt")
            Pdf.stampText(pdfIn(inp), dest, s("pages"), { n, tot ->
                when (fmt) { "Page 1" -> "Page $n"; "Page 1 of N" -> "Page $n of $tot"; "1 / N" -> "$n / $tot"; else -> "$n" }
            }, s("pos"), f("size"), Pdf.rgb("Black"), 1f, false, false)
            Result(listOf(dest))
        },

        ToolDef("add_text", "Add text", "Place a line of text on pages.", true, In.PDF, action = "Add text",
            params = listOf(
                PText("text", "Text"), PText("pages", "Pages", "1"),
                PChoice("pos", "Position", Pdf.POSITIONS, "Top left"),
                PSlider("size", "Font size", 8f, 72f, 14f, " pt"),
                PChoice("color", "Colour", COLORS)
            )) {
            if (s("text").isBlank()) throw IllegalArgumentException("Enter the text to add")
            val inp = inputs.first(); val dest = out(Fx.stem(inp.name) + "_text", "pdf"); val t = s("text")
            Pdf.stampText(pdfIn(inp), dest, s("pages"), { _, _ -> t }, s("pos"), f("size"), Pdf.rgb(s("color")), 1f, false, false)
            Result(listOf(dest))
        },

        ToolDef("add_image_pdf", "Add image or signature", "Place a PNG/JPG (for example a signature) on pages.", true, In.PDF, action = "Add image",
            note = "Use an image of your signature (a PNG with a transparent background works best). Drawing a signature on screen is not implemented.",
            params = listOf(
                PFile("img", "Image", arrayOf("image/*")),
                PText("pages", "Pages", "1"),
                PChoice("pos", "Position", Pdf.POSITIONS, "Bottom right"),
                PSlider("width", "Width (% of page)", 5f, 80f, 25f, "%")
            )) {
            val img = uri("img") ?: throw IllegalArgumentException("Choose an image first")
            val inp = inputs.first(); val dest = out(Fx.stem(inp.name) + "_stamped", "pdf")
            Pdf.stampImage(app, pdfIn(inp), dest, s("pages"), img, s("pos"), f("width")); Result(listOf(dest))
        },

        ToolDef("pdf_metadata", "Metadata", "View or edit title, author, subject and keywords.", true, In.PDF, action = "Run",
            params = listOf(
                PChoice("mode", "Action", listOf("View", "Edit", "Remove all metadata")),
                PText("title", "Title", show = { it["mode"] == "Edit" }), PText("author", "Author", show = { it["mode"] == "Edit" }),
                PText("subject", "Subject", show = { it["mode"] == "Edit" }), PText("keywords", "Keywords", show = { it["mode"] == "Edit" })
            )) {
            val inp = inputs.first()
            if (s("mode") == "View") Result(text = Pdf.metadata(pdfIn(inp)))
            else {
                val dest = out(Fx.stem(inp.name) + "_metadata", "pdf")
                Pdf.editMetadata(pdfIn(inp), dest, s("mode").startsWith("Remove"), s("title"), s("author"), s("subject"), s("keywords"))
                Result(listOf(dest))
            }
        },

        ToolDef("repair_pdf", "Repair PDF", "Re-read a damaged PDF and save a clean copy.", true, In.PDF, action = "Repair",
            note = "Works when the file can still be parsed (for example a broken cross-reference table). Severely damaged files may still fail.") {
            val inp = inputs.first(); val dest = out(Fx.stem(inp.name) + "_repaired", "pdf")
            Pdf.repair(pdfIn(inp), dest); Result(listOf(dest))
        },

        ToolDef("office_to_pdf", "Word, Excel, PowerPoint to PDF", "Convert Office documents.", true, In.PDF,
            unavailable = "Not implemented. It needs a full document layout engine (such as LibreOffice), which cannot be bundled in a small offline app."),

        // ---------------- Images ----------------
        ToolDef("compress_image", "Compress image", "Reduce JPG, PNG and WebP file sizes.", false, In.IMAGE,
            multi = true, compare = true, frequent = true, action = "Compress",
            note = "PNG is lossless, so for PNG the level or quality is applied as a reduction in pixel size. If the result is not smaller, the original is kept.",
            params = listOf(
                PChoice("mode", "Compression (High = smallest file)", listOf("Low", "Medium", "High", "Manual quality", "Target size"), "Medium"),
                PSlider("quality", "Quality", 10f, 100f, 80f, "%", show = { it["mode"] == "Manual quality" }),
                PText("target", "Target size", "200", number = true, show = { it["mode"] == "Target size" }),
                PChoice("unit", "Unit", listOf("KB", "MB"), "KB", show = { it["mode"] == "Target size" }),
                PChoice("format", "Output format", FORMATS)
            )) {
            val files = mutableListOf<File>(); val orig = mutableListOf<Long>(); val notes = mutableListOf<String>()
            inputs.forEachIndexed { n, inp ->
                check(); progress(n / inputs.size.toFloat())
                val src = Img.decode(app, inp.uri)
                val f = Img.formatFor(s("format"), inp.name)
                val sameFmt = s("format").startsWith("Same")
                val q = when (s("mode")) { "Low" -> 90; "High" -> 55; "Manual quality" -> i("quality"); else -> 75 }
                var bytes: ByteArray
                var bmp = src
                if (s("mode") == "Target size") {
                    val t = s("target").toDoubleOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("Enter a valid target size")
                    bytes = Img.encodeToTarget(src, f, (t * (if (s("unit") == "MB") 1048576 else 1024)).toLong()) { check() }
                } else {
                    if (f == "PNG") {
                        val sc = when (s("mode")) { "Low" -> 1.0; "High" -> 0.6; "Manual quality" -> q / 100.0; else -> 0.8 }.coerceIn(0.1, 1.0)
                        if (sc < 1.0) bmp = Bitmap.createScaledBitmap(src, (src.width * sc).toInt().coerceAtLeast(1), (src.height * sc).toInt().coerceAtLeast(1), true)
                    }
                    bytes = Img.encode(bmp, f, q)
                }
                val origSize = inp.size.takeIf { it > 0 } ?: app.contentResolver.openInputStream(inp.uri)?.use { it.readBytes().size.toLong() } ?: 0L
                val file = out(Fx.stem(inp.name) + "_compressed", Img.ext(f))
                if (sameFmt && origSize in 1..bytes.size.toLong()) {
                    app.contentResolver.openInputStream(inp.uri)?.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
                    notes += "${inp.name}: could not be made smaller, original kept."
                } else file.writeBytes(bytes)
                files += file; orig += origSize
                if (bmp !== src) bmp.recycle(); src.recycle()
            }
            Result(files, notes.joinToString("\n").ifBlank { null }, orig)
        },

        resizeTool("resize_image", "Resize image", "Set exact width and height, with presets.", "Custom", frequent = true),
        resizeTool("screenshot_resize", "Screenshot resizer", "Resize screenshots to common screen sizes.", "1080 x 2400 (tall phone screenshot)"),
        resizeTool("passport_photo", "Passport and ID photo", "Resize to passport or ID photo sizes.", "Passport 35 x 45 mm, 300 dpi (413 x 531)", defMethod = "Fill"),

        ToolDef("convert_image", "Convert format", "Convert between JPG, PNG and WebP.", false, In.IMAGE, multi = true, action = "Convert",
            note = "Transparent areas become white when converting to JPG.",
            params = listOf(
                PChoice("format", "Convert to", listOf("JPG", "PNG", "WebP")),
                PSlider("quality", "Quality (JPG / WebP)", 40f, 100f, 90f, "%")
            )) { imgBatch("_converted", s("format"), i("quality")) { b, _ -> b } },

        ToolDef("crop_image", "Crop image", "Crop by aspect ratio or by margins.", false, In.IMAGE, multi = true, action = "Crop",
            note = "Crop is set with numbers; dragging crop handles on a preview is not implemented.",
            params = listOf(
                PChoice("mode", "Crop by", listOf("Aspect ratio", "Margins (percent)")),
                PText("ratio", "Ratio (width:height)", "1:1", show = { it["mode"] == "Aspect ratio" }),
                PChoice("anchor", "Keep area", listOf("Center", "Top", "Bottom", "Left", "Right"), show = { it["mode"] == "Aspect ratio" }),
                PText("l", "Left (%)", "0", number = true, show = { it["mode"] != "Aspect ratio" }),
                PText("t", "Top (%)", "0", number = true, show = { it["mode"] != "Aspect ratio" }),
                PText("r", "Right (%)", "0", number = true, show = { it["mode"] != "Aspect ratio" }),
                PText("bm", "Bottom (%)", "0", number = true, show = { it["mode"] != "Aspect ratio" }),
                PChoice("format", "Output format", FORMATS), PSlider("quality", "Quality", 40f, 100f, 92f, "%")
            )) {
            imgBatch("_cropped", s("format"), i("quality")) { bmp, _ ->
                if (s("mode") == "Aspect ratio") {
                    val (rw, rh) = parseRatio(s("ratio")); val target = rw / rh
                    var cw = bmp.width; var ch = bmp.height
                    if (bmp.width / bmp.height.toFloat() > target) cw = (bmp.height * target).toInt().coerceAtLeast(1)
                    else ch = (bmp.width / target).toInt().coerceAtLeast(1)
                    val x = when (s("anchor")) { "Left" -> 0; "Right" -> bmp.width - cw; else -> (bmp.width - cw) / 2 }
                    val y = when (s("anchor")) { "Top" -> 0; "Bottom" -> bmp.height - ch; else -> (bmp.height - ch) / 2 }
                    Bitmap.createBitmap(bmp, x, y, cw, ch)
                } else {
                    val l = f("l"); val t = f("t"); val r = f("r"); val bt = f("bm")
                    if (l < 0 || t < 0 || r < 0 || bt < 0 || l + r >= 100 || t + bt >= 100) throw IllegalArgumentException("Margins must be 0 or more and leave part of the image")
                    val x = (bmp.width * l / 100).toInt(); val y = (bmp.height * t / 100).toInt()
                    Bitmap.createBitmap(bmp, x, y, (bmp.width * (100 - l - r) / 100).toInt().coerceAtLeast(1), (bmp.height * (100 - t - bt) / 100).toInt().coerceAtLeast(1))
                }
            }
        },

        ToolDef("rotate_image", "Rotate and flip", "Rotate by 90 degree steps or mirror the image.", false, In.IMAGE, multi = true, action = "Apply",
            params = listOf(
                PChoice("rot", "Rotation", listOf("None", "90 clockwise", "180", "90 counter-clockwise")),
                PChoice("flip", "Flip", listOf("None", "Horizontal", "Vertical")),
                PChoice("format", "Output format", FORMATS), PSlider("quality", "Quality", 40f, 100f, 92f, "%")
            )) {
            val deg = when (s("rot")) { "90 clockwise" -> 90f; "180" -> 180f; "90 counter-clockwise" -> 270f; else -> 0f }
            imgBatch("_rotated", s("format"), i("quality")) { b, _ -> Img.rotateFlip(b, deg, s("flip") == "Horizontal", s("flip") == "Vertical") }
        },

        ToolDef("grayscale", "Convert to grayscale", "Remove colour from images.", false, In.IMAGE, multi = true, action = "Convert",
            params = listOf(PChoice("format", "Output format", FORMATS), PSlider("quality", "Quality", 40f, 100f, 92f, "%"))) {
            imgBatch("_gray", s("format"), i("quality")) { b, _ -> Img.grayscale(b) }
        },

        ToolDef("watermark_image", "Watermark", "Add text and/or a logo to images.", false, In.IMAGE, multi = true, action = "Add watermark",
            params = listOf(
                PText("text", "Text (optional)", "Sample"),
                PFile("logo", "Logo image (optional)", arrayOf("image/*")),
                PChoice("pos", "Position", Pdf.POSITIONS, "Bottom right"),
                PSlider("size", "Watermark width (% of image)", 5f, 80f, 30f, "%"),
                PSlider("opacity", "Opacity", 10f, 100f, 60f, "%"),
                PChoice("color", "Text colour", listOf("White") + COLORS),
                PChoice("format", "Output format", FORMATS), PSlider("quality", "Quality", 40f, 100f, 92f, "%")
            )) {
            if (s("text").isBlank() && uri("logo") == null) throw IllegalArgumentException("Enter text or choose a logo")
            val logo = uri("logo")?.let { Img.decode(app, it, 2000) }
            imgBatch("_watermarked", s("format"), i("quality")) { bmp, _ ->
                val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
                val c = Canvas(out); val a = i("opacity") * 255 / 100
                val W = out.width.toFloat(); val H = out.height.toFloat(); val wmW = W * f("size") / 100f; val m = W * 0.03f
                if (logo != null) {
                    val h = wmW * logo.height / logo.width
                    val (x, y) = Pdf.anchor(s("pos"), W, H, wmW, h, m, false)
                    c.drawBitmap(logo, null, RectF(x, y, x + wmW, y + h), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = a })
                }
                if (s("text").isNotBlank()) {
                    val (r, g, bl) = Pdf.rgb(s("color"))
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(r, g, bl); alpha = a; typeface = Typeface.DEFAULT_BOLD; textSize = 100f }
                    p.textSize = 100f * wmW / p.measureText(s("text"))
                    val fm = p.fontMetrics
                    val (x, y) = Pdf.anchor(s("pos"), W, H, wmW, fm.descent - fm.ascent, m, false)
                    c.drawText(s("text"), x, y - fm.ascent, p)
                }
                out
            }.also { logo?.recycle() }
        },

        ToolDef("image_dpi", "Change DPI", "Set the DPI stored in JPG and PNG files without resampling.", false, In.IMAGE, multi = true, action = "Apply",
            note = "DPI only changes the intended print size, not the pixel count. WebP does not store DPI.",
            params = listOf(PText("dpi", "DPI", "300", number = true))) {
            val dpi = s("dpi").toIntOrNull()?.takeIf { it in 1..2400 } ?: throw IllegalArgumentException("Enter a DPI between 1 and 2400")
            val files = inputs.mapIndexed { n, inp ->
                check(); progress(n / inputs.size.toFloat())
                val f = Img.formatFor("Same", inp.name)
                if (f == "WEBP") throw IllegalArgumentException("${inp.name}: WebP files cannot store DPI.")
                var bytes = app.contentResolver.openInputStream(inp.uri)!!.use { it.readBytes() }
                var patched = Img.setDpi(bytes, f, dpi)
                if (patched === bytes) { // no JFIF header: re-encode at high quality
                    val bmp = Img.decode(app, inp.uri); bytes = Img.encode(bmp, f, 95); bmp.recycle(); patched = Img.setDpi(bytes, f, dpi)
                }
                out(Fx.stem(inp.name) + "_${dpi}dpi", Img.ext(f)).also { it.writeBytes(patched) }
            }
            Result(files)
        },

        ToolDef("strip_exif", "Remove EXIF metadata", "Remove location, camera and date information.", false, In.IMAGE, multi = true, action = "Remove metadata",
            note = "The image is re-encoded at high quality without any metadata. Orientation is applied to the pixels first.",
            params = listOf(PChoice("format", "Output format", FORMATS))) {
            imgBatch("_clean", s("format"), 95) { b, _ -> b }
        },

        ToolDef("image_metadata", "Metadata viewer and editor", "Read EXIF data, or edit basic fields of JPG files.", false, In.IMAGE, action = "Run",
            params = listOf(
                PChoice("mode", "Action", listOf("View", "Edit (JPG only)")),
                PText("artist", "Artist", show = { it["mode"] != "View" }), PText("copyright", "Copyright", show = { it["mode"] != "View" }),
                PText("descr", "Description", show = { it["mode"] != "View" })
            )) {
            val inp = inputs.first()
            if (s("mode") == "View") {
                val tags = listOf(
                    "Camera make" to ExifInterface.TAG_MAKE, "Camera model" to ExifInterface.TAG_MODEL,
                    "Date taken" to ExifInterface.TAG_DATETIME_ORIGINAL, "Date modified" to ExifInterface.TAG_DATETIME,
                    "Width" to ExifInterface.TAG_IMAGE_WIDTH, "Height" to ExifInterface.TAG_IMAGE_LENGTH,
                    "Orientation" to ExifInterface.TAG_ORIENTATION, "Exposure" to ExifInterface.TAG_EXPOSURE_TIME,
                    "Aperture" to ExifInterface.TAG_F_NUMBER, "ISO" to ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                    "Focal length" to ExifInterface.TAG_FOCAL_LENGTH, "Software" to ExifInterface.TAG_SOFTWARE,
                    "Artist" to ExifInterface.TAG_ARTIST, "Copyright" to ExifInterface.TAG_COPYRIGHT,
                    "Description" to ExifInterface.TAG_IMAGE_DESCRIPTION, "GPS latitude" to ExifInterface.TAG_GPS_LATITUDE,
                    "GPS longitude" to ExifInterface.TAG_GPS_LONGITUDE
                )
                val exif = app.contentResolver.openInputStream(inp.uri)!!.use { ExifInterface(it) }
                val lines = tags.mapNotNull { (n, t) -> exif.getAttribute(t)?.takeIf { it.isNotBlank() }?.let { "$n: $it" } }
                Result(text = "File: ${inp.name}\nSize: ${Fx.human(inp.size)}\n" + (lines.joinToString("\n").ifBlank { "No EXIF metadata found." }))
            } else {
                if (Fx.ext(inp.name).lowercase() !in listOf("jpg", "jpeg")) throw IllegalArgumentException("Editing is supported for JPG files only.")
                val dest = out(Fx.stem(inp.name) + "_meta", "jpg")
                app.contentResolver.openInputStream(inp.uri)!!.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                val ex = ExifInterface(dest.absolutePath)
                if (s("artist").isNotBlank()) ex.setAttribute(ExifInterface.TAG_ARTIST, s("artist"))
                if (s("copyright").isNotBlank()) ex.setAttribute(ExifInterface.TAG_COPYRIGHT, s("copyright"))
                if (s("descr").isNotBlank()) ex.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, s("descr"))
                ex.saveAttributes()
                Result(listOf(dest))
            }
        },

        ToolDef("bulk_rename", "Bulk rename", "Save renamed copies of many images. Originals are not touched.", false, In.IMAGE,
            multi = true, reorder = true, action = "Rename",
            params = listOf(
                PText("base", "Base name", "photo"), PText("start", "First number", "1", number = true),
                PText("digits", "Digits", "3", number = true)
            )) {
            val start = s("start").toIntOrNull() ?: 1; val digits = i("digits").coerceIn(1, 8)
            val files = inputs.mapIndexed { n, inp ->
                check(); progress(n / inputs.size.toFloat())
                val ext = Fx.ext(inp.name).ifEmpty { "jpg" }
                out("${s("base").ifBlank { "photo" }}_${(start + n).toString().padStart(digits, '0')}", ext).also { f ->
                    app.contentResolver.openInputStream(inp.uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                }
            }
            Result(files)
        },

        ToolDef("remove_background", "Background remover", "Cut out the subject of a photo.", false, In.IMAGE,
            unavailable = "Not implemented. It needs an on-device segmentation model, and none is bundled with this app.")
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }
}
