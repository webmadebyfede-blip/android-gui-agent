package com.example.guiagent

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Verkleinert so, dass die längere Seite höchstens [maxSide] Pixel hat. */
fun Bitmap.scaledToMaxSide(maxSide: Int): Bitmap {
    val longest = max(width, height)
    if (longest <= maxSide) return this
    val s = maxSide.toFloat() / longest
    return Bitmap.createScaledBitmap(
        this, (width * s).roundToInt().coerceAtLeast(1), (height * s).roundToInt().coerceAtLeast(1), true
    )
}

/** Grober 24x24-Helligkeitsabdruck zum Erkennen von Bildänderungen. */
fun Bitmap.signature(): IntArray {
    val small = Bitmap.createScaledBitmap(this, 24, 24, true)
    val px = IntArray(24 * 24)
    small.getPixels(px, 0, 24, 0, 0, 24, 24)
    if (small !== this) small.recycle()
    return IntArray(px.size) {
        val c = px[it]
        (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
    }
}

fun IntArray.meanAbsDiff(other: IntArray): Double {
    var sum = 0L
    for (i in indices) sum += abs(this[i] - other[i])
    return sum.toDouble() / size
}
