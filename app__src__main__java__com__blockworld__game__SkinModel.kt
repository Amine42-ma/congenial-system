package com.blockworld.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A dinosaur made from a real mesh with a skeleton (written by tools/build_dino.py from the GLB models).
 *
 * Files: assets/dino_<key>.bin (mesh, skeleton, skin weights, animation table) and assets/dino_<key>.png (texture).
 * Game conventions: forward is -Z, Y is up, the feet are at y = 0, the model is about 1 unit long (see [scale]).
 * The bones are moved by a table of channels (the same table the Python script uses to preview the animations):
 * walk cycle, tail and neck sway, an attack (wind up, strike, jaw snap) and a hurt jerk.
 */
class SkinModel(val key: String, val scale: Float, data: ByteArray) {
    val maxY: Float
    val stride: Float
    val atkTime: Float
    val hipH: Float
    /** How far the lowest vertex dips below the feet in a walk cycle at full speed (model units). */
    val lift: Float
    val nb: Int
    val nVerts: Int
    val nIdx: Int

    private val parent: IntArray
    private val joint: FloatArray
    private val chBone: IntArray
    private val chTgt: IntArray
    private val chAxis: IntArray
    private val chType: IntArray
    private val chAmp: FloatArray
    private val chPh: FloatArray
    private val nch: Int

    private var vertData: ByteBuffer?
    private var idxData: ByteBuffer?
    private var vbo = 0
    private var ibo = 0
    private var tex = 0
    private var failed = false

    // scratch space for the pose
    private val rot: FloatArray
    private val trn: FloatArray
    private val wr: FloatArray
    private val wt: FloatArray

