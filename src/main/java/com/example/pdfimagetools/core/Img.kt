package com.example.pdfimagetools.core

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object Img {
    private fun listener(maxDim: Int) = ImageDecoder.OnHeaderDecodedListener { dec, info, _ ->
        dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val w = info.size.width; val h = info.size.height
        val m = max(w, h)
        if (m > maxDim) {
            val s = maxDim.toFloat() / m
            dec.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
        }
    }

    /** Decodes with EXIF orientation applied; large images are sampled down to maxDim. */
    fun decode(ctx: Context, uri: Uri, maxDim: Int = 6000): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri), listener(maxDim))

    fun decodeFile(f: File, maxDim: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), listener(maxDim))

    /** "Same as input" -> format from file name; otherwise JPG / PNG / WEBP. */
    fun formatFor(choice: String, inputName: String): String {
        if (!choice.startsWith("Same")) return choice.uppercase()
        return when (Fx.ext(inputName).lowercase()) { "png" -> "PNG"; "webp" -> "WEBP"; else -> "JPG" }
    }

    fun ext(f: String) = when (f) { "PNG" -> "png"; "WEBP" -> "webp"; else -> "jpg" }

    private fun cf(f: String): Bitmap.CompressFormat = when (f) {
        "PNG" -> Bitmap.CompressFormat.PNG
        "WEBP" -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.JPEG
    }

    fun flatten(b: Bitmap): Bitmap {
        if (!b.hasAlpha()) return b
        val o = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(o).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        return o
    }

    fun encode(b: Bitmap, f: String, q: Int): ByteArray {
        val src = if (f == "JPG") flatten(b) else b
        val out = ByteArrayOutputStream()
        src.compress(cf(f), q.coerceIn(1, 100), out)
        if (src !== b) src.recycle()
        return out.toByteArray()
    }

    /** Finds the highest quality that fits [target] bytes; shrinks the image if even the lowest quality is too big. */
    fun encodeToTarget(src: Bitmap, f: String, target: Long, check: () -> Unit): ByteArray {
        var bmp = src
        while (true) {
            check()
            if (f != "PNG") {
                var lo = 5; var hi = 95; var best: ByteArray? = null
                while (lo <= hi) {
                    val mid = (lo + hi) / 2
                    val d = encode(bmp, f, mid)
                    if (d.size <= target) { best = d; lo = mid + 1 } else hi = mid - 1
                }
                if (best != null) return best
            } else {
                val d = encode(bmp, f, 100)
                if (d.size <= target) return d
            }
            val nw = (bmp.width * 0.85).toInt(); val nh = (bmp.height * 0.85).toInt()
            if (nw < 24 || nh < 24) throw IllegalStateException("The target size is too small to reach without making the image unusable.")
            val nb = Bitmap.createScaledBitmap(bmp, nw, nh, true)
            if (bmp !== src) bmp.recycle()
            bmp = nb
        }
    }

    private fun halveTo(src: Bitmap, dw: Float, dh: Float): Bitmap {
        var b = src
        while (b.width / 2f >= dw && b.height / 2f >= dh && b.width > 2 && b.height > 2) {
            val n = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = n
        }
        return b
    }

    /** Methods: Fit (pad), Fill (cover + centre crop), Stretch, Crop (centre crop, no scaling). */
    fun resize(src: Bitmap, w: Int, h: Int, mode: String, transparentPad: Boolean): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (!transparentPad) c.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val sw = src.width.toFloat(); val sh = src.height.toFloat()
        when (mode) {
            "Stretch" -> {
                val s = halveTo(src, w.toFloat(), h.toFloat())
                c.drawBitmap(s, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
                if (s !== src) s.recycle()
            }
            "Fit", "Fill" -> {
                val sc = if (mode == "Fit") min(w / sw, h / sh) else max(w / sw, h / sh)
                val dw = sw * sc; val dh = sh * sc
                val s = halveTo(src, dw, dh)
                c.drawBitmap(s, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint)
                if (s !== src) s.recycle()
            }
            else -> c.drawBitmap(src, (w - sw) / 2, (h - sh) / 2, paint)
        }
        return out
    }

    fun rotateFlip(b: Bitmap, deg: Float, flipH: Boolean, flipV: Boolean): Bitmap {
        val m = Matrix()
        if (deg != 0f) m.postRotate(deg)
        if (flipH || flipV) m.postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    fun grayscale(b: Bitmap): Bitmap {
        val o = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val p = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
        Canvas(o).drawBitmap(b, 0f, 0f, p)
        return o
    }

    /** Writes DPI into JPEG (JFIF) or PNG (pHYs). Other formats are returned unchanged. */
    fun setDpi(data: ByteArray, f: String, dpi: Int): ByteArray {
        if (f == "JPG") {
            if (data.size > 20 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte() &&
                data[3] == 0xE0.toByte() && String(data, 6, 4, Charsets.ISO_8859_1) == "JFIF") {
                val d = data.copyOf()
                d[13] = 1
                d[14] = (dpi shr 8).toByte(); d[15] = dpi.toByte()
                d[16] = (dpi shr 8).toByte(); d[17] = dpi.toByte()
                return d
            }
            return data
        }
        if (f == "PNG" && data.size > 33) {
            val ppm = (dpi / 0.0254).roundToInt()
            val chunk = ByteArray(21)
            fun put(o: Int, v: Int) { chunk[o] = (v shr 24).toByte(); chunk[o + 1] = (v shr 16).toByte(); chunk[o + 2] = (v shr 8).toByte(); chunk[o + 3] = v.toByte() }
            put(0, 9)
            "pHYs".toByteArray(Charsets.ISO_8859_1).copyInto(chunk, 4)
            put(8, ppm); put(12, ppm); chunk[16] = 1
            val crc = CRC32().apply { update(chunk, 4, 13) }.value.toInt()
            put(17, crc)
            var pos = 8
            while (pos + 12 <= data.size) {
                val len = ((data[pos].toInt() and 255) shl 24) or ((data[pos + 1].toInt() and 255) shl 16) or
                    ((data[pos + 2].toInt() and 255) shl 8) or (data[pos + 3].toInt() and 255)
                val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
                if (type == "pHYs" && len == 9) {
                    val d = data.copyOf(); chunk.copyInto(d, pos); return d
                }
                if (type == "IDAT") break
                pos += 12 + len
            }
            // insert directly after IHDR (8 signature + 25 IHDR chunk)
            return data.copyOfRange(0, 33) + chunk + data.copyOfRange(33, data.size)
        }
        return data
    }
}
