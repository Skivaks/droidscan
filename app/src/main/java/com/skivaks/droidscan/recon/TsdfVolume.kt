package com.skivaks.droidscan.recon

import com.skivaks.droidscan.capture.Keyframe
import com.skivaks.droidscan.core.Mat4

/**
 * Truncated signed distance field voxel volume in world (tracking) space.
 * Values are normalized to [-1, 1]; negative = inside the surface.
 */
class TsdfVolume(
    val nx: Int,
    val ny: Int,
    val nz: Int,
    val origin: FloatArray,
    val voxelSize: Float,
) {
    val tsdf = FloatArray(nx * ny * nz)
    val weight = FloatArray(nx * ny * nz)

    private val p = FloatArray(3)

    fun voxelToWorld(ix: Int, iy: Int, iz: Int, out: FloatArray) {
        out[0] = origin[0] + ix * voxelSize
        out[1] = origin[1] + iy * voxelSize
        out[2] = origin[2] + iz * voxelSize
    }

    /** Fuse one RGB-D keyframe into the volume. */
    fun integrate(kf: Keyframe, truncMeters: Float, minDepth: Float, maxDepth: Float) {
        val camFromWorld = kf.camFromWorld
        val w = kf.depthWidth
        val h = kf.depthHeight
        for (iz in 0 until nz) {
            val zPos = origin[2] + iz * voxelSize
            for (iy in 0 until ny) {
                val yPos = origin[1] + iy * voxelSize
                for (ix in 0 until nx) {
                    val idx = ix + iy * nx + iz * nx * ny
                    p[0] = origin[0] + ix * voxelSize
                    p[1] = yPos
                    p[2] = zPos
                    Mat4.transformPoint(camFromWorld, p[0], p[1], p[2], p)
                    val z = p[2]
                    if (z < minDepth || z > maxDepth) continue
                    val u = (kf.depthFx * p[0] / z + kf.depthCx).toInt()
                    val v = (kf.depthFy * p[1] / z + kf.depthCy).toInt()
                    if (u < 0 || v < 0 || u >= w || v >= h) continue
                    val mm = kf.depth[v * w + u].toInt() and 0xFFFF
                    if (mm == 0) continue
                    val depth = mm * 0.001f
                    if (depth < minDepth || depth > maxDepth) continue
                    var sdf = depth - z
                    if (sdf < -truncMeters) continue // occluded from this view; keep existing estimate
                    if (sdf > truncMeters) sdf = 1f else sdf /= truncMeters
                    val oldW = weight[idx]
                    val newW = oldW + 1f
                    tsdf[idx] = (tsdf[idx] * oldW + sdf) / newW
                    weight[idx] = newW
                }
            }
        }
    }

    fun sampleTrilinear(x: Float, y: Float, z: Float): Float {
        val fx = x
        val fy = y
        val fz = z
        val x0 = fx.toInt().coerceIn(0, nx - 2)
        val y0 = fy.toInt().coerceIn(0, ny - 2)
        val z0 = fz.toInt().coerceIn(0, nz - 2)
        val tx = (fx - x0).coerceIn(0f, 1f)
        val ty = (fy - y0).coerceIn(0f, 1f)
        val tz = (fz - z0).coerceIn(0f, 1f)
        val i000 = x0 + y0 * nx + z0 * nx * ny
        val i100 = i000 + 1
        val i010 = i000 + nx
        val i110 = i010 + 1
        val i001 = i000 + nx * ny
        val i101 = i001 + 1
        val i011 = i001 + nx
        val i111 = i011 + 1
        val c00 = tsdf[i000] * (1 - tx) + tsdf[i100] * tx
        val c10 = tsdf[i010] * (1 - tx) + tsdf[i110] * tx
        val c01 = tsdf[i001] * (1 - tx) + tsdf[i101] * tx
        val c11 = tsdf[i011] * (1 - tx) + tsdf[i111] * tx
        val c0 = c00 * (1 - ty) + c10 * ty
        val c1 = c01 * (1 - ty) + c11 * ty
        return c0 * (1 - tz) + c1 * tz
    }

    fun gradientAt(x: Float, y: Float, z: Float, out: FloatArray): FloatArray {
        val e = 1f
        out[0] = sampleTrilinear(x + e, y, z) - sampleTrilinear(x - e, y, z)
        out[1] = sampleTrilinear(x, y + e, z) - sampleTrilinear(x, y - e, z)
        out[2] = sampleTrilinear(x, y, z + e) - sampleTrilinear(x, y, z - e)
        return out
    }
}
