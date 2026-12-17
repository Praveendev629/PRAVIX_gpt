package com.pravix.gpt.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Exports chat text to a clean white PDF (header, page numbers, and a
 * "Developed by Praveen" credit in every page footer) under filesDir/pdfs.
 * Returns the created file; opening it goes through FileProvider.
 */
fun exportToPdf(context: Context, title: String, sections: List<Pair<String, String>>): File {
    val dir = File(context.filesDir, "pdfs").apply { mkdirs() }
    val file = File(dir, "pravix_export_${System.currentTimeMillis()}.pdf")

    val body = SpannableStringBuilder()
    val accent = android.graphics.Color.rgb(155, 48, 255)
    for ((role, text) in sections) {
        val roleStart = body.length
        body.append(role).append("\n")
        body.setSpan(StyleSpan(Typeface.BOLD), roleStart, roleStart + role.length, 0)
        body.setSpan(ForegroundColorSpan(accent), roleStart, roleStart + role.length, 0)
        body.append(cleanForPdf(text)).append("\n\n")
    }

    val pageW = 595
    val pageH = 842
    val margin = 48f
    val contentW = (pageW - margin * 2).toInt()
    val headerBottom = 64f
    val footerY = pageH - 28f
    val usableH = footerY - headerBottom - 48f

    val bodyPaint = TextPaint().apply {
        textSize = 13f
        color = Color.BLACK
        typeface = Typeface.DEFAULT
    }
    val headPaint = TextPaint().apply {
        textSize = 17f
        isFakeBoldText = true
        color = Color.rgb(20, 12, 32)
    }
    val footPaint = TextPaint().apply {
        textSize = 9f
        color = Color.rgb(130, 130, 140)
        textAlign = Paint.Align.CENTER
    }
    val doc = PdfDocument()
    var offset = 0
    var pageNum = 1
    val total = body.length
    while (offset < total) {
        val remaining = body.subSequence(offset, total)
        val fullLayout = StaticLayout.Builder.obtain(remaining, 0, remaining.length, bodyPaint, contentW).build()
        var linesFit = 0
        var h = 0f
        while (linesFit < fullLayout.lineCount) {
            val lh = (fullLayout.getLineBottom(linesFit + 1) - fullLayout.getLineBottom(linesFit)).toFloat()
            if (h + lh > usableH) break
            h += lh
            linesFit++
        }
        if (linesFit == 0) linesFit = 1
        val endOff = fullLayout.getLineEnd(linesFit - 1).coerceAtLeast(1)
        val pageText = remaining.subSequence(0, endOff)
        val pageLayout = StaticLayout.Builder.obtain(pageText, 0, pageText.length, bodyPaint, contentW).build()

        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        val canvas = page.canvas
        canvas.drawColor(Color.WHITE)

        // Header + footer
        canvas.drawText(title, margin, 40f, headPaint)
        canvas.drawLine(margin, 50f, pageW - margin, 50f, footPaint)
        canvas.drawText("Developed by Praveen • PRAVIX GPT — page $pageNum", pageW / 2f, footerY, footPaint)

        canvas.save()
        canvas.translate(margin, headerBottom + 12f)
        pageLayout.draw(canvas)
        canvas.restore()

        doc.finishPage(page)
        offset += endOff
        pageNum++
    }
    FileOutputStream(file).use { out -> doc.writeTo(out) }
    doc.close()
    return file
}

fun openPdfIntent(context: Context, file: File): Intent {
    val uri = FileProvider.getUriForFile(context, "com.pravix.gpt.fileprovider", file)
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Plain readable text for print: Markdown markers off, code content kept. */
fun cleanForPdf(raw: String): String {
    val noFences = raw.lines().filter { !it.trim().startsWith("```") }.joinToString("\n")
    var s = Regex("\\[([^\\]]+)\\]\\([^)]*\\)").replace(noFences, "$1")
    s = s.replace("**", "").replace("__", "").replace("~~", "").replace("`", "")
    s = s.lines().joinToString("\n") { line ->
        line.trim()
            .removePrefix("# ").removePrefix("## ").removePrefix("### ")
            .removePrefix("> ").removePrefix("- ").removePrefix("* ").removePrefix("+ ")
    }
    return s.trim()
}
