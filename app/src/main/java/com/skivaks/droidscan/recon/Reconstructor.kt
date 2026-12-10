package com.skivaks.droidscan.recon

import com.skivaks.droidscan.capture.Keyframe
import com.skivaks.droidscan.core.Mat4
import com.skivaks.droidscan.model.Mesh
import com.skivaks.droidscan.texture.TextureBaker
import kotlin.math.max
import kotlin.math.min

/**
 * On-device reconstruction pipeline: keyframe placement -> TSDF fusion ->
 * marching tetrahedra -> vertex color baking. Runs entirely on the phone.
 */
class Reconstructor(
    private val keyframes: List<Keyframe>,
    private val resolution: Int,
    private val onProgress: (fraction: Float, stage: String) -> Unit,
) {

    fun build(): Mesh {
        require(keyframes.isNotEmpty()) { "No keyframes captured" }

        val volume = planVolume()
        val trunc = volume.voxelSize * 4f
        val n = keyframes.size
        for ((i, kf) in keyframes.withIndex()) {
            onProgress(0.05f + 0.75f * i / n, "Fusing depth frame ${i + 1}/$n")
            volume.integrate(kf, trunc, MIN_DEPTH, MAX_DEPTH)
        }
        onProgress(0.85f, "Extracting surface (marching tetrahedra)")
        val mesh = MarchingTetrahedra(volume).extract()
        onProgress(0.92f, "Baking vertex colors")
        TextureBaker.bakeVertexColors(mesh, keyframes)
        onProgress(1.0f, "Done")
        return mesh
    }

    private fun planVolume(): TsdfVolume {
        // Average depth in the image center of each keyframe gives a rough scene distance.
        var sumD = 0f
        var cntD = 0
        for (kf in keyframes) {
            val d = kf.depthAtMeters(kf.depthWidth / 2, kf.depthHeight / 2)
            if (d > 0f) { sumD += d; cntD++ }
        }
        val sceneDist = if (cntD > 0) (sumD / cntD).coerceIn(0.3f, 1.2f) else 0.6f

        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        val fwd = FloatArray(3)
        for (kf in keyframes) {
            val m = kf.worldFromCam
            Mat4.transformPoint(m, 0f, 0f, -sceneDist, fwd)
            val px = m[12]; val py = m[13]; val pz = m[14]
            val points = arrayOf(
                floatArrayOf(px, py, pz),
                fwd,
                floatArrayOf(px + fwd[0] * 0.5f, py + fwd[1] * 0.5f, pz + fwd[2] * 0.5f),
            )
            for (p in points) {
                minX = min(minX, p[0]); maxX = max(maxX, p[0])
                minY = min(minY, p[1]); maxY = max(maxY, p[1])
                minZ = min(minZ, p[2]); maxZ = max(maxZ, p[2])
            }
        }
        // Union of camera frustals: expand by a scene radius around the look-at points.
        val radius = (sceneDist + 0.4f).coerceAtMost(1.5f)
        minX -= radius; maxX += radius
        minY -= radius; maxY += radius
        minZ -= radius; maxZ += radius
        val sizeX = max(maxX - minX, MIN_SIZE)
        val sizeY = max(maxY - minY, MIN_SIZE)
        val sizeZ = max(maxZ - minZ, MIN_SIZE)
        val size = max(sizeX, max(sizeY, sizeZ)).coerceAtMost(MAX_SIZE)
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val cz = (minZ + maxZ) / 2f
        val voxelSize = size / resolution
        return TsdfVolume(
            nx = resolution,
            ny = resolution,
            nz = resolution,
            origin = floatArrayOf(cx - size / 2f, cy - size / 2f, cz - size / 2f),
            voxelSize = voxelSize,
        )
    }

    companion object {
        const val MIN_DEPTH = 0.15f
        const val MAX_DEPTH = 2.5f
        private const val MIN_SIZE = 0.5f
        private const val MAX_SIZE = 3.0f
    }
}