    init {
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4)
        bb.get(magic)
        require(String(magic) == "DINO") { "bad magic" }
        bb.short // version
        nVerts = bb.int
        nIdx = bb.int
        nb = bb.short.toInt() and 0xFFFF
        nch = bb.short.toInt() and 0xFFFF
        maxY = bb.float
        bb.float // minx
        bb.float // maxx
        bb.float // minz
        bb.float // maxz
        stride = bb.float
        atkTime = bb.float
        hipH = bb.float
        lift = bb.float
        parent = IntArray(nb)
        joint = FloatArray(nb * 3)
        for (i in 0 until nb) {
            parent[i] = bb.int
            joint[i * 3] = bb.float
            joint[i * 3 + 1] = bb.float
            joint[i * 3 + 2] = bb.float
        }
        chBone = IntArray(nch)
        chTgt = IntArray(nch)
        chAxis = IntArray(nch)
        chType = IntArray(nch)
        chAmp = FloatArray(nch)
        chPh = FloatArray(nch)
        for (i in 0 until nch) {
            chBone[i] = bb.get().toInt() and 0xFF
            chTgt[i] = bb.get().toInt() and 0xFF
            chAxis[i] = bb.get().toInt() and 0xFF
            chType[i] = bb.get().toInt() and 0xFF
            chAmp[i] = bb.float
            chPh[i] = bb.float
        }
        val vb = ByteBuffer.allocateDirect(nVerts * 36).order(ByteOrder.nativeOrder())
        vb.put(data, bb.position(), nVerts * 36)
        vb.position(0)
        vertData = vb
        val io = bb.position() + nVerts * 36
        val ib = ByteBuffer.allocateDirect(nIdx * 2).order(ByteOrder.nativeOrder())
        ib.put(data, io, nIdx * 2)
        ib.position(0)
        idxData = ib
        rot = FloatArray(nb * 3)
        trn = FloatArray(nb * 3)
        wr = FloatArray(nb * 9)
        wt = FloatArray(nb * 3)
    }

    /** Forget the GL objects (the graphics context was lost); they are made again on the next draw. */
    fun glLost() {
        vbo = 0
        ibo = 0
        tex = 0
    }

    private fun ensureGl(ctx: Context?): Boolean {
        if (failed) return false
        if (vbo != 0 && tex != 0) return true
        val vd = vertData ?: return false
        val id = idxData ?: return false
        val c = ctx ?: return false
        val ids = IntArray(3)
        GLES20.glGenBuffers(2, ids, 0)
        vbo = ids[0]
        ibo = ids[1]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vd.capacity(), vd, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, id.capacity(), id, GLES20.GL_STATIC_DRAW)
        try {
            val opts = BitmapFactory.Options()
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            val bmp = c.assets.open("dino_" + key.lowercase() + ".png").use { BitmapFactory.decodeStream(it, null, opts) }
            if (bmp == null) {
                failed = true
                return false
            }
            GLES20.glGenTextures(1, ids, 2)
            tex = ids[2]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            bmp.recycle()
        } catch (e: Exception) {
            Log.e("BlockWorld", "dino texture " + key + ": " + e)
            failed = true
            return false
        }
        return true
    }

    /** Binds the buffers and the texture of this model. Returns false if it cannot be drawn. */
    fun bind(ctx: Context?): Boolean {
        if (!ensureGl(ctx)) return false
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 36, 0)
        GLES20.glVertexAttribPointer(1, 3, GLES20.GL_SHORT, true, 36, 12)
        GLES20.glVertexAttribPointer(2, 2, GLES20.GL_FLOAT, false, 36, 20)
        GLES20.glVertexAttribPointer(3, 4, GLES20.GL_UNSIGNED_BYTE, false, 36, 28)
        GLES20.glVertexAttribPointer(4, 4, GLES20.GL_UNSIGNED_BYTE, true, 36, 32)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        return true
    }

    fun draw() {
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, nIdx, GLES20.GL_UNSIGNED_SHORT, 0)
    }

    // ---------------------------------------------------------------- animation

    private fun sstep(a: Float, b: Float, v: Float): Float {
        val t = Math.min(1f, Math.max(0f, (v - a) / (b - a)))
        return t * t * (3f - 2f * t)
    }

    private fun curve(kind: Int, u: Float): Float = when (kind) {
        T_STRIKE -> sstep(0.18f, 0.42f, u) * (1f - sstep(0.55f, 0.95f, u))
        T_WIND -> sstep(0f, 0.2f, u) * (1f - sstep(0.2f, 0.4f, u))
        T_SNAP -> sstep(0.04f, 0.32f, u) * (1f - sstep(0.40f, 0.50f, u))
        else -> 0f
    }

    /**
     * Fills out with the skinning matrices (3 rows of 4 floats for each bone: R row, then the translation).
     * g: gait phase (radians), mv: movement amount 0..1, atkT: seconds since the attack began (negative: none),
     * hurt: hurt jerk 0..1.
     */
    fun pose(out: FloatArray, g: Float, mv: Float, atkT: Float, hurt: Float) {
        java.util.Arrays.fill(rot, 0f)
        java.util.Arrays.fill(trn, 0f)
        val atkU = if (atkT >= 0f && atkTime > 0f) Math.min(1f, atkT / atkTime) else -1f
        val gd = g.toDouble()
        for (i in 0 until nch) {
            val typ = chType[i]
            val amp = chAmp[i]
            val v: Float = when (typ) {
                T_SIN -> amp * Math.sin(gd + chPh[i]).toFloat() * mv
                T_SIN2 -> amp * Math.sin(2.0 * gd + chPh[i]).toFloat() * mv
                T_POS -> amp * Math.max(0.0, Math.sin(gd + chPh[i])).toFloat() * mv
                T_STRIKE, T_WIND, T_SNAP -> if (atkU >= 0f) amp * curve(typ, atkU) else 0f
                T_HURT -> amp * hurt
                else -> amp
            }
            val k = chBone[i] * 3 + chAxis[i]
            if (chTgt[i] == 0) rot[k] += v else trn[k] += v
        }
        for (i in 0 until nb) {
            val ax = rot[i * 3]
            val ay = rot[i * 3 + 1]
            val az = rot[i * 3 + 2]
            val cx = Math.cos(ax.toDouble()).toFloat()
            val sx = Math.sin(ax.toDouble()).toFloat()
            val cy = Math.cos(ay.toDouble()).toFloat()
            val sy = Math.sin(ay.toDouble()).toFloat()
            val cz = Math.cos(az.toDouble()).toFloat()
            val sz = Math.sin(az.toDouble()).toFloat()
            // local rotation R = Rz * Ry * Rx
            val r00 = cz * cy
            val r01 = cz * sy * sx - sz * cx
            val r02 = cz * sy * cx + sz * sx
            val r10 = sz * cy
            val r11 = sz * sy * sx + cz * cx
            val r12 = sz * sy * cx - cz * sx
            val r20 = -sy
            val r21 = cy * sx
            val r22 = cy * cx
            val p = parent[i]
            val jx = joint[i * 3]
            val jy = joint[i * 3 + 1]
            val jz = joint[i * 3 + 2]
            val o = i * 9
            if (p < 0) {
                wr[o] = r00; wr[o + 1] = r01; wr[o + 2] = r02
                wr[o + 3] = r10; wr[o + 4] = r11; wr[o + 5] = r12
                wr[o + 6] = r20; wr[o + 7] = r21; wr[o + 8] = r22
                wt[i * 3] = jx + trn[i * 3]
                wt[i * 3 + 1] = jy + trn[i * 3 + 1]
                wt[i * 3 + 2] = jz + trn[i * 3 + 2]
            } else {
                val q = p * 9
                val ltx = jx - joint[p * 3] + trn[i * 3]
                val lty = jy - joint[p * 3 + 1] + trn[i * 3 + 1]
                val ltz = jz - joint[p * 3 + 2] + trn[i * 3 + 2]
                val a00 = wr[q]; val a01 = wr[q + 1]; val a02 = wr[q + 2]
                val a10 = wr[q + 3]; val a11 = wr[q + 4]; val a12 = wr[q + 5]
                val a20 = wr[q + 6]; val a21 = wr[q + 7]; val a22 = wr[q + 8]
                wr[o] = a00 * r00 + a01 * r10 + a02 * r20
                wr[o + 1] = a00 * r01 + a01 * r11 + a02 * r21
                wr[o + 2] = a00 * r02 + a01 * r12 + a02 * r22
                wr[o + 3] = a10 * r00 + a11 * r10 + a12 * r20
                wr[o + 4] = a10 * r01 + a11 * r11 + a12 * r21
                wr[o + 5] = a10 * r02 + a11 * r12 + a12 * r22
                wr[o + 6] = a20 * r00 + a21 * r10 + a22 * r20
                wr[o + 7] = a20 * r01 + a21 * r11 + a22 * r21
                wr[o + 8] = a20 * r02 + a21 * r12 + a22 * r22
                wt[i * 3] = a00 * ltx + a01 * lty + a02 * ltz + wt[p * 3]
                wt[i * 3 + 1] = a10 * ltx + a11 * lty + a12 * ltz + wt[p * 3 + 1]
                wt[i * 3 + 2] = a20 * ltx + a21 * lty + a22 * ltz + wt[p * 3 + 2]
            }
            // skinning transform: p' = R * p + (T - R * joint)
            val b = i * 12
            out[b] = wr[o]; out[b + 1] = wr[o + 1]; out[b + 2] = wr[o + 2]
            out[b + 3] = wt[i * 3] - (wr[o] * jx + wr[o + 1] * jy + wr[o + 2] * jz)
            out[b + 4] = wr[o + 3]; out[b + 5] = wr[o + 4]; out[b + 6] = wr[o + 5]
            out[b + 7] = wt[i * 3 + 1] - (wr[o + 3] * jx + wr[o + 4] * jy + wr[o + 5] * jz)
            out[b + 8] = wr[o + 6]; out[b + 9] = wr[o + 7]; out[b + 10] = wr[o + 8]
            out[b + 11] = wt[i * 3 + 2] - (wr[o + 6] * jx + wr[o + 7] * jy + wr[o + 8] * jz)
        }
    }

    companion object {
        const val T_SIN = 0
        const val T_SIN2 = 1
        const val T_POS = 2
        const val T_STRIKE = 3
        const val T_WIND = 4
        const val T_SNAP = 5
        const val T_HURT = 6
        const val T_CONST = 7
        const val MAX_BONES = 24
    }
}

