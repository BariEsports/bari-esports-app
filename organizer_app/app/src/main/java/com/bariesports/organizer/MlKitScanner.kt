package com.bariesports.organizer

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Runs bundled on-device Google ML Kit Text Recognition (100% offline, $0, no API key).
 */
object MlKitScanner {

    fun scanScreenshots(
        context: Context,
        uris: List<Uri>,
        teams: List<TeamRecord>,
        onComplete: (List<ReviewedScanRow>) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (uris.isEmpty()) {
            onComplete(emptyList())
            return
        }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val batches = mutableListOf<List<ScannedRow>>()
        var index = 0

        fun processNext() {
            if (index >= uris.size) {
                recognizer.close()
                onComplete(ScreenshotResultParser.mergeAndMatch(batches, teams))
                return
            }

            val uri = uris[index++]
            val bounds = readImageSize(context, uri)
            val image = runCatching { InputImage.fromFilePath(context, uri) }
                .getOrElse { err ->
                    recognizer.close()
                    onError("Could not load image: ${err.message}")
                    return
                }

            val imgW = (bounds?.first ?: image.width).toFloat()
            val imgH = (bounds?.second ?: image.height).toFloat()

            recognizer.process(image)
                .addOnSuccessListener { result ->
                    val boxes = mutableListOf<OcrLineBox>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val r = line.boundingBox ?: continue
                            boxes.add(
                                OcrLineBox(
                                    text = line.text,
                                    left = r.left.toFloat(),
                                    top = r.top.toFloat(),
                                    right = r.right.toFloat(),
                                    bottom = r.bottom.toFloat(),
                                )
                            )
                        }
                    }
                    batches.add(ScreenshotResultParser.parseSingleScreenshot(boxes, imgW, imgH))
                    processNext()
                }
                .addOnFailureListener { err ->
                    recognizer.close()
                    onError("OCR failed: ${err.message}")
                }
        }

        processNext()
    }

    private fun readImageSize(context: Context, uri: Uri): Pair<Int, Int>? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
        if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }.getOrNull()
}
