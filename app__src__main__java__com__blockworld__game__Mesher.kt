package com.blockworld.game

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Growable list of vertices, 20 bytes each:
 *   4 x short  position in 1/16 block (x, y, z, 0)
 *   2 x ushort texture coordinates (0..65535 over the whole atlas)
 *   4 x ubyte  tint r, tint g, tint b (128 = 1.0), ambient occlusion
 *   4 x ubyte  sky light, block light, face shade, flag (0 none, ~100 sways, 255 water wave)
 */
class VertexBuf {
    private var bb: ByteBuffer = ByteBuffer.allocate(1 shl 16).order(ByteOrder.nativeOrder())
    var count = 0
        private set

    fun vertex(
        x: Int, y: Int, z: Int, u: Int, v: Int,
        tr: Int, tg: Int, tb: Int, ao: Int,
        sky: Int, blk: Int, shade: Int, flag: Int
    ) {
        if (bb.remaining() < 20) {
            val nb = ByteBuffer.allocate(bb.capacity() * 2).order(ByteOrder.nativeOrder())
            nb.put(bb.array(), 0, bb.position())
            bb = nb
        }
        bb.putShort(x.toShort())
        bb.putShort(y.toShort())
        bb.putShort(z.toShort())
        bb.putShort(0.toShort())
        bb.putShort(u.toShort())
        bb.putShort(v.toShort())
        bb.put(tr.toByte())
        bb.put(tg.toByte())
        bb.put(tb.toByte())
        bb.put(ao.toByte())
        bb.put(sky.toByte())
        bb.put(blk.toByte())
        bb.put(shade.toByte())
        bb.put(flag.toByte())
        count++
    }

    fun bytes(): ByteArray {
        val out = ByteArray(bb.position())
        System.arraycopy(bb.array(), 0, out, 0, out.size)
        return out
    }

    /** Forget everything written so far (the list is reused every frame by the creatures). */
    fun clear() {
        bb.clear()
        count = 0
    }

    /** Number of bytes written. */
    fun size(): Int = bb.position()

    /** A read-only view of what was written, ready for glBufferData. */
    fun view(): ByteBuffer {
        val d = bb.duplicate()
        d.flip()
        return d
    }
}

class MeshData(val solid: ByteArray, val solidCount: Int, val water: ByteArray, val waterCount: Int)

/** Builds the triangle lists of one chunk: opaque / cut-out blocks in one buffer, water in another. */
object Mesher {
    private val DX = intArrayOf(0, 0, 0, 0, -1, 1)
    private val DY = intArrayOf(1, -1, 0, 0, 0, 0)
    private val DZ = intArrayOf(0, 0, -1, 1, 0, 0)
    private val SHADE = intArrayOf(255, 128, 204, 204, 166, 166)
    private val AO_LEVEL = intArrayOf(115, 166, 209, 255)

    // The 4 corners of every face (x, y, z in {0, 1}), going around the face.
    val CORNER = arrayOf(
        intArrayOf(0, 1, 0, 0, 1, 1, 1, 1, 1, 1, 1, 0),
        intArrayOf(0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1),
        intArrayOf(1, 0, 0, 1, 1, 0, 0, 1, 0, 0, 0, 0),
        intArrayOf(0, 0, 1, 0, 1, 1, 1, 1, 1, 1, 0, 1),
        intArrayOf(0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1),
        intArrayOf(1, 0, 1, 1, 1, 1, 1, 1, 0, 1, 0, 0)
    )

    // Texture coordinates (u, v in {0, 1}) of those corners; v = 1 is the bottom of the picture.
    val CUV = arrayOf(
        intArrayOf(0, 0, 0, 1, 1, 1, 1, 0),
        intArrayOf(0, 0, 1, 0, 1, 1, 0, 1),
        intArrayOf(0, 1, 0, 0, 1, 0, 1, 1),
        intArrayOf(0, 1, 0, 0, 1, 0, 1, 1),
        intArrayOf(0, 1, 0, 0, 1, 0, 1, 1),
        intArrayOf(0, 1, 0, 0, 1, 0, 1, 1)
    )

    // Per face and corner: three neighbour cells (side 1, side 2, corner) relative to the block, for ambient occlusion.
    private val AO = IntArray(6 * 4 * 9)

    private val TRI_A = intArrayOf(0, 1, 2, 0, 2, 3)
    private val TRI_B = intArrayOf(1, 2, 3, 1, 3, 0)
    private const val UVS = 65535f / Atlas.SIZE
    private const val EPS = 0.04f

    init {
        for (f in 0 until 6) {
            val nrm = intArrayOf(DX[f], DY[f], DZ[f])
            var a1 = -1
            var a2 = -1
            for (a in 0 until 3) {
                if (nrm[a] == 0) {
                    if (a1 < 0) a1 = a else a2 = a
                }
            }
            for (k in 0 until 4) {
                val cc = intArrayOf(CORNER[f][k * 3], CORNER[f][k * 3 + 1], CORNER[f][k * 3 + 2])
                val d1 = if (cc[a1] == 1) 1 else -1
                val d2 = if (cc[a2] == 1) 1 else -1
                val o = (f * 4 + k) * 9
                for (a in 0 until 3) {
                    AO[o + a] = nrm[a] + (if (a == a1) d1 else 0)
                    AO[o + 3 + a] = nrm[a] + (if (a == a2) d2 else 0)
                    AO[o + 6 + a] = nrm[a] + (if (a == a1) d1 else 0) + (if (a == a2) d2 else 0)
                }
            }
        }
    }

