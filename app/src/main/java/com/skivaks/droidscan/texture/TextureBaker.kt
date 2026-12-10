package com.skivaks.droidscan.texture

import com.skivaks.droidscan.capture.Keyframe
import com.skivaks.droidscan.core.Mat4
import com.skivaks.droidscan.model.Mesh

class BakedTexture(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

/**
 * Bakes per-vertex colors and a triangle-atlas texture from the RGB keyframes,
 * entirely on device. The atlas gives each face a small cell in a square
 * texture; the cell is rasterized by sampling the best keyframe.
 */
object TextureBaker {

    /** Assign each vertex the color of the best-viewing keyframe pixel. */
    fun bakeVertexColors(mesh: Mesh, keyframes: List<Keyframe>) {
        val p = mesh.positions
        val pc = FloatArray(3)
        for (v in 0 until mesh.vertexCount) {
            mesh.colors[v] = sampleBestColor(keyframes, p[v * 3], p[v * 3 + 1], p[v * 3 + 2], pc)
        }
    }

    /** Color of best keyframe observation of world point; 0xFF808080 fallback. */
    fun sampleBestColor(keyframes: List<Keyframe>, x: Float, y: Float, z: Float, pc: FloatArray): Int {
        var bestCol = 0xFF808080.toInt()
        var bestScore = -1f
        for (kf in keyframes) {
            Mat4.transformPoint(kf.camFromWorld, x, y, z, pc)
            val cz = pc[2]
            if (cz < 0.1f || cz > 4f) continue
            val u = (kf.rgbFx * pc[0] / cz + kf.rgbCx).toInt()
            val v = (kf.rgbFy * pc[1] / cz + kf.rgbCy).toInt()
            if (u < 0 || v < 0 || u >= kf.rgbWidth || v >= kf.rgbHeight) continue
            // Prefer observations whose depth agrees with the point (front-facing).
            val du = (u * kf.depthWidth / kf.rgbWidth).toInt()
            val dv = (v * kf.depthHeight / kf.rgbHeight).toInt()
            val d = kf.depthAtMeters(du, dv)
            val agree = d > 0f && kotlin.math.abs(d - cz) < 0.07f
            val score = (if (agree) 2f else 0f) * 100f + 1f / (cz + 0.1f)
            if (score > bestScore) {
                bestScore = score
                bestCol = kf.rgbAt(u, v)
            }
        }
        return bestCol
    }

    /**
     * Build a triangle atlas texture. Returns a new non-indexed mesh (with
     * per-face vertices and UVs into the atlas) plus the atlas bitmap pixels.
     */
    fun buildAtlas(mesh: Mesh, keyframes: List<Keyframe>, cellSize: Int = 16): Pair<Mesh, BakedTexture> {
        val faceCount = mesh.faceCount
        if (faceCount == 0) return mesh.copy() to BakedTexture(1, 1, IntArray(1) { 0xFF808080.toInt() })
        val gridDim = kotlin.math.ceil(kotlin.math.sqrt(faceCount.toFloat())).toInt().coerceAtLeast(1)
        var texSize = 1
        while (texSize < gridDim * cellSize) texSize = texSize shl 1
        val pixels = IntArray(texSize * texSize)
        java.util.Arrays.fill(pixels, 0xFF808080.toInt())

        val outPos = FloatArray(faceCount * 9)
        val outNor = FloatArray(faceCount * 9)
        val outCol = IntArray(faceCount * 3)
        val outUv = FloatArray(faceCount * 6)

        val p = mesh.positions
        val n = mesh.normals
        val idx = mesh.indices
        val pc = FloatArray(3)

        for (f in 0 until faceCount) {
            val a = idx[f * 3]; val b = idx[f * 3 + 1]; val c = idx[f * 3 + 2]
            for (k in 0 until 3) {
                val src = intArrayOf(a, b, c)[k]
                System.arraycopy(p, src * 3, outPos, (f * 3 + k) * 3, 3)
                System.arraycopy(n, src * 3, outNor, (f * 3 + k) * 3, 3)
                outCol[f * 3 + k] = mesh.colors[src]
            }
            val cellX = (f % gridDim) * cellSize
            val cellY = (f / gridDim) * cellSize
            outUv[f * 6] = (cellX + 0.15f * cellSize) / texSize
            outUv[f * 6 + 1] = 1f - (cellY + 0.15f * cellSize) / texSize
            outUv[f * 6 + 2] = (cellX + 0.85f * cellSize) / texSize
            outUv[f * 6 + 3] = 1f - (cellY + 0.15f * cellSize) / texSize
            outUv[f * 6 + 4] = (cellX + 0.50f * cellSize) / texSize
            outUv[f * 6 + 5] = 1f - (cellY + 0.85f * cellSize) / texSize

            rasterizeCell(pixels, texSize, cellSize, cellX, cellY, keyframes,
                p, a, b, c, pc)
        }
        val outMesh = Mesh(outPos, outNor, IntArray(faceCount * 3) { it }, outCol, outUv)
        return outMesh to BakedTexture(texSize, texSize, pixels)
    }

    /** Rasterize one triangle into its atlas cell by barycentric sampling. */
    private fun rasterizeCell(
        pixels: IntArray,
        texSize: Int,
        cellSize: Int,
        cellX: Int,
        cellY: Int,
        keyframes: List<Keyframe>,
        p: FloatArray,
        a: Int,
        b: Int,
        c: Int,
        pc: FloatArray,
    ) {
        val ax = p[a * 3]; val ay = p[a * 3 + 1]; val az = p[a * 3 + 2]
        val bx = p[b * 3]; val by = p[b * 3 + 1]; val bz = p[b * 3 + 2]
        val cx2 = p[c * 3]; val cy2 = p[c * 3 + 1]; val cz2 = p[c * 3 + 2]
        // Local triangle coords in the cell.
        val l0x = 0.15f; val l0y = 0.15f
        val l1x = 0.85f; val l1y = 0.15f
        val l2x = 0.50f; val l2y = 0.85f
        val e01x = l1x - l0x; val e01y = l1y - l0y
        val e02x = l2x - l0x; val e02y = l2y - l0y
        val denom = e01x * e02y - e01y * e02x
        if (kotlin.math.abs(denom) < 1e-12f) return
        for (py in 0 until cellSize) {
            for (px in 0 until cellSize) {
                val lx = px + 0.5f
                val ly = py + 0.5f
                val wx = lx - l0x; val wy = ly - l0y
                val u = (wx * e02y - wy * e02x) / denom
                val v = (wy * e01x - wx * e01y) / denom
                if (u < -0.001f || v < -0.001f || u + v > 1.001f) continue
                val w0 = 1f - u - v
                val wxPos = ax * w0 + bx * u + cx2 * v
                val wyPos = ay * w0 + by * u + cy2 * v
                val wzPos = az * w0 + bz * u + cz2 * v
                val color = sampleBestColor(keyframes, wxPos, wyPos, wzPos, pc)
                pixels[(cellY + py) * texSize + (cellX + px)] = color
            }
        }
    }
}
