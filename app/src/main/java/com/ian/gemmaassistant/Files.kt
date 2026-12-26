package com.ian.gemmaassistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

fun extractText(ctx: Context, name: String, input: InputStream): String {
    val text = if (name.endsWith(".pdf", true)) {
        PDFBoxResourceLoader.init(ctx)
        PDDocument.load(input).use { PDFTextStripper().getText(it) }
    } else ZipInputStream(input).use { zip ->
        generateSequence { zip.nextEntry }.first { it.name == "word/document.xml" }
        zip.bufferedReader().readText().replace("</w:p>", "\n").replace(Regex("<[^>]+>"), "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
    require(text.isNotBlank()) { "Tidak ada teks (mungkin hasil scan)" }
    return text.take(500_000)
}

// perkecil foto supaya hemat memori
fun saveImage(ctx: Context, uri: Uri, dir: File): String {
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 1280) d.setTargetSize(info.size.width * 1280 / big, info.size.height * 1280 / big)
        }
    } else ctx.contentResolver.openInputStream(uri)!!.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })!!
    }
    val out = File(dir, "foto.jpg")
    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    return out.path
}
