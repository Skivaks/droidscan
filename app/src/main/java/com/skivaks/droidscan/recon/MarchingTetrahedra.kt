package com.skivaks.droidscan.recon

import com.skivaks.droidscan.model.Mesh
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Marching tetrahedra iso-surface extraction over a TSDF volume. Each cube of
 * 8 voxel centers is split into 6 tetrahedra along its main diagonal; crossing
 * edges are lerped to the iso level and wound consistently against the field
 * gradient. Vertices on shared edges are welded via a global edge map.
 */
class MarchingTetrahedra(private val volume: TsdfVolume) {

    private val positions = ArrayList<Float>()
    private val normals = ArrayList<Float>()
    private val faces = ArrayList<Int>()
    private val edgeCache = HashMap<Long, Int>()
    private val grad = FloatArray(3)
    private val a = FloatArray(3)
    private val b = FloatArray(3)
    private val c = FloatArray(3)
    private val cross = FloatArray(3)

    // Cube corner offsets: bit0 = x, bit1 = y, bit2 = z.
    private val cornerDx = intArrayOf(0, 1, 1, 0, 0, 1, 1, 0)
    private val cornerDy = intArrayOf(0, 0, 1, 1, 0, 0, 1, 1)
    private val cornerDz = intArrayOf(0, 0, 0, 0, 1, 1, 1, 1)

    // 6 tetrahedra sharing the main diagonal corner0 -> corner7.
    private val tets = arrayOf(
        intArrayOf(0, 1, 3, 7),
        intArrayOf(0, 3, 2, 7),
        intArrayOf(0, 2, 6, 7),
        intArrayOf(0, 6, 4, 7),
        intArrayOf(0, 4, 5, 7),
        intArrayOf(0, 5, 1, 7),
    )

    private val tetEdges = arrayOf(
        intArrayOf(0, 1), intArrayOf(0, 2), intArrayOf(0, 3),
        intArrayOf(1, 2), intArrayOf(1, 3), intArrayOf(2, 3),
    )

    fun extract(): Mesh {
        val nx = volume.nx
        val ny = volume.ny
        val nz = volume.nz
        val tsdf = volume.tsdf
        val cornerV = FloatArray(8)
        val cornerId = IntArray(8)
        for (iz in 0 until nz - 1) {
            for (iy in 0 until ny - 1) {
                for (ix in 0 until nx - 1) {
                    var allPos = true
                    var allNeg = true
                    for (c in 0 until 8) {
                        val cx = ix + cornerDx[c]
                        val cy = iy + cornerDy[c]
                        val cz = iz + cornerDz[c]
                        val id = cx + cy * nx + cz * nx * ny
                        cornerId[c] = id
                        val v = tsdf[id]
                        cornerV[c] = v
                        if (v < 0f) allPos = false else allNeg = false
                    }
                    if (allPos || allNeg) continue
                    for (tet in tets) processTetrahedron(tet, cornerV, cornerId)
                }
            }
        }
        val vertexCount = positions.size / 3
        val pos = FloatArray(positions.size)
        for (i in pos.indices) pos[i] = positions[i]
        val nor = FloatArray(normals.size)
        for (i in nor.indices) nor[i] = normals[i]
        val idx = IntArray(faces.size)
        for (i in idx.indices) idx[i] = faces[i]
        val colors = IntArray(vertexCount)
        java.util.Arrays.fill(colors, 0xFF808080.toInt())
        return Mesh(pos, nor, idx, colors)
    }

    private fun processTetrahedron(tet: IntArray, cornerV: FloatArray, cornerId: IntArray) {
        var mask = 0
        for (i in 0 until 4) if (cornerV[tet[i]] < 0f) mask = mask or (1 shl i)
        if (mask == 0 || mask == 0x0F) return
        val pts = IntArray(4)
        var count = 0
        for (e in tetEdges) {
            val inside0 = (mask shr e[0]) and 1
            val inside1 = (mask shr e[1]) and 1
            if (inside0 == inside1) continue
            val v0 = cornerV[tet[e[0]]]
            val v1 = cornerV[tet[e[1]]]
            val t = v0 / (v0 - v1)
            val idA = cornerId[tet[e[0]]]
            val idB = cornerId[tet[e[1]]]
            pts[count++] = getVertex(idA, idB, t)
        }
        when (count) {
            3 -> addFace(pts[0], pts[1], pts[2])
            4 -> {
                orderQuad(pts)
                addFace(pts[0], pts[1], pts[2])
                addFace(pts[0], pts[2], pts[3])
            }
        }
    }

