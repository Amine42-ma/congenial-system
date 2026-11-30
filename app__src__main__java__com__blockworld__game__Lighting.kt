package com.blockworld.game

/**
 * Sky light and block light, flood filled.
 * A chunk is lit on a 3 x 3 chunk region so light can come in from the neighbours; only the middle chunk
 * (plus a one block border for smooth lighting) is kept. Only the worker thread calls this.
 */
object Lighting {
    private const val RW = CS * 3
    private val blk = ByteArray(RW * CH * RW)
    private val lit = ByteArray(RW * CH * RW)
    private val top = IntArray(RW * RW)
    private var q = IntArray(1 shl 17)
    private var qh = 0
    private var qt = 0

    private fun push(i: Int) {
        if (qt == q.size) {
            if (qh > 0) {
                System.arraycopy(q, qh, q, 0, qt - qh)
                qt -= qh
                qh = 0
            } else {
                q = q.copyOf(q.size * 2)
            }
        }
        q[qt++] = i
    }

    @Synchronized
    fun compute(w: World, c: Chunk) {
        // 1. copy the blocks of the 3 x 3 chunks
        for (dz in -1..1) {
            for (dx in -1..1) {
                val n = w.chunks[World.key(c.cx + dx, c.cz + dz)]
                val rx0 = (dx + 1) * CS
                val rz0 = (dz + 1) * CS
                for (y in 0 until CH) {
                    for (z in 0 until CS) {
                        val di = (y * RW + rz0 + z) * RW + rx0
                        if (n == null) {
                            java.util.Arrays.fill(blk, di, di + CS, 0.toByte())
                        } else {
                            System.arraycopy(n.blocks, (y * CS + z) * CS, blk, di, CS)
                        }
                    }
                }
            }
        }

        // 2. highest light-blocking block of every column
        for (rz in 0 until RW) {
            for (rx in 0 until RW) {
                var t = CH - 1
                while (t >= 0 && Blk.opacity(blk[(t * RW + rz) * RW + rx].toInt()) == 0) t--
                top[rz * RW + rx] = t
            }
        }

        java.util.Arrays.fill(lit, 0.toByte())
        qh = 0
        qt = 0

        // 3. sky light: everything above the top of a column is fully lit
        for (rz in 0 until RW) {
            for (rx in 0 until RW) {
                val t = top[rz * RW + rx]
                var nbMax = t
                if (rx > 0) nbMax = Math.max(nbMax, top[rz * RW + rx - 1])
                if (rx < RW - 1) nbMax = Math.max(nbMax, top[rz * RW + rx + 1])
                if (rz > 0) nbMax = Math.max(nbMax, top[(rz - 1) * RW + rx])
                if (rz < RW - 1) nbMax = Math.max(nbMax, top[(rz + 1) * RW + rx])
                for (y in (t + 1) until CH) {
                    val i = (y * RW + rz) * RW + rx
                    lit[i] = 0xF0.toByte()
                    if (y <= nbMax) push(i)
                }
            }
        }

        // 4. block light sources
        val total = RW * CH * RW
        for (i in 0 until total) {
            val e = Blk.emit(blk[i].toInt())
            if (e > 0) {
                lit[i] = ((lit[i].toInt() and 0xF0) or e).toByte()
                push(i)
            }
        }

        // 5. spread
        while (qh < qt) {
            val i = q[qh++]
            val l = lit[i].toInt() and 0xff
            val sky = l shr 4
            val bl = l and 15
            if (sky <= 1 && bl <= 1) continue
            val y = i / (RW * RW)
            val rem = i - y * RW * RW
            val z = rem / RW
            val x = rem - z * RW
            for (d in 0 until 6) {
                var nx = x
                var ny = y
                var nz = z
                when (d) {
                    0 -> nx = x - 1
                    1 -> nx = x + 1
                    2 -> nz = z - 1
                    3 -> nz = z + 1
                    4 -> ny = y - 1
                    else -> ny = y + 1
                }
                if (nx < 0 || nx >= RW || nz < 0 || nz >= RW || ny < 0 || ny >= CH) continue
                val ni = (ny * RW + nz) * RW + nx
                val op = Blk.opacity(blk[ni].toInt())
                if (op >= 15) continue
                val nl = lit[ni].toInt() and 0xff
                val nsky = nl shr 4
                val nbl = nl and 15
                val ns = if (d == 4 && sky == 15 && op == 0) 15 else sky - 1 - op
                val nb = bl - 1 - op
                if (ns > nsky || nb > nbl) {
                    val rs = if (ns > nsky) ns else nsky
                    val rb = if (nb > nbl) nb else nbl
                    lit[ni] = ((rs shl 4) or rb).toByte()
                    push(ni)
                }
            }
        }

        // 6. keep the middle chunk plus a one block border
        for (y in 0 until CH) {
            for (pz in 0 until PW) {
                System.arraycopy(lit, (y * RW + (CS - 1 + pz)) * RW + (CS - 1), c.light, (y * PW + pz) * PW, PW)
            }
        }
        c.lit = true
    }
}
