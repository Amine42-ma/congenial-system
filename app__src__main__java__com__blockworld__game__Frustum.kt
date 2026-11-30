package com.blockworld.game

/** View frustum planes taken from a column-major view-projection matrix. */
class Frustum {
    private val p = FloatArray(24)

    fun update(m: FloatArray) {
        // row i of the matrix: m[i], m[4 + i], m[8 + i], m[12 + i]
        for (k in 0 until 6) {
            val axis = k shr 1
            val sign = if ((k and 1) == 0) 1f else -1f
            for (c in 0 until 4) {
                p[k * 4 + c] = m[c * 4 + 3] + sign * m[c * 4 + axis]
            }
        }
    }

    /** False when the box is completely outside the frustum. */
    fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float): Boolean {
        for (k in 0 until 6) {
            val a = p[k * 4]
            val b = p[k * 4 + 1]
            val c = p[k * 4 + 2]
            val d = p[k * 4 + 3]
            val px = if (a >= 0f) x1 else x0
            val py = if (b >= 0f) y1 else y0
            val pz = if (c >= 0f) z1 else z0
            if (a * px + b * py + c * pz + d < 0f) return false
        }
        return true
    }
}
