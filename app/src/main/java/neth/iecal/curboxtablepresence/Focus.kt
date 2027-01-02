package neth.iecal.curboxtablepresence

import java.io.*
import kotlin.math.abs
import kotlin.math.sqrt

private const val CELLS = 16 * 12
private const val SIZE = CELLS + 12

/** 192 lighting-normalised brightness cells, then box centre and size, motion, then FaceReader values. */
fun features(gray: FloatArray, previous: FloatArray?, box: Box, face: FloatArray): FloatArray {
    val mean = gray.average().toFloat()
    val sd = sqrt(gray.fold(0f) { s, v -> s + (v - mean) * (v - mean) } / CELLS).coerceAtLeast(1f)
    val motion = previous?.let { p -> gray.indices.fold(0f) { s, i -> s + abs(gray[i] - p[i]) } / CELLS / sd } ?: 0f
    val rest = floatArrayOf(box.cx, box.cy, box.r - box.l, box.b - box.t, motion) + face
    return FloatArray(SIZE) { i -> if (i < CELLS) (gray[i] - mean) / sd else rest[i - CELLS] }
}

private fun distance(a: FloatArray, b: FloatArray): Float {
    var look = 0f; var pose = 0f
    for (i in 0 until CELLS) look += (a[i] - b[i]) * (a[i] - b[i])
    for (i in CELLS until CELLS + 4) pose += (a[i] - b[i]) * (a[i] - b[i])
    return sqrt(look / CELLS) + 3 * sqrt(pose) + abs(a[CELLS + 4] - b[CELLS + 4]) + faceGap(a, b)
}

private fun faceGap(a: FloatArray, b: FloatArray): Float {
    val f = CELLS + 5
    if (a[f] != b[f]) return 0.6f // face visible in one and not the other
    if (a[f] == 0f) return 0f
    var head = 0f
    for (i in f + 1..f + 3) head += (a[i] - b[i]) * (a[i] - b[i])
    // Eyes count less: lowered lids while reading can look closed.
    val gaze = abs(a[f + 5] - b[f + 5]) + abs(a[f + 6] - b[f + 6])
    return 1.5f * sqrt(head) + 0.5f * abs(a[f + 4] - b[f + 4]) + 0.5f * gaze
}

private fun nearest(x: FloatArray, set: List<FloatArray>) = set.minOfOrNull { distance(x, it) } ?: Float.MAX_VALUE

/** Keeps a sample only if it differs enough from those kept; widens until it fits in 150. */
private fun condense(samples: List<FloatArray>): List<FloatArray> {
    var radius = 0.25f
    while (true) {
        val kept = mutableListOf<FloatArray>()
        for (s in samples) {
            if (nearest(s, kept) > radius) kept.add(s)
            if (kept.size > 150) break
        }
        if (kept.size <= 150) return kept
        radius *= 1.3f
    }
}

class FocusProfile(val study: List<FloatArray>, val other: List<FloatArray>, val limit: Float) {
    /** leniency above 1 forgives more. */
    fun isStudying(x: FloatArray, leniency: Float): Boolean {
        val d = nearest(x, study)
        return d <= limit * leniency && d <= nearest(x, other) * leniency
    }

    fun withOther(samples: List<FloatArray>) = FocusProfile(study, condense(samples), limit)

    fun save(file: File) = DataOutputStream(file.outputStream().buffered()).use { o ->
        o.writeFloat(limit)
        for (set in listOf(study, other)) {
            o.writeInt(set.size)
            set.forEach { s -> s.forEach(o::writeFloat) }
        }
    }

    companion object {
        /** Every 5th block of 120 samples is held out to learn how much normal studying varies. */
        fun learn(samples: List<FloatArray>): FocusProfile {
            val (held, train) = samples.indices.partition { it / 120 % 5 == 4 }
            val base = condense(train.map { samples[it] })
            val gaps = held.ifEmpty { train }.map { nearest(samples[it], base) }.sorted()
            val limit = (gaps[(gaps.size - 1) * 95 / 100] * 1.15f).coerceAtLeast(0.6f)
            return FocusProfile(condense(samples), emptyList(), limit)
        }

        fun load(file: File): FocusProfile? = runCatching {
            DataInputStream(file.inputStream().buffered()).use { i ->
                val limit = i.readFloat()
                fun set() = List(i.readInt()) { FloatArray(SIZE) { i.readFloat() } }
                FocusProfile(set(), set(), limit)
            }
        }.getOrNull()
    }
}
