package com.raju.vaultx.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class PdfPageMode(val label: String) {
    A4_PORTRAIT("A4 Page (Portrait)"),
    FIT_IMAGE("Fit Each Image")
}

object ImageToPdfConverter {

    suspend fun convert(
        imageFiles: List<File>,
        outputPdf: File,
        pageMode: PdfPageMode = PdfPageMode.A4_PORTRAIT,
        marginPx: Int = 28
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFiles.isNotEmpty()) { "Select at least one image" }
            val pdfDoc = PdfDocument()
            try {
                for ((idx, imgFile) in imageFiles.withIndex()) {
                    if (!imgFile.isFile) continue
                    val bmp = decodeOrientedSampledBitmap(imgFile, maxDim = 1800) ?: continue
                    val (pageW, pageH) = when (pageMode) {
                        PdfPageMode.A4_PORTRAIT -> 1240 to 1754
                        PdfPageMode.FIT_IMAGE -> bmp.width.coerceAtLeast(300) to bmp.height.coerceAtLeast(300)
                    }
                    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    if (pageMode == PdfPageMode.FIT_IMAGE) {
                        canvas.drawBitmap(bmp, 0f, 0f, null)
                    } else {
                        val availW = (pageW - marginPx * 2).coerceAtLeast(100)
                        val availH = (pageH - marginPx * 2).coerceAtLeast(100)
                        val scale = minOf(availW.toFloat() / bmp.width, availH.toFloat() / bmp.height)
                        val drawW = (bmp.width * scale).toInt()
                        val drawH = (bmp.height * scale).toInt()
                        val left = (pageW - drawW) / 2
                        val top = (pageH - drawH) / 2
                        canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                    }
                    pdfDoc.finishPage(page)
                    bmp.recycle()
                }
                outputPdf.parentFile?.mkdirs()
                FileOutputStream(outputPdf).use { fos -> pdfDoc.writeTo(fos) }
            } finally {
                pdfDoc.close()
            }
            outputPdf
        }
    }

    private fun decodeOrientedSampledBitmap(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
        val raw = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null

        val rotDeg = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        return if (rotDeg != 0f) {
            val mat = Matrix().apply { postRotate(rotDeg) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, mat, true)
            if (rotated !== raw) raw.recycle()
            rotated
        } else raw
    }
}
