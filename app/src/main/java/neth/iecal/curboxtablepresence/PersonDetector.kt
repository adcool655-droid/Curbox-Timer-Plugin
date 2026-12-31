package neth.iecal.curboxtablepresence

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bundled SSD MobileNet V2 (COCO). Only the person class and its boxes are read. */
class PersonDetector(context: Context) {
    private val model = context.assets.open("person.tflite").use { it.readBytes() }
    private val tflite = Interpreter(ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder()).put(model))
    private val n = tflite.getOutputTensor(0).shape()[1]

    fun judge(frame: Bitmap, zone: Box): Pair<Seen, Box?> {
        val small = Bitmap.createScaledBitmap(frame, 300, 300, true)
        val px = IntArray(300 * 300).also { small.getPixels(it, 0, 300, 0, 0, 300, 300) }
        val input = ByteBuffer.allocateDirect(px.size * 3).order(ByteOrder.nativeOrder())
        var light = 0L
        for (c in px) {
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            light += r + g + b
            input.put(r.toByte()).put(g.toByte()).put(b.toByte())
        }
        if (light / (px.size * 3) < 25) return Seen.UNCERTAIN to null // too dark
        val boxes = Array(1) { Array(n) { FloatArray(4) } }
        val classes = Array(1) { FloatArray(n) }
        val scores = Array(1) { FloatArray(n) }
        val count = FloatArray(1)
        input.rewind()
        tflite.runForMultipleInputsOutputs(arrayOf(input), mapOf(0 to boxes, 1 to classes, 2 to scores, 3 to count))
        val people = (0 until count[0].toInt().coerceAtMost(n)).filter { classes[0][it].toInt() == 0 }
            .map { i -> boxes[0][i].let { Box(it[1], it[0], it[3], it[2]) } to scores[0][i] }
        // Main person: the confident one closest to the calibrated zone.
        val main = people.filter { it.second >= 0.5f }.map { it.first }
            .minByOrNull { (it.cx - zone.cx) * (it.cx - zone.cx) + (it.cy - zone.cy) * (it.cy - zone.cy) }
        if (main == null) return (if (people.any { it.second >= 0.3f }) Seen.UNCERTAIN else Seen.ABSENT) to null
        val present = zone.has(main.cx, main.cy) && main.overlap(zone) / zone.area >= 0.5f
        return (if (present) Seen.PRESENT else Seen.ABSENT) to main
    }

    fun close() = tflite.close()
}
