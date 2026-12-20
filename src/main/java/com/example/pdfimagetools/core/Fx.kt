package com.example.pdfimagetools.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.Locale

object Fx {
    fun displayName(ctx: Context, uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val s = c.getString(0); if (!s.isNullOrBlank()) return s }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    fun sizeOf(ctx: Context, uri: Uri): Long {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        }
        return 0L
    }

    fun isPdf(ctx: Context, uri: Uri, name: String) =
        ctx.contentResolver.getType(uri) == "application/pdf" || name.endsWith(".pdf", true)

    fun human(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f MB", b / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    }

    fun sanitize(n: String): String {
        val s = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().trim('.')
        return s.ifEmpty { "file" }
    }

    fun stem(n: String) = n.substringBeforeLast('.', n)
    fun ext(n: String) = n.substringAfterLast('.', "")

    fun uniqueFile(dir: File, stem: String, ext: String): File {
        dir.mkdirs()
        var f = File(dir, "$stem.$ext")
        var i = 1
        while (f.exists()) { f = File(dir, "$stem ($i).$ext"); i++ }
        return f
    }

    fun mimeOfName(n: String) = when (ext(n).lowercase()) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
    fun mimeOf(f: File) = mimeOfName(f.name)

    fun outRoot(ctx: Context) = File(ctx.filesDir, "output").apply { mkdirs() }
    fun outDir(ctx: Context, toolId: String) = File(outRoot(ctx), toolId).apply { mkdirs() }
    fun inCache(ctx: Context) = File(ctx.cacheDir, "in").apply { mkdirs() }
    fun editorCache(ctx: Context) = File(ctx.cacheDir, "editor").apply { mkdirs() }

    fun dirSize(f: File): Long = if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0L)

    fun copyUri(ctx: Context, uri: Uri, dest: File) {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the selected file")
        input.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
    }
}
