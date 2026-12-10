package com.skivaks.droidscan.export

import android.graphics.Bitmap
import com.skivaks.droidscan.model.Mesh
import com.skivaks.droidscan.texture.BakedTexture
import java.io.File
import java.io.FileOutputStream

/**
 * Wavefront OBJ export. Textured export writes .obj + .mtl + .png; plain export
 * writes geometry with vertex colors in the "v x y z r g b" convention.
 */
object ObjExporter {

    fun export(mesh: Mesh, outDir: File, baseName: String, texture: BakedTexture?): File {
        outDir.mkdirs()
        val objFile = File(outDir, "$baseName.obj")
        val hasUv = texture != null && mesh.texcoords != null

        if (hasUv) {
            File(outDir, "$baseName.mtl").writeText(buildString {
                appendLine("newmtl droidscan")
                appendLine("Kd 1.0 1.0 1.0")
                appendLine("map_Kd $baseName.png")
                appendLine("Ka 0.0 0.0 0.0")
                appendLine("Ks 0.0 0.0 0.0")
                appendLine("Ns 10.0")
            })
            val bmp = Bitmap.createBitmap(texture.width, texture.height, Bitmap.Config.ARGB_8888)
            bmp.setPixels(texture.pixels, 0, texture.width, 0, 0, texture.width, texture.height)
            FileOutputStream(File(outDir, "$baseName.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        objFile.writeText(buildString {
            appendLine("# DroidScan export")
            appendLine("o $baseName")
            if (hasUv) appendLine("mtllib $baseName.mtl")

            val p = mesh.positions
            val n = mesh.normals
            val uv = mesh.texcoords
            val cols = mesh.colors
            val vc = mesh.vertexCount
            val sb = StringBuilder()
            for (v in 0 until vc) {
                sb.setLength(0)
                sb.append("v ")
                sb.append(fmt(p[v * 3])); sb.append(' ')
                sb.append(fmt(p[v * 3 + 1])); sb.append(' ')
                sb.append(fmt(p[v * 3 + 2]))
                if (!hasUv) {
                    val col = cols[v]
                    sb.append(' ')
                    sb.append(fmt(((col shr 16) and 0xFF) / 255f)); sb.append(' ')
                    sb.append(fmt(((col shr 8) and 0xFF) / 255f)); sb.append(' ')
                    sb.append(fmt((col and 0xFF) / 255f))
                }
                appendLine(sb)
            }
            if (hasUv) {
                for (v in 0 until vc) {
                    appendLine("vt ${fmt(uv!![v * 2])} ${fmt(uv[v * 2 + 1])}")
                }
            }
            for (v in 0 until vc) {
                appendLine("vn ${fmt(n[v * 3])} ${fmt(n[v * 3 + 1])} ${fmt(n[v * 3 + 2])}")
            }
            if (hasUv) appendLine("usemtl droidscan")
            val idx = mesh.indices
            var i = 0
            while (i < idx.size) {
                val a = idx[i] + 1; val b = idx[i + 1] + 1; val c = idx[i + 2] + 1
                if (hasUv) {
                    appendLine("f $a/$a/$a $b/$b/$b $c/$c/$c")
                } else {
                    appendLine("f $a//$a $b//$b $c//$c")
                }
                i += 3
            }
        })
        return objFile
    }

    private fun fmt(f: Float): String =
        if (f == f.toInt().toFloat()) f.toInt().toString() else String.format(java.util.Locale.US, "%.4f", f)
}
