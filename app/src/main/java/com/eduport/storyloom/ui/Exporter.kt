package com.eduport.storyloom.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.eduport.storyloom.data.Story
import java.io.File

/** Exports a story (text + pictures) as PDF or plain text and opens the share sheet. */
object Exporter {

    private fun safeName(s: Story) = s.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Story" }

    fun shareText(context: Context, story: Story) {
        val body = buildString {
            appendLine(story.title); appendLine()
            story.messages.filter { !it.fromUser && !it.blocked }.forEach { appendLine(it.text); appendLine() }
        }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, "${safeName(story)}.txt").apply { writeText(body) }
        share(context, f, "text/plain")
    }

    fun sharePdf(context: Context, story: Story) {
        val pageW = 595; val pageH = 842; val margin = 48
        val doc = PdfDocument()
        val text = Paint().apply { textSize = 12f; isAntiAlias = true }
        val titleP = Paint().apply { textSize = 22f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
        var y = margin.toFloat()

        fun newPage() {
            doc.finishPage(page); pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            y = margin.toFloat()
        }

        fun drawWrapped(s: String, p: Paint, lineH: Float) {
            val maxW = pageW - margin * 2
            for (para in s.split("\n")) {
                var line = ""
                for (word in para.split(" ")) {
                    val test = if (line.isEmpty()) word else "$line $word"
                    if (p.measureText(test) > maxW && line.isNotEmpty()) {
                        if (y + lineH > pageH - margin) newPage()
                        page.canvas.drawText(line, margin.toFloat(), y + lineH, p); y += lineH
                        line = word
                    } else line = test
                }
                if (y + lineH > pageH - margin) newPage()
                page.canvas.drawText(line, margin.toFloat(), y + lineH, p); y += lineH
            }
        }

        drawWrapped(story.title, titleP, 28f); y += 12f
        story.messages.filter { !it.fromUser && !it.blocked }.forEach { m ->
            val paras = m.text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
            paras.forEachIndexed { i, para ->
                drawWrapped(para.trim(), text, 17f); y += 8f
                m.illustrations.filter { it.afterParagraph == i }.forEach { il ->
                    val bmp = BitmapFactory.decodeFile(il.path) ?: return@forEach
                    val size = 300
                    if (y + size > pageH - margin) newPage()
                    val left = (pageW - size) / 2
                    page.canvas.drawBitmap(bmp, null, Rect(left, y.toInt(), left + size, y.toInt() + size), null)
                    y += size + 12f
                }
            }
            y += 16f
        }
        doc.finishPage(page)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, "${safeName(story)}.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        share(context, f, "application/pdf")
    }

    fun shareFile(context: Context, f: File, mime: String) = share(context, f, mime)

    private fun share(context: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(i, "Share story").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