    fun build(w: World, c: Chunk): MeshData = Builder(w, c).build()

    private class Builder(val w: World, val c: Chunk) {
        val pb = ByteArray(PW * CH * PW)
        val lt = c.light
        val solid = VertexBuf()
        val water = VertexBuf()

        // scratch data of the quad being built
        val qp = IntArray(12)
        val qu = IntArray(8)
        val qa = IntArray(4)
        val qs = IntArray(4)
        val qb = IntArray(4)
        val qf = IntArray(4)

        fun blockAt(x: Int, y: Int, z: Int): Int {
            if (y < 0) return Blk.BEDROCK
            if (y >= CH) return Blk.AIR
            return pb[(y * PW + z + 1) * PW + x + 1].toInt()
        }

        fun lightRaw(x: Int, y: Int, z: Int): Int {
            if (y < 0) return 0
            if (y >= CH) return 0xF0
            return lt[(y * PW + z + 1) * PW + x + 1].toInt() and 0xff
        }

        fun build(): MeshData {
            // blocks of this chunk and a one block border from the neighbours
            for (pz in 0 until PW) {
                val lz = pz - 1
                val ncz = c.cz + Math.floorDiv(lz, CS)
                val inZ = Math.floorMod(lz, CS)
                for (px in 0 until PW) {
                    val lx = px - 1
                    val ncx = c.cx + Math.floorDiv(lx, CS)
                    val inX = Math.floorMod(lx, CS)
                    val n = w.chunks[World.key(ncx, ncz)] ?: continue
                    for (y in 0 until CH) {
                        pb[(y * PW + pz) * PW + px] = n.blocks[(y * CS + inZ) * CS + inX]
                    }
                }
            }

            for (y in 0 until CH) {
                for (z in 0 until CS) {
                    for (x in 0 until CS) {
                        val b = pb[(y * PW + z + 1) * PW + x + 1].toInt()
                        if (b == Blk.AIR) continue
                        if (Blk.cross(b)) {
                            crossPlant(x, y, z, b)
                        } else if (b == Blk.WATER) {
                            waterBlock(x, y, z)
                        } else {
                            cube(x, y, z, b)
                        }
                    }
                }
            }
            return MeshData(solid.bytes(), solid.count, water.bytes(), water.count)
        }

        /** Smoothed light and ambient occlusion of one corner of a face. Results go to slot k of qa, qs, qb. */
        fun corner(x: Int, y: Int, z: Int, f: Int, k: Int, useAo: Boolean) {
            val o = (f * 4 + k) * 9
            val b1 = blockAt(x + AO[o], y + AO[o + 1], z + AO[o + 2])
            val b2 = blockAt(x + AO[o + 3], y + AO[o + 4], z + AO[o + 5])
            val b3 = blockAt(x + AO[o + 6], y + AO[o + 7], z + AO[o + 8])
            val o1 = Blk.opaque(b1)
            val o2 = Blk.opaque(b2)
            val o3 = Blk.opaque(b3)

            var level = 3
            if (o1 && o2) {
                level = 0
            } else {
                if (o1) level--
                if (o2) level--
                if (o3) level--
            }
            qa[k] = if (useAo) AO_LEVEL[level] else 255

            val l0 = lightRaw(x + DX[f], y + DY[f], z + DZ[f])
            var s = l0 shr 4
            var bl = l0 and 15
            var n = 1
            if (!o1) {
                val l = lightRaw(x + AO[o], y + AO[o + 1], z + AO[o + 2])
                s += l shr 4
                bl += l and 15
                n++
            }
            if (!o2) {
                val l = lightRaw(x + AO[o + 3], y + AO[o + 4], z + AO[o + 5])
                s += l shr 4
                bl += l and 15
                n++
            }
            if (!o3 && !(o1 && o2)) {
                val l = lightRaw(x + AO[o + 6], y + AO[o + 7], z + AO[o + 8])
                s += l shr 4
                bl += l and 15
                n++
            }
            qs[k] = s * 17 / n
            qb[k] = bl * 17 / n
        }

        /** Writes the two triangles of the quad in qp / qu / qa / qs / qb / qf. */
        fun flush(out: VertexBuf, tile: Int, shade: Int, tr: Int, tg: Int, tb: Int) {
            val tx = (tile and Atlas.MASK) * Atlas.T
            val ty = (tile shr Atlas.SHIFT) * Atlas.T
            val flip = qa[0] + qa[2] < qa[1] + qa[3]
            for (j in 0 until 6) {
                val k = if (flip) TRI_B[j] else TRI_A[j]
                val u = ((tx + (if (qu[k * 2] == 1) Atlas.T - EPS else EPS)) * UVS + 0.5f).toInt()
                val v = ((ty + (if (qu[k * 2 + 1] == 1) Atlas.T - EPS else EPS)) * UVS + 0.5f).toInt()
                out.vertex(
                    qp[k * 3], qp[k * 3 + 1], qp[k * 3 + 2], u, v,
                    tr, tg, tb, qa[k], qs[k], qb[k], shade, qf[k]
                )
            }
        }