/** The five dinosaurs that use real meshes. Any model that fails to load keeps its old box model. */
object SkinModels {
    /** Length of the model in blocks (the model is 1 unit long). */
    private val SCALES = mapOf("TREX" to 6.6f, "RAPTOR" to 3.0f, "TRIC" to 4.8f, "SPINO" to 6.8f, "BRACH" to 11.0f)

    private var ctx: Context? = null
    private val models = HashMap<String, SkinModel?>()

    fun init(c: Context) {
        ctx = c.applicationContext
        models.clear()
    }

    /** The mesh model of a creature type, or null if it uses boxes. */
    fun get(key: String): SkinModel? {
        if (models.containsKey(key)) return models[key]
        var m: SkinModel? = null
        val sc = SCALES[key]
        val c = ctx
        if (sc != null && c != null) {
            try {
                val data = c.assets.open("dino_" + key.lowercase() + ".bin").use { it.readBytes() }
                c.assets.open("dino_" + key.lowercase() + ".png").close()
                m = SkinModel(key, sc, data)
            } catch (e: Exception) {
                Log.e("BlockWorld", "dino model " + key + ": " + e)
            }
        }
        models[key] = m
        return m
    }

    fun context(): Context? = ctx

    fun glLost() {
        for (m in models.values) m?.glLost()
    }

    fun loaded(): Collection<SkinModel> = models.values.filterNotNull()
}
