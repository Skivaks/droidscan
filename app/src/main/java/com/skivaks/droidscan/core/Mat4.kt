package com.skivaks.droidscan.core

object Mat4 {

    fun fromTrs(t: FloatArray, q: FloatArray): FloatArray {
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val m = FloatArray(16)
        m[0] = 1 - 2 * (y * y + z * z); m[1] = 2 * (x * y + w * z); m[2] = 2 * (x * z - w * y); m[3] = 0f
        m[4] = 2 * (x * y - w * z); m[5] = 1 - 2 * (x * x + z * z); m[6] = 2 * (y * z + w * x); m[7] = 0f
        m[8] = 2 * (x * z + w * y); m[9] = 2 * (y * z - w * x); m[10] = 1 - 2 * (x * x + y * y); m[11] = 0f
        m[12] = t[0]; m[13] = t[1]; m[14] = t[2]; m[15] = 1f
        return m
    }

    fun invertRigid(m: FloatArray): FloatArray {
        val r = FloatArray(16)
        r[0] = m[0]; r[4] = m[1]; r[8] = m[2]
        r[1] = m[4]; r[5] = m[5]; r[9] = m[6]
        r[2] = m[8]; r[6] = m[9]; r[10] = m[10]
        r[3] = 0f; r[7] = 0f; r[11] = 0f
        val tx = m[12]; val ty = m[13]; val tz = m[14]
        r[12] = -(r[0] * tx + r[4] * ty + r[8] * tz)
        r[13] = -(r[1] * tx + r[5] * ty + r[9] * tz)
        r[14] = -(r[2] * tx + r[6] * ty + r[10] * tz)
        r[15] = 1f
        return r
    }

    fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12]
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14]
    }
}
