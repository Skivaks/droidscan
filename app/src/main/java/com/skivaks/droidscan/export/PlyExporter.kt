package com.skivaks.droidscan.export

import com.skivaks.droidscan.model.Mesh
import java.io.File

/**
 * ASCII PLY export with vertex colors (and UVs when a texture atlas exists).
 */
object PlyExporter {

    fun export(mesh: Mesh, outFile: File): File {
        outFile.parentFile?.mkdirs()
        val vc = mesh.vertexCount
        val fc = mesh.faceCount
        val hasUv = mesh.texcoords != null
        outFile.writeText(buildString {
            appendLine("ply")
            appendLine("format ascii 1.0")
            appendLine("comment DroidScan export")
            appendLine("element vertex $vc")
            appendLine("property float x")
            appendLine("property float y")
            appendLine("property float z")
            appendLine("property float nx")
            appendLine("property float ny")
            appendLine("property float nz")
            appendLine("property uchar red")
            appendLine("property uchar green")
            appendLine("property uchar blue")
            if (hasUv) {
                appendLine("property float s")
                appendLine("property float t")
            }
            appendLine("element face $fc")
            appendLine("property list uchar int vertex_indices")
            appendLine("end_header")

            val p = mesh.positions
            val n = mesh.normals
            val cols = mesh.colors
            val uv = mesh.texcoords
            for (v in 0 until vc) {
                val col = cols[v]
                val sb = StringBuilder()
                sb.append(fmt(p[v * 3])).append(' ')
                    .append(fmt(p[v * 3 + 1])).append(' ')
                    .append(fmt(p[v * 3 + 2])).append(' ')
                    .append(fmt(n[v * 3])).append(' ')
                    .append(fmt(n[v * 3 + 1])).append(' ')
                    .append(fmt(n[v * 3 + 2])).append(' ')
                    .append((col shr 16) and 0xFF).append(' ')
                    .append((col shr 8) and 0xFF).append(' ')
                    .append(col and 0xFF)
                if (hasUv) {
                    sb.append(' ').append(fmt(uv!![v * 2]))
                        .append(' ').append(fmt(uv[v * 2 + 1]))
                }
                appendLine(sb)
            }
            val idx = mesh.indices
            var i = 0
            while (i < idx.size) {
                appendLine("3 ${idx[i]} ${idx[i + 1]} ${idx[i + 2]}")
                i += 3
            }
        })
        return outFile
    }

    private fun fmt(f: Float): String = String.format(java.util.Locale.US, "%.4f", f)
}
