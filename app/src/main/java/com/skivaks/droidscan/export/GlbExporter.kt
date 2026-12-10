package com.skivaks.droidscan.export

import android.graphics.Bitmap
import com.skivaks.droidscan.model.Mesh
import com.skivaks.droidscan.texture.BakedTexture
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal binary glTF 2.0 (.glb) writer. Textured export embeds a PNG atlas;
 * plain export embeds per-vertex COLOR_0 so mesh viewers still show surface color.
 */
object GlbExporter {

    fun export(mesh: Mesh, outFile: File, texture: BakedTexture?): File {
        outFile.parentFile?.mkdirs()
        val vc = mesh.vertexCount
        val indexCount = mesh.indices.size
        val useShortIndices = vc < 65536
        val hasUv = texture != null && mesh.texcoords != null

        // --- BIN payloads ---
        val posBuf = ByteBuffer.allocate(vc * 12).order(ByteOrder.LITTLE_ENDIAN)
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        val p = mesh.positions
        for (i in 0 until vc) {
            posBuf.putFloat(p[i * 3]); posBuf.putFloat(p[i * 3 + 1]); posBuf.putFloat(p[i * 3 + 2])
            minX = minOf(minX, p[i * 3]); minY = minOf(minY, p[i * 3 + 1]); minZ = minOf(minZ, p[i * 3 + 2])
            maxX = maxOf(maxX, p[i * 3]); maxY = maxOf(maxY, p[i * 3 + 1]); maxZ = maxOf(maxZ, p[i * 3 + 2])
        }
        posBuf.flip()

        val norBuf = ByteBuffer.allocate(vc * 12).order(ByteOrder.LITTLE_ENDIAN)
        val n = mesh.normals
        for (i in 0 until vc) {
            norBuf.putFloat(n[i * 3]); norBuf.putFloat(n[i * 3 + 1]); norBuf.putFloat(n[i * 3 + 2])
        }
        norBuf.flip()

        val idxBuf = ByteBuffer.allocate(indexCount * (if (useShortIndices) 2 else 4)).order(ByteOrder.LITTLE_ENDIAN)
        val idx = mesh.indices
        for (v in idx) {
            if (useShortIndices) idxBuf.putShort(v.toShort()) else idxBuf.putInt(v)
        }
        idxBuf.flip()

        val uvBuf: ByteBuffer? = if (hasUv) {
            ByteBuffer.allocate(vc * 8).order(ByteOrder.LITTLE_ENDIAN).apply {
                val uv = mesh.texcoords!!
                for (i in 0 until vc) { putFloat(uv[i * 2]); putFloat(uv[i * 2 + 1]) }
                flip()
            }
        } else null

        val colorBuf: ByteBuffer? = if (!hasUv) {
            ByteBuffer.allocate(vc * 3).order(ByteOrder.LITTLE_ENDIAN).apply {
                val cols = mesh.colors
                for (i in 0 until vc) {
                    put(((cols[i] shr 16) and 0xFF).toByte())
                    put(((cols[i] shr 8) and 0xFF).toByte())
                    put((cols[i] and 0xFF).toByte())
                }
                flip()
            }
        } else null

        val pngBytes: ByteArray? = if (hasUv) {
            val bmp = Bitmap.createBitmap(texture.width, texture.height, Bitmap.Config.ARGB_8888)
            bmp.setPixels(texture.pixels, 0, texture.width, 0, 0, texture.width, texture.height)
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
            bmp.recycle()
            bos.toByteArray()
        } else null

        // --- Assemble BIN chunk with 4-byte aligned views ---
        val bin = ByteArrayOutputStream()
        fun addView(buf: ByteBuffer, target: Int): JSONObject {
            val offset = bin.size()
            val bytes = ByteArray(buf.remaining())
            buf.get(bytes)
            bin.write(bytes)
            while (bin.size() % 4 != 0) bin.write(0)
            return JSONObject()
                .put("buffer", 0)
                .put("byteOffset", offset)
                .put("byteLength", bytes.size)
                .put("target", target)
        }
        fun addBytes(bytes: ByteArray): JSONObject {
            val offset = bin.size()
            bin.write(bytes)
            while (bin.size() % 4 != 0) bin.write(0)
            return JSONObject()
                .put("buffer", 0)
                .put("byteOffset", offset)
                .put("byteLength", bytes.size)
        }

        val indicesView = addView(idxBuf, 34963)
        val posView = addView(posBuf, 34962)
        val norView = addView(norBuf, 34962)
        val uvView = if (uvBuf != null) addView(uvBuf, 34962) else null
        val colorView = if (colorBuf != null) addView(colorBuf, 34962) else null
        val imageView = if (pngBytes != null) addBytes(pngBytes) else null

        val accessors = JSONArray()
        accessors.put(
            JSONObject()
                .put("bufferView", 0)
                .put("componentType", if (useShortIndices) 5123 else 5125)
                .put("count", indexCount)
                .put("type", "SCALAR")
        )
        accessors.put(
            JSONObject()
                .put("bufferView", 1)
                .put("componentType", 5126)
                .put("count", vc)
                .put("type", "VEC3")
                .put("min", JSONArray().put(minX).put(minY).put(minZ))
                .put("max", JSONArray().put(maxX).put(maxY).put(maxZ))
        )
        accessors.put(
            JSONObject()
                .put("bufferView", 2)
                .put("componentType", 5126)
                .put("count", vc)
                .put("type", "VEC3")
        )
        var nextAccessor = 3
        if (uvView != null) {
            accessors.put(
                JSONObject()
                    .put("bufferView", 3)
                    .put("componentType", 5126)
                    .put("count", vc)
                    .put("type", "VEC2")
            )
            nextAccessor++
        }
        if (colorView != null) {
            accessors.put(
                JSONObject()
                    .put("bufferView", if (uvView != null) 4 else 3)
                    .put("componentType", 5121)
                    .put("count", vc)
                    .put("type", "VEC3")
                    .put("normalized", true)
            )
            nextAccessor++
        }

        val attributes = JSONObject().put("POSITION", 1).put("NORMAL", 2)
        if (uvView != null) attributes.put("TEXCOORD_0", 3)
        if (colorView != null) attributes.put("COLOR_0", nextAccessor - 1)

        val primitive = JSONObject()
            .put("attributes", attributes)
            .put("indices", 0)
            .put("material", 0)

        val root = JSONObject()
        root.put("asset", JSONObject().put("version", "2.0").put("generator", "DroidScan"))
        root.put("scene", 0)
        root.put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray().put(0))))
        root.put("nodes", JSONArray().put(JSONObject().put("mesh", 0)))
        root.put(
            "meshes",
            JSONArray().put(JSONObject().put("primitives", JSONArray().put(primitive)))
        )
        if (imageView != null) {
            root.put("images", JSONArray().put(
                JSONObject().put("bufferView", 3).put("mimeType", "image/png")
            ))
            root.put("samplers", JSONArray().put(
                JSONObject().put("magFilter", 9729).put("minFilter", 9729)
                    .put("wrapS", 33071).put("wrapT", 33071)
            ))
            root.put("textures", JSONArray().put(
                JSONObject().put("source", 0).put("sampler", 0)
            ))
            root.put("materials", JSONArray().put(
                JSONObject().put(
                    "pbrMetallicRoughness",
                    JSONObject().put(
                        "baseColorTexture",
                        JSONObject().put("index", 0)
                    ).put("metallicFactor", 0.0).put("roughnessFactor", 0.9)
                )
            ))
        } else {
            root.put("materials", JSONArray().put(
                JSONObject().put(
                    "pbrMetallicRoughness",
                    JSONObject().put(
                        "baseColorFactor",
                        JSONArray().put(1.0).put(1.0).put(1.0).put(1.0)
                    ).put("metallicFactor", 0.0).put("roughnessFactor", 0.9)
                )
            ))
        }
        root.put("accessors", accessors)

        // bufferView indices were appended in order; but we referenced them by
        // fixed numbers above, so add them in the exact order used.
        val viewsArray = JSONArray()
        viewsArray.put(indicesView).put(posView).put(norView)
        if (uvView != null) viewsArray.put(uvView)
        if (colorView != null) viewsArray.put(colorView)
        if (imageView != null) viewsArray.put(imageView)
        root.put("bufferViews", viewsArray)

        val binBytes = bin.toByteArray()
        root.put("buffers", JSONArray().put(JSONObject().put("byteLength", binBytes.size)))

        val jsonBytes = root.toString().toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - (jsonBytes.size % 4)) % 4
        val binPad = (4 - (binBytes.size % 4)) % 4
        val total = 12 + 8 + jsonBytes.size + jsonPad + 8 + binBytes.size + binPad

        val header = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0x46546C67) // 'glTF'
        header.putInt(2)
        header.putInt(total)
        header.putInt(jsonBytes.size + jsonPad)
        header.putInt(0x4E4F534A) // 'JSON'
        header.put(jsonBytes)
        repeat(jsonPad) { header.put(0x20) }
        header.putInt(binBytes.size + binPad)
        header.putInt(0x004E4942) // 'BIN\0'
        header.put(binBytes)
        repeat(binPad) { header.put(0) }

        FileOutputStream(outFile).use { it.write(header.array()) }
        return outFile
    }
}
