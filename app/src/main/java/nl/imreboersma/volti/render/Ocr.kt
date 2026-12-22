package nl.imreboersma.volti.render

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.graphics.Bitmap
import androidx.core.graphics.scale
import nl.imreboersma.volti.data.MAX_TEXT_LINES
import nl.imreboersma.volti.data.TextLine
import java.io.Closeable
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The longest side of the image that the detection model sees, as PaddleOCR's mobile model expects. */
private const val DETECT_SIDE = 960

/** The detection model wants sides in multiples of this. */
private const val DETECT_STEP = 32

/** The height of a line that the recognition model reads. */
private const val LINE_HEIGHT = 48

/** A line wider than this many times its height is cut off: no name on a first page is that long. */
private const val MAX_LINE_RATIO = 40

/** Below this, the model is not sure what it read: stave lines, notes and stamps. */
private const val SURE = 0.8f

private const val BYTE = 0xff
private const val GREEN = 8
private const val RED = 16
private const val CHANNELS = 3
private const val MAX_LEVEL = 255f

/** A pixel whose colours differ by more than this is coloured ink, not black or grey. */
private const val COLORED = 60
private const val WHITE = -1

/** A block that is less wide than this many times its height can be two lines of a name. */
private const val TWO_LINES = 8

/** A grey level darker than this is ink. */
private const val INK = 128

/** The mean and spread of each colour (blue, green, red) that the detection model was trained with. */
private val DETECT_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
private val DETECT_SPREAD = floatArrayOf(0.229f, 0.224f, 0.225f)

/** A rectangle in whole pixels: [left] and [top] inside, [right] and [bottom] outside. */
data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Reads the text in a drawn page with PaddleOCR's PP-OCRv5 models: one finds the lines of text, the other reads each
 * line. Both are in the APK (assets/ocr, see docs/ocr-models.md). It runs only in PdfRenderService's isolated process.
 */
class Ocr(assets: AssetManager) : Closeable {
    // No telemetry: Volti sends nothing about the musician anywhere.
    private val env = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    private val detect = env.createSession(assets.open("ocr/det.onnx").use { it.readBytes() })
    private val read = runCatching { env.createSession(assets.open("ocr/rec.onnx").use { it.readBytes() }) }
        .onFailure { detect.close() }.getOrThrow()

    /** The letters of the recognition model, in its order, and the space that it adds after them. */
    private val letters = assets.open("ocr/latin_dict.txt").bufferedReader().readLines() + " "

    /**
     * The lines of text in [image], a part of a page that starts at its top and is [share] of its height. The places
     * are fractions of the whole page, as the text of a PDF gives them. It makes the coloured ink in [image] white.
     */
    fun lines(image: Bitmap, share: Float): List<TextLine> {
        removeColor(image)
        val (map, width, height) = probabilities(image)
        val scaleX = image.width / width.toFloat()
        val scaleY = image.height / height.toFloat()
        return textRegions(map, width, height, MAX_TEXT_LINES).flatMap { region ->
            val box = PixelBox(
                (region.left * scaleX).toInt(),
                (region.top * scaleY).toInt(),
                ceil(region.right * scaleX).toInt().coerceAtMost(image.width),
                ceil(region.bottom * scaleY).toInt().coerceAtMost(image.height),
            )
            val line = sureLine(image, box, share)
            // OCR can find two lines close together as one block, for example a grey stamp just under the composer.
            // Then OCR reads each half alone.
            if (line != null || box.height < box.width / TWO_LINES) {
                listOfNotNull(line)
            } else {
                val middle = emptiestRow(image, box)
                listOfNotNull(
                    sureLine(image, box.copy(bottom = middle), share),
                    sureLine(image, box.copy(top = middle), share),
                )
            }
        }
    }

    /** The row of [box] where two lines found as one meet: see [cutRow]. */
    private fun emptiestRow(image: Bitmap, box: PixelBox): Int {
        val row = IntArray(box.width)
        val ink = IntArray(box.height) { y ->
            image.getPixels(row, 0, box.width, box.left, box.top + y, box.width, 1)
            row.count { (it shr GREEN and BYTE) < INK }
        }
        return box.top + cutRow(ink)
    }

