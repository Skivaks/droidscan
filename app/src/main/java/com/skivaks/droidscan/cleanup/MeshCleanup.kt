package com.skivaks.droidscan.cleanup

import com.skivaks.droidscan.model.Mesh
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Mesh cleanup operators, all running locally: Laplacian smoothing,
 * vertex-clustering decimation, isolated component removal and boundary
 * hole filling.
 */
object MeshCleanup {

    fun computeNormals(mesh: Mesh) {
        val p = mesh.positions
        val n = mesh.normals
        java.util.Arrays.fill(n, 0f)
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            val a = idx[i] * 3
            val b = idx[i + 1] * 3
            val c = idx[i + 2] * 3
            val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]
            val vx = p[c] - p[a]; val vy = p[c + 1] - p[a + 1]; val vz = p[c + 2] - p[a + 2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            n[a] += nx; n[a + 1] += ny; n[a + 2] += nz
            n[b] += nx; n[b + 1] += ny; n[b + 2] += nz
            n[c] += nx; n[c + 1] += ny; n[c + 2] += nz
            i += 3
        }
        for (v in 0 until mesh.vertexCount) {
            val o = v * 3
            val len = sqrt(n[o] * n[o] + n[o + 1] * n[o + 1] + n[o + 2] * n[o + 2])
            if (len > 1e-12f) {
                n[o] /= len; n[o + 1] /= len; n[o + 2] /= len
            } else {
                n[o] = 0f; n[o + 1] = 1f; n[o + 2] = 0f
            }
        }
    }

    /** Taubin-free simple Laplacian smoothing; factor in [0,1]. */
    fun smooth(mesh: Mesh, iterations: Int, factor: Float) {
        if (iterations <= 0 || mesh.faceCount == 0) return
        val vc = mesh.vertexCount
        val neighbors = buildNeighborLists(mesh, vc)
        val p = mesh.positions
        val tmp = FloatArray(3)
        for (it in 0 until iterations) {
            val delta = FloatArray(vc * 3)
            for (v in 0 until vc) {
                val nbrs = neighbors[v]
                if (nbrs.isEmpty()) continue
                var sx = 0f; var sy = 0f; var sz = 0f
                for (u in nbrs) { sx += p[u * 3]; sy += p[u * 3 + 1]; sz += p[u * 3 + 2] }
                sx /= nbrs.size; sy /= nbrs.size; sz /= nbrs.size
                delta[v * 3] = (sx - p[v * 3]) * factor
                delta[v * 3 + 1] = (sy - p[v * 3 + 1]) * factor
                delta[v * 3 + 2] = (sz - p[v * 3 + 2]) * factor
            }
            for (v in 0 until vc) {
                p[v * 3] += delta[v * 3]
                p[v * 3 + 1] += delta[v * 3 + 1]
                p[v * 3 + 2] += delta[v * 3 + 2]
            }
        }
        computeNormals(mesh)
    }

    private fun buildNeighborLists(mesh: Mesh, vc: Int): Array<IntArray> {
        val sets = Array(vc) { java.util.HashSet<Int>() }
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            val a = idx[i]; val b = idx[i + 1]; val c = idx[i + 2]
            sets[a].add(b); sets[a].add(c)
            sets[b].add(a); sets[b].add(c)
            sets[c].add(a); sets[c].add(b)
            i += 3
        }
        return Array(vc) { sets[it].toIntArray() }
    }

    /**
     * Vertex-clustering decimation toward a target face count. Vertices are
     * welded per uniform grid cell; faces that collapse are dropped.
     */
    fun decimate(mesh: Mesh, targetFaces: Int): Mesh {
        if (targetFaces >= mesh.faceCount) return mesh
        var grid = ceil(
            kotlin.math.cbrt(mesh.faceCount.toFloat() / targetFaces.coerceAtLeast(1).toFloat()) * 2.0
        ).toInt().coerceAtLeast(2)
        var result = clusterOnce(mesh, grid)
        var tries = 0
        while (result.faceCount > targetFaces && tries < 8) {
            grid = (grid * 1.4f).toInt()
            result = clusterOnce(mesh, grid)
            tries++
        }
        return result
    }

    private fun clusterOnce(mesh: Mesh, grid: Int): Mesh {
        val p = mesh.positions
        val vc = mesh.vertexCount
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vc) {
            minX = kotlin.math.min(minX, p[i * 3]); maxX = kotlin.math.max(maxX, p[i * 3])
            minY = kotlin.math.min(minY, p[i * 3 + 1]); maxY = kotlin.math.max(maxY, p[i * 3 + 1])
            minZ = kotlin.math.min(minZ, p[i * 3 + 2]); maxZ = kotlin.math.max(maxZ, p[i * 3 + 2])
        }
        val sx = max(maxX - minX, 1e-6f)
        val sy = max(maxY - minY, 1e-6f)
        val sz = max(maxZ - minZ, 1e-6f)

        val cellMap = HashMap<Long, Int>()
        val clusterOf = IntArray(vc) { -1 }
        // Per cluster: sum pos xyz, sum normal xyz, count.
        val sums = ArrayList<FloatArray>()

        for (v in 0 until vc) {
            val gx = (((p[v * 3] - minX) / sx) * (grid - 1)).toInt().coerceIn(0, grid - 1)
            val gy = (((p[v * 3 + 1] - minY) / sy) * (grid - 1)).toInt().coerceIn(0, grid - 1)
            val gz = (((p[v * 3 + 2] - minZ) / sz) * (grid - 1)).toInt().coerceIn(0, grid - 1)
            val key = ((gx.toLong() * grid + gy) * grid + gz)
            var c = cellMap[key]
            if (c == null) {
                c = cellMap.size
                cellMap[key] = c
                sums.add(FloatArray(7))
            }
            clusterOf[v] = c
            val s = sums[c]
            s[0] += p[v * 3]; s[1] += p[v * 3 + 1]; s[2] += p[v * 3 + 2]
            s[3] += mesh.normals[v * 3]; s[4] += mesh.normals[v * 3 + 1]; s[5] += mesh.normals[v * 3 + 2]
            val col = mesh.colors[v]
            s[6] += ((col shr 16) and 0xFF)
            s[7] += 1
        }
        val clusterCount = cellMap.size
        val clusterPos = FloatArray(clusterCount * 3)
        val clusterNor = FloatArray(clusterCount * 3)
        val clusterCol = IntArray(clusterCount) { 0xFF808080.toInt() }
        for (entry in 0 until clusterCount) {
            val s = sums[entry]
            val cnt = s[6]
            clusterPos[entry * 3] = s[0] / cnt
            clusterPos[entry * 3 + 1] = s[1] / cnt
            clusterPos[entry * 3 + 2] = s[2] / cnt
            val nl = sqrt(s[3] * s[3] + s[4] * s[4] + s[5] * s[5]).coerceAtLeast(1e-10f)
            clusterNor[entry * 3] = s[3] / nl
            clusterNor[entry * 3 + 1] = s[4] / nl
            clusterNor[entry * 3 + 2] = s[5] / nl
        }

        // Face remap with averaging of colors.
        val newFaces = ArrayList<Int>()
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            val a = clusterOf[idx[i]]
            val b = clusterOf[idx[i + 1]]
            val cc = clusterOf[idx[i + 2]]
            if (a != b && b != cc && a != cc) { newFaces.add(a); newFaces.add(b); newFaces.add(cc) }
            i += 3
        }

        // Second pass: average vertex colors per cluster (needs face membership):
        val colSums = Array(clusterCount) { IntArray(4) }
        i = 0
        val idxOrig = mesh.indices
        while (i < idxOrig.size) {
            for (k in 0 until 3) {
                val v = idxOrig[i + k]
                val cl = clusterOf[v]
                val col = mesh.colors[v]
                colSums[cl][0] += (col shr 16) and 0xFF
                colSums[cl][1] += (col shr 8) and 0xFF
                colSums[cl][2] += col and 0xFF
                colSums[cl][3]++
            }
            i += 3
        }
        for (entry in 0 until clusterCount) {
            val s = colSums[entry]
            if (s[3] > 0) {
                clusterCol[entry] = 0xFF000000.toInt() or
                    (((s[0] / s[3])) shl 16) or (((s[1] / s[3])) shl 8) or ((s[2] / s[3]))
            } else {
                clusterCol[entry] = 0xFF808080.toInt()
            }
        }

        val faceArr = IntArray(newFaces.size)
        for (k in faceArr.indices) faceArr[k] = newFaces[k]
        return Mesh(clusterPos, clusterNor, faceArr, clusterCol)
    }

    /** Drop connected components smaller than minFaces. */
    fun removeSmallComponents(mesh: Mesh, minFaces: Int): Mesh {
        if (minFaces <= 0 || mesh.faceCount == 0) return mesh
        val vc = mesh.vertexCount
        val parent = IntArray(vc) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var cur = x
            while (parent[cur] != r) { val nxt = parent[cur]; parent[cur] = r; cur = nxt }
            return r
        }
        fun union(x: Int, y: Int) {
            val rx = find(x); val ry = find(y)
            if (rx != ry) parent[rx] = ry
        }
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            union(idx[i], idx[i + 1]); union(idx[i + 1], idx[i + 2])
            i += 3
        }
        val faceCount = IntArray(vc)
        i = 0
        while (i < idx.size) {
            faceCount[find(idx[i])]++
            i += 3
        }
        val keep = ArrayList<Int>()
        i = 0
        while (i < idx.size) {
            if (faceCount[find(idx[i])] >= minFaces) {
                keep.add(idx[i]); keep.add(idx[i + 1]); keep.add(idx[i + 2])
            }
            i += 3
        }
        if (keep.size == idx.size) return mesh
        return compact(mesh, keep.toIntArray())
    }

    /** Fill boundary loops up to maxLoop vertices with a triangle fan. */
    fun fillHoles(mesh: Mesh, maxLoop: Int): Mesh {
        if (maxLoop <= 0 || mesh.faceCount == 0) return mesh
        val vc = mesh.vertexCount
        val edgeCount = HashMap<Long, Int>()
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            val a = idx[i]; val b = idx[i + 1]; val c = idx[i + 2]
            for (e in arrayOf(longEdge(a, b), longEdge(b, c), longEdge(c, a))) {
                edgeCount[e] = (edgeCount[e] ?: 0) + 1
            }
            i += 3
        }
        // Boundary: directed edges whose reverse does not exist.
        val boundaryStart = HashMap<Int, Int>() // start -> end
        i = 0
        while (i < idx.size) {
            val a = idx[i]; val b = idx[i + 1]; val c = idx[i + 2]
            for (e in arrayOf(intArrayOf(a, b), intArrayOf(b, c), intArrayOf(c, a))) {
                if (edgeCount[longEdge(e[1], e[0])] == null) boundaryStart[e[0]] = e[1]
            }
            i += 3
        }
        if (boundaryStart.isEmpty()) return mesh

        val newFaces = ArrayList<Int>()
        val visited = HashSet<Int>()
        val newPositions = ArrayList<Float>()
        val newColors = ArrayList<Int>()
        for ((start, _) in boundaryStart.entries) {
            if (start in visited) continue
            val loop = ArrayList<Int>()
            var cur = start
            do {
                visited.add(cur)
                loop.add(cur)
                cur = boundaryStart[cur] ?: break
            } while (cur != start && cur !in visited && loop.size <= 200)
            if (loop.size in 3..maxLoop) {
                // centroid vertex
                var sx = 0f; var sy = 0f; var sz = 0f
                var cr = 0; var cg = 0; var cb = 0
                for (v in loop) {
                    sx += mesh.positions[v * 3]; sy += mesh.positions[v * 3 + 1]; sz += mesh.positions[v * 3 + 2]
                    val col = mesh.colors[v]
                    cr += (col shr 16) and 0xFF; cg += (col shr 8) and 0xFF; cb += col and 0xFF
                }
                val n = loop.size
                val centroid = vc + newPositions.size / 3
                newPositions.add(sx / n); newPositions.add(sy / n); newPositions.add(sz / n)
                newColors.add(0xFF000000.toInt() or ((cr / n) shl 16) or ((cg / n) shl 8) or (cb / n))
                for (k in 0 until n) {
                    newFaces.add(loop[k])
                    newFaces.add(loop[(k + 1) % n])
                    newFaces.add(centroid)
                }
            }
        }
        if (newFaces.isEmpty()) return mesh
        val grown = mesh.growVertices(newPositions.toFloatArray(), newColors.toIntArray())
        val allFaces = IntArray(mesh.indices.size + newFaces.size)
        System.arraycopy(mesh.indices, 0, allFaces, 0, mesh.indices.size)
        for (k in newFaces.indices) allFaces[mesh.indices.size + k] = newFaces[k]
        grown.indices = allFaces
        computeNormals(grown)
        return grown
    }

    private fun longEdge(a: Int, b: Int): Long =
        (if (a < b) (a.toLong() shl 32) or b.toInt().toLong() else (b.toLong() shl 32) or a.toInt().toLong())

    /** Re-index to keep only vertices referenced by kept faces. */
    private fun compact(mesh: Mesh, faces: IntArray): Mesh {
        val remap = IntArray(mesh.vertexCount) { -1 }
        var next = 0
        for (f in faces) {
            if (remap[f] < 0) remap[f] = next++
        }
        val pos = FloatArray(next * 3)
        val nor = FloatArray(next * 3)
        val col = IntArray(next)
        for (v in 0 until mesh.vertexCount) {
            val r = remap[v]
            if (r < 0) continue
            pos[r * 3] = mesh.positions[v * 3]
            pos[r * 3 + 1] = mesh.positions[v * 3 + 1]
            pos[r * 3 + 2] = mesh.positions[v * 3 + 2]
            nor[r * 3] = mesh.normals[v * 3]
            nor[r * 3 + 1] = mesh.normals[v * 3 + 1]
            nor[r * 3 + 2] = mesh.normals[v * 3 + 2]
            col[r] = mesh.colors[v]
        }
        val idx = IntArray(faces.size)
        for (k in faces.indices) idx[k] = remap[faces[k]]
        return Mesh(pos, nor, idx, col)
    }
}
