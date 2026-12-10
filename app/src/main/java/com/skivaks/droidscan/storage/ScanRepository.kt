package com.skivaks.droidscan.storage

import android.content.Context
import android.graphics.Bitmap
import com.skivaks.droidscan.model.Mesh
import com.skivaks.droidscan.texture.BakedTexture
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScanMeta(
    val id: String,
    val name: String,
    val date: Long,
    val vertices: Int,
    val faces: Int,
    val textured: Boolean,
    val thumbnail: String?,
)

class SavedScan(
    val meta: ScanMeta,
    val mesh: Mesh,
    val texture: BakedTexture?,
)

/** Local-only storage of scans in app-private files (custom binary + JSON metadata). */
class ScanRepository(context: Context) {

    private val scansDir = File(context.filesDir, "scans")
    val exportsDir = File(context.filesDir, "exports")

    fun list(): List<ScanMeta> {
        scansDir.mkdirs()
        return scansDir.listFiles()
            ?.filter { it.isDirectory && File(it, META).exists() }
            ?.mapNotNull { dir ->
                try {
                    val json = JSONObject(File(dir, META).readText())
                    ScanMeta(
                        id = dir.name,
                        name = json.optString("name", dir.name),
                        date = json.optLong("date", 0L),
                        vertices = json.optInt("vertices", 0),
                        faces = json.optInt("faces", 0),
                        textured = json.optBoolean("textured", false),
                        thumbnail = json.optString("thumbnail", null),
                    )
                } catch (e: Exception) {
                    null
                }
            }
            ?.sortedByDescending { it.date }
            ?: emptyList()
    }

    fun save(
        mesh: Mesh,
        texture: BakedTexture?,
        name: String,
        thumbnailRgb: IntArray?,
        thumbW: Int,
        thumbH: Int,
    ): ScanMeta {
        scansDir.mkdirs()
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = File(scansDir, id)
        dir.mkdirs()

        writeMesh(File(dir, MESH), mesh, texture)

        var thumbFile: String? = null
        if (thumbnailRgb != null && thumbW > 0 && thumbH > 0) {
            val bmp = Bitmap.createBitmap(thumbW, thumbH, Bitmap.Config.ARGB_8888)
            bmp.setPixels(thumbnailRgb, 0, thumbW, 0, 0, thumbW, thumbH)
            FileOutputStream(File(dir, THUMB)).use {
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, it)
            }
            bmp.recycle()
            thumbFile = THUMB
        }

        val meta = ScanMeta(
            id = id,
            name = name.ifBlank { "Scan $id" },
            date = System.currentTimeMillis(),
            vertices = mesh.vertexCount,
            faces = mesh.faceCount,
            textured = texture != null,
            thumbnail = thumbFile,
        )
        File(dir, META).writeText(
            JSONObject()
                .put("name", meta.name)
                .put("date", meta.date)
                .put("vertices", meta.vertices)
                .put("faces", meta.faces)
                .put("textured", meta.textured)
                .put("thumbnail", thumbFile ?: JSONObject.NULL)
                .toString()
        )
        return meta
    }

    fun load(id: String): SavedScan? {
        val dir = File(scansDir, id)
        val meshFile = File(dir, MESH)
        if (!meshFile.exists()) return null
        return try {
            val (mesh, texture) = readMesh(meshFile)
            val json = JSONObject(File(dir, META).readText())
            SavedScan(
                meta = ScanMeta(
                    id = id,
                    name = json.optString("name", id),
                    date = json.optLong("date", 0L),
                    vertices = mesh.vertexCount,
                    faces = mesh.faceCount,
                    textured = json.optBoolean("textured", false),
                    thumbnail = json.optString("thumbnail", null),
                ),
                mesh = mesh,
                texture = texture,
            )
        } catch (e: Exception) {
            null
        }
    }

    fun delete(id: String) {
        File(scansDir, id).deleteRecursively()
    }

    fun thumbnailFile(id: String): File? {
        val f = File(File(scansDir, id), THUMB)
        return if (f.exists()) f else null
    }

    companion object {
        private const val META = "meta.json"
        private const val MESH = "mesh.dsm"
        private const val THUMB = "thumb.jpg"
        private const val MAGIC = 0x4453434E // 'DSCN'

        /** Custom binary mesh format: positions, normals, colors, indices, uv, texture. */
        fun writeMesh(file: File, mesh: Mesh, texture: BakedTexture?) {
            val bos = ByteArrayOutputStream()
            val out = DataOutputStream(bos)
            out.writeInt(MAGIC)
            out.writeInt(2)
            out.writeInt(mesh.vertexCount)
            out.writeInt(mesh.faceCount)
            out.writeFloatArray(mesh.positions)
            out.writeFloatArray(mesh.normals)
            out.writeIntArray(mesh.colors)
            out.writeIntArray(mesh.indices)
            val uv = mesh.texcoords
            out.writeBoolean(uv != null)
            if (uv != null) out.writeFloatArray(uv)
            out.writeBoolean(texture != null)
            if (texture != null) {
                out.writeInt(texture.width)
                out.writeInt(texture.height)
                val px = texture.pixels
                for (c in px) {
                    out.writeByte((c shr 16) and 0xFF)
                    out.writeByte((c shr 8) and 0xFF)
                    out.writeByte(c and 0xFF)
                    out.writeByte((c ushr 24) and 0xFF)
                }
            }
            out.flush()
            file.writeBytes(bos.toByteArray())
        }

        fun readMesh(file: File): Pair<Mesh, BakedTexture?> {
            val input = DataInputStream(ByteArrayInputStream(file.readBytes()))
            val magic = input.readInt()
            require(magic == MAGIC) { "Not a DroidScan mesh file" }
            input.readInt() // version
            val vc = input.readInt()
            val fc = input.readInt()
            val positions = input.readFloatArray(vc * 3)
            val normals = input.readFloatArray(vc * 3)
            val colors = input.readIntArray(vc)
            val indices = input.readIntArray(fc * 3)
            val hasUv = input.readBoolean()
            val uv = if (hasUv) input.readFloatArray(vc * 2) else null
            var texture: BakedTexture? = null
            if (input.readBoolean()) {
                val w = input.readInt()
                val h = input.readInt()
                val px = IntArray(w * h)
                for (i in px.indices) {
                    val r = input.readUnsignedByte()
                    val g = input.readUnsignedByte()
                    val b = input.readUnsignedByte()
                    input.readUnsignedByte()
                    px[i] = 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
                }
                texture = BakedTexture(w, h, px)
            }
            return Mesh(positions, normals, indices, colors, uv) to texture
        }

        private fun DataOutputStream.writeFloatArray(a: FloatArray) {
            writeInt(a.size)
            for (v in a) writeFloat(v)
        }

        private fun DataInputStream.readFloatArray(n: Int): FloatArray =
            FloatArray(n).also { for (i in 0 until n) it[i] = readFloat() }

        private fun DataOutputStream.writeIntArray(a: IntArray) {
            writeInt(a.size)
            for (v in a) writeInt(v)
        }

        private fun DataInputStream.readIntArray(n: Int): IntArray =
            IntArray(n).also { for (i in 0 until n) it[i] = readInt() }
    }
}