    private fun getVertex(idA: Int, idB: Int, t: Float): Int {
        val lo = if (idA < idB) idA else idB
        val hi = if (idA < idB) idB else idA
        val key = (lo.toLong() shl 24) or hi.toLong()
        val cached = edgeCache[key]
        if (cached != null) return cached
        val nx = volume.nx
        val ny = volume.ny
        val nxny = nx * ny
        val xa = (lo % nx).toFloat()
        val ya = ((lo / nx) % ny).toFloat()
        val za = (lo / nxny).toFloat()
        val xb = (hi % nx).toFloat()
        val yb = ((hi / nx) % ny).toFloat()
        val zb = (hi / nxny).toFloat()
        val x = xa + (xb - xa) * t
        val y = ya + (yb - ya) * t
        val z = za + (zb - za) * t
        val index = positions.size / 3
        val vs = volume.voxelSize
        positions.add(volume.origin[0] + x * vs)
        positions.add(volume.origin[1] + y * vs)
        positions.add(volume.origin[2] + z * vs)
        volume.gradientAt(x, y, z, grad)
        val len = sqrt(grad[0] * grad[0] + grad[1] * grad[1] + grad[2] * grad[2]).coerceAtLeast(1e-10f)
        normals.add(grad[0] / len)
        normals.add(grad[1] / len)
        normals.add(grad[2] / len)
        edgeCache[key] = index
        return index
    }

    private fun addFace(i0: Int, i1: Int, i2: Int) {
        if (i0 == i1 || i1 == i2 || i0 == i2) return
        // Orient so the face normal points along the TSDF gradient (outward).
        readVertex(i0, a)
        readVertex(i1, b)
        readVertex(i2, c)
        cross[0] = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
        cross[1] = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
        cross[2] = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        val vs = volume.voxelSize
        val ix = ((a[0] + b[0] + c[0]) / 3f - volume.origin[0]) / vs
        val iy = ((a[1] + b[1] + c[1]) / 3f - volume.origin[1]) / vs
        val iz = ((a[2] + b[2] + c[2]) / 3f - volume.origin[2]) / vs
        volume.gradientAt(ix, iy, iz, grad)
        if (cross[0] * grad[0] + cross[1] * grad[1] + cross[2] * grad[2] < 0f) {
            faces.add(i1); faces.add(i0); faces.add(i2)
        } else {
            faces.add(i0); faces.add(i1); faces.add(i2)
        }
    }

    private fun readVertex(i: Int, out: FloatArray) {
        out[0] = positions[i * 3]
        out[1] = positions[i * 3 + 1]
        out[2] = positions[i * 3 + 2]
    }

    private fun orderQuad(pts: IntArray) {
        // Sort the 4 intersection points by angle around their centroid on the iso-plane.
        val cx = (positions[pts[0] * 3] + positions[pts[1] * 3] + positions[pts[2] * 3] + positions[pts[3] * 3]) / 4f
        val cy = (positions[pts[0] * 3 + 1] + positions[pts[1] * 3 + 1] + positions[pts[2] * 3 + 1] + positions[pts[3] * 3 + 1]) / 4f
        val cz = (positions[pts[0] * 3 + 2] + positions[pts[1] * 3 + 2] + positions[pts[2] * 3 + 2] + positions[pts[3] * 3 + 2]) / 4f
        val vs = volume.voxelSize
        volume.gradientAt(
            (cx - volume.origin[0]) / vs,
            (cy - volume.origin[1]) / vs,
            (cz - volume.origin[2]) / vs,
            grad
        )
        var gl = sqrt(grad[0] * grad[0] + grad[1] * grad[1] + grad[2] * grad[2]).coerceAtLeast(1e-10f)
        grad[0] /= gl; grad[1] /= gl; grad[2] /= gl
        var tx = -grad[1]
        var ty = grad[0]
        var tz = 0f
        var tl = sqrt(tx * tx + ty * ty + tz * tz)
        if (tl < 1e-10f) { tx = 1f; ty = 0f; tz = 0f; tl = 1f }
        tx /= tl; ty /= tl; tz /= tl
        val bx = grad[1] * tz - grad[2] * ty
        val by = grad[2] * tx - grad[0] * tz
        val bz = grad[0] * ty - grad[1] * tx
        val angles = FloatArray(4)
        for (i in 0 until 4) {
            val px = positions[pts[i] * 3] - cx
            val py = positions[pts[i] * 3 + 1] - cy
            val pz = positions[pts[i] * 3 + 2] - cz
            val u = px * tx + py * ty + pz * tz
            val v = px * bx + py * by + pz * bz
            val acosU = acos(u.coerceIn(-1f, 1f))
            angles[i] = if (v >= 0f) acosU else ((2 * Math.PI).toFloat() - acosU)
        }
        for (i in 1 until 4) {
            val p = pts[i]
            val ang = angles[i]
            var j = i - 1
            while (j >= 0 && angles[j] > ang) {
                angles[j + 1] = angles[j]
                pts[j + 1] = pts[j]
                j--
            }
            angles[j + 1] = ang
            pts[j + 1] = p
        }
    }
}
