package com.musicplayer.data.youtube

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.ByteArrayOutputStream

/** Turns a YouTube thumbnail into square album art (like YouTube Music does). */
object CoverArt {

    private const val MAX_SIDE = 720

    /** Returns JPEG bytes of a centered square crop, or null if the image can't be decoded. */
    fun toSquareJpeg(imageBytes: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return null
        try {
            // Lower-res thumbnails (hqdefault 480x360) are 16:9 frames letterboxed into 4:3;
            // cut the black bars first so they don't end up in the cover.
            val top = darkRows(src, fromTop = true)
            val bottom = darkRows(src, fromTop = false)
            val contentH = src.height - top - bottom
            val side = minOf(src.width, contentH)
            val x = (src.width - side) / 2
            val y = top + (contentH - side) / 2

            val square = Bitmap.createBitmap(src, x, y, side, side)
            val scaled = if (side > MAX_SIDE) Bitmap.createScaledBitmap(square, MAX_SIDE, MAX_SIDE, true) else square
            return ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.toByteArray()
            }.also {
                if (scaled !== square) scaled.recycle()
                if (square !== src) square.recycle()
            }
        } finally {
            src.recycle()
        }
    }

    /** Number of (nearly) black rows at the top or bottom, capped at 20% of the height. */
    private fun darkRows(bmp: Bitmap, fromTop: Boolean): Int {
        val maxRows = bmp.height / 5
        val row = IntArray(bmp.width)
        var count = 0
        while (count < maxRows) {
            val y = if (fromTop) count else bmp.height - 1 - count
            bmp.getPixels(row, 0, bmp.width, 0, y, bmp.width, 1)
            val avg = row.sumOf { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 } / row.size
            if (avg > 18) break
            count++
        }
        return count
    }
}
