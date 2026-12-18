package io.rebrowser

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Render the six local Sessions without shipping recordings or a synthesizer dependency. */
internal fun renderSession(index: Int, output: OutputStream) {
    val rate = 22050
    val data = rate * 48 * 2
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(data + 36).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(data)
    output.write(header.array())
    val root = doubleArrayOf(220.0, 293.66, 246.94, 329.63, 196.0, 261.63)[index]
    val tune = doubleArrayOf(1.0, 1.5, 2.0, 1.25, 1.125, 1.5, 1.875, 1.25)
    val bank = tune.map { pitch ->
        val phase = PI * root * pitch / rate
        IntArray(rate * 3) { i ->
            val t = i.toDouble() / rate
            val env = minOf(t * 24, 1.0) * (1 - t / 3)
            (env * env * (4300 * sin(i * phase * 2) + 2400 * sin(i * phase) + 750 * sin(i * phase * 3))).toInt()
        }
    }
    val block = ByteBuffer.allocate(rate * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (second in 0 until 48) {
        block.clear()
        for (sample in 0 until rate) {
            var value = 0
            for (age in 0..minOf(2, second)) value += bank[(second - age) % 8][sample + age * rate]
            if (second == 47) value = value * (rate - sample) / rate
            block.putShort(value.toShort())
        }
        output.write(block.array())
    }
}
