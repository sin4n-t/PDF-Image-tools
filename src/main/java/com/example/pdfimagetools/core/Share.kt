package com.example.pdfimagetools.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import java.io.File

object Share {
    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)

    fun open(ctx: Context, f: File): Boolean {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), Fx.mimeOf(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (e: ActivityNotFoundException) { false }
    }

    fun share(ctx: Context, files: List<File>) {
        val i = if (files.size == 1) {
            Intent(Intent.ACTION_SEND).setType(Fx.mimeOf(files[0])).putExtra(Intent.EXTRA_STREAM, uri(ctx, files[0]))
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uri(ctx, it) }))
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copyTo(ctx: Context, f: File, dest: Uri) {
        val out = ctx.contentResolver.openOutputStream(dest, "wt") ?: throw java.io.IOException("Cannot write to the chosen location")
        out.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    fun copyToTree(ctx: Context, files: List<File>, tree: Uri): Int {
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        var n = 0
        for (f in files) {
            val u = DocumentsContract.createDocument(ctx.contentResolver, dir, Fx.mimeOf(f), f.name) ?: continue
            copyTo(ctx, f, u); n++
        }
        return n
    }
}
