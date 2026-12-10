package com.skivaks.droidscan.capture

import android.media.Image

/**
 * One synchronized RGB-D frame captured from ARCore, in tracking-world space (meters).
 * Depth is stored in millimeters as unsigned 16-bit samples (0 = invalid).
 */
class Keyframe(
    val depth: ShortArray,
    val depthWidth: Int,
    val depthHeight: Int,
    val depthFx: Float,
    val depthFy: Float,
    val depthCx: Float,
    val depthCy: Float,
    val rgb: IntArray,
    val rgbWidth: Int,
    val rgbHeight: Int,
    val rgbFx: Float,
    val rgbFy: Float,
    val rgbCx: Float,
    val rgbCy: Float,
    val worldFromCam: FloatArray,
    val camFromWorld: FloatArray,
    val camPos: FloatArray,
) {
    fun depthAtMeters(u: Int, v: Int): Float {
        if (u < 0 || v < 0 || u >= depthWidth || v >= depthHeight) return 0f
        val mm = depth[v * depthWidth + u].toInt() and 0xFFFF
        return if (mm == 0) 0f else mm * 0.001f
    }

    fun rgbAt(u: Int, v: Int): Int {
        val cu = if (u < 0) 0 else if (u >= rgbWidth) rgbWidth - 1 else u
        val cv = if (v < 0) 0 else if (v >= rgbHeight) rgbHeight - 1 else v
        return rgb[cv * rgbWidth + cu]
    }

    companion object {
        const val RGB_MAX_W = 320

        fun convertYuvToRgb(image: Image, outW: Int, outH: Int): IntArray {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val yBuf = yPlane.buffer
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer
            val yRowStride = yPlane.rowStride
            val yPixelStride = yPlane.pixelStride
            val uRowStride = uPlane.rowStride
            val uPixelStride = uPlane.pixelStride
            val vRowStride = vPlane.rowStride
            val vPixelStride = vPlane.pixelStride
            val inW = image.width
            val inH = image.height
            val out = IntArray(outW * outH)
            val sx = inW.toFloat() / outW
            val sy = inH.toFloat() / outH
            var oy = 0
            for (j in 0 until outH) {
                val iy = (j * sy + 0.5f).toInt().coerceAtMost(inH - 1)
                var ox = 0
                for (i in 0 until outW) {
                    val ix = (i * sx + 0.5f).toInt().coerceAtMost(inW - 1)
                    val y = (yBuf.get(iy * yRowStride + ix * yPixelStride).toInt() and 0xFF)
                    val u = (uBuf.get(iy * uRowStride / 2 + ix * uPixelStride / 2).toInt() and 0xFF) - 128
                    val v = (vBuf.get(iy * vRowStride / 2 + ix * vPixelStride / 2).toInt() and 0xFF) - 128
                    var r = y + 1.402f * v
                    var g = y - 0.344136f * u - 0.714136f * v
                    var b = y + 1.772f * u
                    r = if (r < 0f) 0f else if (r > 255f) 255f else r
                    g = if (g < 0f) 0f else if (g > 255f) 255f else g
                    b = if (b < 0f) 0f else if (b > 255f) 255f else b
                    out[oy + ox] = 0xFF000000.toInt() or
                        (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
                    ox++
                }
                oy += outW
            }
            return out
        }
    }
}