        fun cube(x: Int, y: Int, z: Int, b: Int) {
            val opaque = Blk.opaque(b)
            val leaf = Blk.isLeaf(b)
            val t = c.tint[z * CS + x]
            var tr = 128
            var tg = 128
            var tb = 128
            if (leaf) {
                tr = (t shr 16) and 255
                tg = (t shr 8) and 255
                tb = t and 255
            }
            val emit = Blk.emit(b)
            for (f in 0 until 6) {
                val nb = blockAt(x + DX[f], y + DY[f], z + DZ[f])
                val visible = if (opaque) {
                    !Blk.opaque(nb)
                } else {
                    !Blk.opaque(nb) && nb != b && !(leaf && Blk.isLeaf(nb))
                }
                if (!visible) continue

                var r = tr
                var g = tg
                var bch = tb
                if (b == Blk.GRASS) {
                    if (f == 0) {
                        r = (t shr 16) and 255
                        g = (t shr 8) and 255
                        bch = t and 255
                    } else if (f >= 2) {
                        r = (((t shr 16) and 255) + 128) / 2
                        g = (((t shr 8) and 255) + 128) / 2
                        bch = ((t and 255) + 128) / 2
                    }
                }
                val flag = if (leaf) 102 else 0
                for (k in 0 until 4) {
                    qp[k * 3] = (x + CORNER[f][k * 3]) * 16
                    qp[k * 3 + 1] = (y + CORNER[f][k * 3 + 1]) * 16
                    qp[k * 3 + 2] = (z + CORNER[f][k * 3 + 2]) * 16
                    qu[k * 2] = CUV[f][k * 2]
                    qu[k * 2 + 1] = CUV[f][k * 2 + 1]
                    qf[k] = flag
                    corner(x, y, z, f, k, true)
                    if (emit > 0) {
                        qb[k] = 255
                        qs[k] = 255
                        qa[k] = 255
                    }
                }
                flush(solid, Blk.tile(b, f), SHADE[f], r, g, bch)
            }
        }

        fun waterBlock(x: Int, y: Int, z: Int) {
            val surface = blockAt(x, y + 1, z) != Blk.WATER
            val hgt = if (surface) 14 else 16
            for (f in 0 until 6) {
                val nb = blockAt(x + DX[f], y + DY[f], z + DZ[f])
                if (!(nb == Blk.AIR || Blk.cross(nb))) continue
                for (k in 0 until 4) {
                    val cy = CORNER[f][k * 3 + 1]
                    qp[k * 3] = (x + CORNER[f][k * 3]) * 16
                    qp[k * 3 + 1] = y * 16 + (if (cy == 1) hgt else 0)
                    qp[k * 3 + 2] = (z + CORNER[f][k * 3 + 2]) * 16
                    qu[k * 2] = CUV[f][k * 2]
                    qu[k * 2 + 1] = CUV[f][k * 2 + 1]
                    qf[k] = if (cy == 1 && surface) 255 else 0
                    corner(x, y, z, f, k, false)
                }
                flush(water, Blk.tile(Blk.WATER, f), SHADE[f], 128, 128, 128)
            }
        }

        fun crossPlant(x: Int, y: Int, z: Int, b: Int) {
            val tile = Blk.tile(b, 0)
            val l = lightRaw(x, y, z)
            val sky = (l shr 4) * 17
            val bl = (l and 15) * 17
            var tr = 128
            var tg = 128
            var tb = 128
            if (b == Blk.TALLGRASS || b == Blk.FERN) {
                val t = c.tint[z * CS + x]
                tr = (t shr 16) and 255
                tg = (t shr 8) and 255
                tb = t and 255
            }
            // two crossed quads: bottom-left, top-left, top-right, bottom-right
            for (q in 0 until 2) {
                val ax = if (q == 0) 1 else 15
                val bx = if (q == 0) 15 else 1
                qp[0] = x * 16 + ax; qp[1] = y * 16; qp[2] = z * 16 + 1
                qp[3] = x * 16 + ax; qp[4] = y * 16 + 16; qp[5] = z * 16 + 1
                qp[6] = x * 16 + bx; qp[7] = y * 16 + 16; qp[8] = z * 16 + 15
                qp[9] = x * 16 + bx; qp[10] = y * 16; qp[11] = z * 16 + 15
                qu[0] = 0; qu[1] = 1
                qu[2] = 0; qu[3] = 0
                qu[4] = 1; qu[5] = 0
                qu[6] = 1; qu[7] = 1
                qf[0] = 0; qf[1] = 102; qf[2] = 102; qf[3] = 0
                for (k in 0 until 4) {
                    qa[k] = 255
                    qs[k] = sky
                    qb[k] = bl
                }
                flush(solid, tile, 235, tr, tg, tb)
            }
        }
    }
}
