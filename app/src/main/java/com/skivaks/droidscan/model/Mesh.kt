package com.skivaks.droidscan.model

class Mesh(
    @JvmField var positions: FloatArray,
    @JvmField var normals: FloatArray,
    @JvmField var indices: IntArray,
    @JvmField var colors: IntArray,
    @JvmField var texcoords: FloatArray? = null,
) {
    val vertexCount: Int get() = positions.size / 3
    val faceCount: Int get() = indices.size / 3

    fun copy(): Mesh = Mesh(
        positions.copyOf(), normals.copyOf(), indices.copyOf(), colors.copyOf(), texcoords?.copyOf()
    )

    /** Return a copy with additional vertices appended (used by hole filling). */
    fun growVertices(appendPos: FloatArray, appendColors: IntArray): Mesh {
        val oldV = vertexCount
        val addV = appendColors.size
        val pos = FloatArray(positions.size + appendPos.size)
        System.arraycopy(positions, 0, pos, 0, positions.size)
        System.arraycopy(appendPos, 0, pos, positions.size, appendPos.size)
        val nor = FloatArray(normals.size + addV * 3)
        System.arraycopy(normals, 0, nor, 0, normals.size)
        val col = IntArray(colors.size + addV)
        System.arraycopy(colors, 0, col, 0, colors.size)
        System.arraycopy(appendColors, 0, col, colors.size, addV)
        val tex = texcoords
        val newTex = if (tex != null) {
            FloatArray(tex.size + addV * 2)
        } else null
        return Mesh(pos, nor, IntArray(indices.size), col, newTex).also {
            System.arraycopy(indices, 0, it.indices, 0, indices.size)
            for (v in 0 until addV) {
                nor[normals.size + v * 3 + 1] = 0f // normals recomputed later
            }
        }
    }
}