    /** The line in [box], or null when the model is not sure of it. */
    private fun sureLine(image: Bitmap, box: PixelBox, share: Float): TextLine? {
        val (text, sure) = readLine(image, box)
        if (sure < SURE || text.isEmpty()) return null
        return TextLine(
            text,
            box.left / image.width.toFloat(),
            box.top / image.height.toFloat() * share,
            box.height / image.height.toFloat() * share,
            box.width / image.width.toFloat(),
        )
    }

    /**
     * Makes the coloured ink in [image] white. A stamp of the orchestra that bought the part is often red, blue or
     * green, and it can cover the composer. The print is black, and black under the stamp stays black.
     */
    private fun removeColor(image: Bitmap) {
        val pixels = IntArray(image.width * image.height).also {
            image.getPixels(it, 0, image.width, 0, 0, image.width, image.height)
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = p shr RED and BYTE
            val g = p shr GREEN and BYTE
            val b = p and BYTE
            if (maxOf(r, g, b) - minOf(r, g, b) > COLORED) pixels[i] = WHITE
        }
        image.setPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
    }

    /** The probability of text for each pixel of [image], scaled to fit the detection model. */
    private fun probabilities(image: Bitmap): Triple<FloatArray, Int, Int> {
        val ratio = DETECT_SIDE / maxOf(image.width, image.height).toFloat()
        val width = steps(image.width * ratio)
        val height = steps(image.height * ratio)
        val scaled = image.scale(width, height)
        val input = tensor(scaled, DETECT_MEAN, DETECT_SPREAD)
        if (scaled !== image) scaled.recycle()
        input.use { detect.run(mapOf(detect.inputNames.first() to it)) }.use { result ->
            val output = result[0] as OnnxTensor
            val map = FloatArray(width * height).also { output.floatBuffer.get(it) }
            return Triple(map, width, height)
        }
    }

    private fun steps(side: Float) = ((side / DETECT_STEP).roundToInt() * DETECT_STEP).coerceAtLeast(DETECT_STEP)

    /** The text in [box] of [image], and how sure the model is of it. */
    private fun readLine(image: Bitmap, box: PixelBox): Pair<String, Float> {
        if (box.width < 2 || box.height < 2) return "" to 0f
        val width = (LINE_HEIGHT * box.width / box.height.toFloat()).roundToInt()
            .coerceIn(LINE_HEIGHT / 4, LINE_HEIGHT * MAX_LINE_RATIO)
        val crop = Bitmap.createBitmap(image, box.left, box.top, box.width, box.height)
        val line = crop.scale(width, LINE_HEIGHT)
        // The recognition model was trained on -1 to 1: a mean of a half and a spread of a half.
        val input = tensor(line, floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f))
        if (line !== image) line.recycle()
        if (crop !== image && crop !== line) crop.recycle()
        input.use { read.run(mapOf(read.inputNames.first() to it)) }.use { result ->
            val output = result[0] as OnnxTensor
            val (_, steps, classes) = output.info.shape.map(Long::toInt)
            val probabilities = FloatArray(steps * classes).also { output.floatBuffer.get(it) }
            return decodeText(probabilities, steps, classes, letters)
        }
    }

    /** [image] as the models want it: blue, green and red planes, each level as (level / 255 - mean) / spread. */
    private fun tensor(image: Bitmap, mean: FloatArray, spread: FloatArray): OnnxTensor {
        val pixels = IntArray(image.width * image.height).also {
            image.getPixels(it, 0, image.width, 0, 0, image.width, image.height)
        }
        val plane = pixels.size
        val values = FloatArray(plane * CHANNELS)
        for (i in pixels.indices) {
            val p = pixels[i]
            // Blue, green, red: the order that PaddleOCR reads images in.
            values[i] = ((p and BYTE) / MAX_LEVEL - mean[0]) / spread[0]
            values[plane + i] = ((p shr GREEN and BYTE) / MAX_LEVEL - mean[1]) / spread[1]
            values[2 * plane + i] = ((p shr RED and BYTE) / MAX_LEVEL - mean[2]) / spread[2]
        }
        val shape = longArrayOf(1, CHANNELS.toLong(), image.height.toLong(), image.width.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape)
    }

    override fun close() {
        detect.close()
        read.close()
    }
}
