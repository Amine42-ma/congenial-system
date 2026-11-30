package com.blockworld.game

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.util.Log
import java.nio.ByteBuffer

/**
 * Block and creature textures: a 16 x 16 atlas of 64 x 64 pixel tiles (1024 x 1024), loaded from assets/atlas.png.
 * An old 512 x 512 atlas (32 pixel tiles) is still accepted and is enlarged 2x.
 * If the picture is missing the game still runs with plain coloured tiles.
 */
object Atlas {
    const val T = 64
    const val N = 16
    const val SHIFT = 4
    const val MASK = 15
    const val SIZE = T * N

    /** ARGB pixels, not premultiplied, row by row. */
    var pixels: IntArray = IntArray(SIZE * SIZE)

    private val FALLBACK = intArrayOf(
        0xFF5C9E32.toInt(), 0xFF7A5A38.toInt(), 0xFF7A5436.toInt(), 0xFF808080.toInt(),
        0xFFDCCB96.toInt(), 0xFF5A4126.toInt(), 0xFFB48C56.toInt(), 0xFF3F7F2C.toInt(),
        0xFFAC8452.toInt(), 0xFF2E6ED6.toInt(), 0xFF707070.toInt(), 0xFF9C4A3C.toInt(),
        0xFFC8E6F0.toInt(), 0xFFF2F6FA.toInt(), 0xFF8A7864.toInt(), 0xFFA9D6F8.toInt(),
        0xFF8A8480.toInt(), 0xFF5A5A5C.toInt(), 0xFFB49C86.toInt(), 0xFFC8AA3C.toInt(),
        0xFF5ADCD2.toInt(), 0xFF3C3C40.toInt(), 0xFFD2C28C.toInt(), 0xFFDCCD96.toInt(),
        0xFF2A7A38.toInt(), 0xFF328A42.toInt(), 0xFFF0C050.toInt(), 0xFF2E7A1E.toInt(),
        0xFFD62828.toInt(), 0xFFF5D228.toInt(), 0xFF2C5A36.toInt(), 0xFFA02828.toInt(),
        0xFF32C864.toInt()
    )

    fun load(ctx: Context) {
        try {
            val opts = BitmapFactory.Options()
            opts.inScaled = false
            opts.inPremultiplied = false
            val bmp = ctx.assets.open("atlas.png").use { BitmapFactory.decodeStream(it, null, opts) }
            if (bmp != null && bmp.width == SIZE && bmp.height == SIZE) {
                val px = IntArray(SIZE * SIZE)
                bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
                bmp.recycle()
                pixels = px
                return
            }
            if (bmp != null && bmp.width * 2 == SIZE && bmp.height * 2 == SIZE) {
                // old 512 x 512 atlas: enlarge 2x so existing texture packs keep working
                val w = bmp.width
                val small = IntArray(w * w)
                bmp.getPixels(small, 0, w, 0, 0, w, w)
                bmp.recycle()
                val px = IntArray(SIZE * SIZE)
                for (y in 0 until SIZE) {
                    for (x in 0 until SIZE) {
                        px[y * SIZE + x] = small[(y shr 1) * w + (x shr 1)]
                    }
                }
                pixels = px
                return
            }
            Log.e("BlockWorld", "atlas.png has the wrong size")
        } catch (t: Throwable) {
            Log.e("BlockWorld", "cannot load atlas.png", t)
        }
        buildFallback()
    }

    private fun buildFallback() {
        val px = IntArray(SIZE * SIZE)
        for (t in 0 until N * N) {
            val base = if (t < FALLBACK.size) FALLBACK[t] else 0xFFFF00FF.toInt()
            for (y in 0 until T) {
                for (x in 0 until T) {
                    val n = ((x * 7 + y * 13 + t * 31) % 9) - 4
                    val r = (((base shr 16) and 255) + n * 3).coerceIn(0, 255)
                    val g = (((base shr 8) and 255) + n * 3).coerceIn(0, 255)
                    val b = ((base and 255) + n * 3).coerceIn(0, 255)
                    px[((t shr SHIFT) * T + y) * SIZE + (t and MASK) * T + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        pixels = px
    }

    /** The T x T ARGB pixels of one tile. */
    fun tilePixels(tile: Int): IntArray {
        val out = IntArray(T * T)
        val tx = (tile and MASK) * T
        val ty = (tile shr SHIFT) * T
        for (y in 0 until T) {
            System.arraycopy(pixels, (ty + y) * SIZE + tx, out, y * T, T)
        }
        return out
    }

    /** Half-size copy (2 x 2 average, weighted by alpha so cut-out edges do not turn dark). */
    private fun downsample(src: IntArray, size: Int): IntArray {
        val h = size / 2
        val out = IntArray(h * h)
        for (y in 0 until h) {
            for (x in 0 until h) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var pr = 0
                var pg = 0
                var pb = 0
                for (k in 0 until 4) {
                    val p = src[(y * 2 + (k shr 1)) * size + x * 2 + (k and 1)]
                    val pa = (p ushr 24) and 255
                    val cr = (p shr 16) and 255
                    val cg = (p shr 8) and 255
                    val cb = p and 255
                    a += pa
                    r += cr * pa
                    g += cg * pa
                    b += cb * pa
                    pr += cr
                    pg += cg
                    pb += cb
                }
                val oa = a / 4
                val or2: Int
                val og: Int
                val ob: Int
                if (a > 0) {
                    or2 = r / a
                    og = g / a
                    ob = b / a
                } else {
                    or2 = pr / 4
                    og = pg / 4
                    ob = pb / 4
                }
                out[y * h + x] = (oa shl 24) or (or2 shl 16) or (og shl 8) or ob
            }
        }
        return out
    }

    /** Uploads the atlas with all mip levels (each tile is filtered on its own, so tiles never bleed into each other). */
    fun uploadToGL() {
        var level = 0
        var size = SIZE
        var cur = pixels
        while (true) {
            val bytes = ByteArray(size * size * 4)
            for (i in 0 until size * size) {
                val p = cur[i]
                bytes[i * 4] = ((p shr 16) and 255).toByte()
                bytes[i * 4 + 1] = ((p shr 8) and 255).toByte()
                bytes[i * 4 + 2] = (p and 255).toByte()
                bytes[i * 4 + 3] = ((p ushr 24) and 255).toByte()
            }
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, level, GLES20.GL_RGBA, size, size, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.wrap(bytes)
            )
            if (size == 1) break
            cur = downsample(cur, size)
            size /= 2
            level++
        }
    }
}
