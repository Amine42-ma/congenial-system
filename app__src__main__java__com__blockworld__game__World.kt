package com.blockworld.game

import java.util.concurrent.ConcurrentHashMap

const val CS = 16      // chunk width and depth
const val CH = 64      // world height
const val SEA = 26     // sea level
const val PW = CS + 2  // padded width (one block border) used for light and meshing

class Chunk(val cx: Int, val cz: Int) {
    val blocks = ByteArray(CS * CH * CS)

    /** Light of the chunk plus a one block border: (sky shl 4) or block. Index (y * PW + z + 1) * PW + x + 1. */
    val light = ByteArray(PW * CH * PW)

    /** Grass / leaf colour per column, packed r g b (128 = 1.0). */
    val tint = IntArray(CS * CS)

    @Volatile var lit = false
    @Volatile var relight = false
    @Volatile var meshed = false
    @Volatile var dirty = false

    // Used by the render thread only.
    var vbo = 0
    var vertCount = 0
    var wvbo = 0
    var wVertCount = 0
    var d2 = 0f

    fun idx(x: Int, y: Int, z: Int): Int = (y * CS + z) * CS + x
}

class World(val seed: Int) {
    val chunks = ConcurrentHashMap<Long, Chunk>()

    /** Every block the player changed: chunk key -> (block index -> block id). Survives unloading and saving. */
    val edits = ConcurrentHashMap<Long, ConcurrentHashMap<Int, Byte>>()

    companion object {
        fun key(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xffffffffL)

        private val NX = intArrayOf(0, 0, 0, 0, -1, 1)
        private val NY = intArrayOf(1, -1, 0, 0, 0, 0)
        private val NZ = intArrayOf(0, 0, -1, 1, 0, 0)
    }

    fun get(x: Int, y: Int, z: Int): Int {
        if (y < 0 || y >= CH) return Blk.AIR
        val c = chunks[key(Math.floorDiv(x, CS), Math.floorDiv(z, CS))] ?: return Blk.AIR
        return c.blocks[c.idx(Math.floorMod(x, CS), y, Math.floorMod(z, CS))].toInt()
    }

    fun set(x: Int, y: Int, z: Int, b: Int) {
        if (y < 0 || y >= CH) return
        val cx = Math.floorDiv(x, CS)
        val cz = Math.floorDiv(z, CS)
        val c = chunks[key(cx, cz)] ?: return
        val lx = Math.floorMod(x, CS)
        val lz = Math.floorMod(z, CS)
        val bi = c.idx(lx, y, lz)
        c.blocks[bi] = b.toByte()

        val ek = key(cx, cz)
        var em = edits[ek]
        if (em == null) {
            em = ConcurrentHashMap<Int, Byte>()
            edits[ek] = em
        }
        em[bi] = b.toByte()

        c.dirty = true
        for (ddx in -1..1) {
            for (ddz in -1..1) {
                if (ddx == 0 && ddz == 0) continue
                val nearX = (ddx == 0) || (ddx < 0 && lx == 0) || (ddx > 0 && lx == CS - 1)
                val nearZ = (ddz == 0) || (ddz < 0 && lz == 0) || (ddz > 0 && lz == CS - 1)
                if (nearX && nearZ) {
                    val n = chunks[key(cx + ddx, cz + ddz)]
                    if (n != null) n.dirty = true
                }
            }
        }
        // Light must be recalculated around the change (done in the background).
        for (ddx in -1..1) {
            for (ddz in -1..1) {
                val n = chunks[key(cx + ddx, cz + ddz)]
                if (n != null && n.lit) n.relight = true
            }
        }
        patchLight(x, y, z, b)

        // A plant above a removed block has nothing to stand on.
        if (!Blk.solid(b) && Blk.cross(get(x, y + 1, z))) set(x, y + 1, z, Blk.AIR)
    }

    // ---------- light helpers ----------

    /** Stored light (sky shl 4 or block) of a cell in the chunk that owns it. */
    fun lightAt(x: Int, y: Int, z: Int): Int {
        if (y >= CH) return 0xF0
        if (y < 0) return 0
        val c = chunks[key(Math.floorDiv(x, CS), Math.floorDiv(z, CS))] ?: return 0
        if (!c.lit) return 0
        val lx = Math.floorMod(x, CS)
        val lz = Math.floorMod(z, CS)
        return c.light[(y * PW + lz + 1) * PW + lx + 1].toInt() and 0xff
    }

    private fun putLight(x: Int, y: Int, z: Int, v: Int) {
        if (y < 0 || y >= CH) return
        val cx = Math.floorDiv(x, CS)
        val cz = Math.floorDiv(z, CS)
        for (dx in -1..1) {
            for (dz in -1..1) {
                val c = chunks[key(cx + dx, cz + dz)] ?: continue
                if (!c.lit) continue
                val lx = x - c.cx * CS
                val lz = z - c.cz * CS
                if (lx < -1 || lx > CS || lz < -1 || lz > CS) continue
                c.light[(y * PW + lz + 1) * PW + lx + 1] = v.toByte()
            }
        }
    }

    /** Quick guess of the light in a changed cell, so the edit looks right before the real recalculation. */
    private fun patchLight(x: Int, y: Int, z: Int, nb: Int) {
        val op = Blk.opacity(nb)
        if (op >= 15) {
            putLight(x, y, z, 0)
            return
        }
        var sky = 0
        var bl = Blk.emit(nb)
        for (d in 0 until 6) {
            val l = lightAt(x + NX[d], y + NY[d], z + NZ[d])
            val s = l shr 4
            val k = l and 15
            val ns = if (d == 0 && s == 15 && op == 0) 15 else s - 1 - op   // d == 0 is the cell above
            val nk = k - 1 - op
            if (ns > sky) sky = ns
            if (nk > bl) bl = nk
        }
        putLight(x, y, z, (sky shl 4) or bl)
    }

    // ---------- terrain ----------

    private fun hash(x: Int, z: Int, s: Int): Float {
        var h = x * 374761393 + z * 668265263 + s * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xffff) / 65535f
    }

    private fun hash3(x: Int, y: Int, z: Int, s: Int): Float {
        var h = x * 374761393 + y * 1013904223 + z * 668265263 + s * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xffff) / 65535f
    }

    private fun noise(x: Float, z: Float, s: Int): Float {
        val x0 = floorF(x)
        val z0 = floorF(z)
        val fx = x - x0
        val fz = z - z0
        val u = fx * fx * (3f - 2f * fx)
        val v = fz * fz * (3f - 2f * fz)
        val a = hash(x0, z0, s)
        val b = hash(x0 + 1, z0, s)
        val c = hash(x0, z0 + 1, s)
        val d = hash(x0 + 1, z0 + 1, s)
        val top = a + (b - a) * u
        val bottom = c + (d - c) * u
        return top + (bottom - top) * v
    }

    private fun noise3(x: Float, y: Float, z: Float, s: Int): Float {
        val x0 = floorF(x)
        val y0 = floorF(y)
        val z0 = floorF(z)
        val fx = x - x0
        val fy = y - y0
        val fz = z - z0
        val u = fx * fx * (3f - 2f * fx)
        val v = fy * fy * (3f - 2f * fy)
        val w = fz * fz * (3f - 2f * fz)
        val a000 = hash3(x0, y0, z0, s)
        val a100 = hash3(x0 + 1, y0, z0, s)
        val a010 = hash3(x0, y0 + 1, z0, s)
        val a110 = hash3(x0 + 1, y0 + 1, z0, s)
        val a001 = hash3(x0, y0, z0 + 1, s)
        val a101 = hash3(x0 + 1, y0, z0 + 1, s)
        val a011 = hash3(x0, y0 + 1, z0 + 1, s)
        val a111 = hash3(x0 + 1, y0 + 1, z0 + 1, s)
        val b00 = a000 + (a100 - a000) * u
        val b10 = a010 + (a110 - a010) * u
        val b01 = a001 + (a101 - a001) * u
        val b11 = a011 + (a111 - a011) * u
        val c0 = b00 + (b10 - b00) * v
        val c1 = b01 + (b11 - b01) * v
        return c0 + (c1 - c0) * w
    }

    private fun fbm(x: Float, z: Float, octaves: Int, s: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        var total = 0f
        for (i in 0 until octaves) {
            sum += noise(x * freq, z * freq, seed + s + i * 101) * amp
            total += amp
            amp *= 0.5f
            freq *= 2f
        }
        return sum / total
    }

    fun heightAt(x: Int, z: Int): Int {
        val fx = x.toFloat()
        val fz = z.toFloat()
        val cont = fbm(fx / 320f, fz / 320f, 3, 0)
        val hills = fbm(fx / 90f, fz / 90f, 4, 31)
        val ridge = 1f - Math.abs(fbm(fx / 130f + 500f, fz / 130f + 500f, 3, 57) * 2f - 1f)
        val mount = smoothstep(0.50f, 0.68f, fbm(fx / 280f - 200f, fz / 280f + 300f, 2, 93))
        var h = 29f + (cont - 0.5f) * 2f * 13f
        h += (hills - 0.5f) * 12f
        h += mount * ridge * ridge * 30f
        val vd = volcanoD(x, z)
        if (vd < 1f) h += volcanoAdd(vd)
        return h.toInt().coerceIn(4, CH - 4)
    }

    // ---------- volcanoes ----------

    private val VOLC_R = 80f

    /** Distance to the nearest volcano centre in units of its radius (99 = none close). One volcano site per 512 x 512 area. */
    private fun volcanoD(x: Int, z: Int): Float {
        val rx = Math.floorDiv(x, 512)
        val rz = Math.floorDiv(z, 512)
        if (hash(rx, rz, seed + 4001) > 0.6f) return 99f
        val cx = rx * 512 + 100 + (hash(rx, rz, seed + 4002) * 312f).toInt()
        val cz = rz * 512 + 100 + (hash(rx, rz, seed + 4003) * 312f).toInt()
        if (cx * cx + cz * cz < 220 * 220) return 99f
        val dx = (x - cx).toFloat()
        val dz = (z - cz).toFloat()
        return Math.sqrt((dx * dx + dz * dz).toDouble()).toFloat() / VOLC_R
    }

    /** Height the volcano adds at a normalised distance d: a cone with a flat crater floor in the middle. */
    private fun volcanoAdd(d: Float): Float {
        if (d >= 1f) return 0f
        if (d < 0.16f) return 21f
        return (34.0 * Math.pow((1f - d).toDouble(), 1.4)).toFloat()
    }

    private fun terraBlock(y: Int, wx: Int, wz: Int): Int {
        val k = ((y + (hash(wx shr 5, wz shr 5, seed + 71) * 5f).toInt()) / 2) % 5
        return when (k) {
            0 -> Blk.TERRA_RED
            1 -> Blk.TERRA_ORANGE
            2 -> Blk.TERRA_YELLOW
            3 -> Blk.TERRA_WHITE
            else -> Blk.TERRA_BROWN
        }
    }

    fun temperature(x: Int, z: Int): Float = fbm(x / 260f + 1000f, z / 260f - 1000f, 2, 7)

    fun humidity(x: Int, z: Int): Float = fbm(x / 210f - 700f, z / 210f + 400f, 2, 17)

    private fun toB(v: Float): Int = (v * 128f).toInt().coerceIn(0, 255)

    private fun tintFor(temp: Float, hum: Float): Int {
        val cold = 1f - smoothstep(0.30f, 0.46f, temp)
        val hot = smoothstep(0.54f, 0.70f, temp)
        val dry = 1f - smoothstep(0.38f, 0.58f, hum)
        val wet = smoothstep(0.52f, 0.72f, hum)
        val r = 1f - 0.30f * cold + 0.38f * hot * dry - 0.12f * wet
        val g = 1f - 0.04f * cold - 0.10f * hot * dry - 0.03f * wet
        val b = 1f - 0.16f * cold - 0.48f * hot * dry - 0.10f * wet
        return (toB(r) shl 16) or (toB(g) shl 8) or toB(b)
    }

    /** A dry land column near the start where the player can spawn (x, z). */
    fun findSpawn(): IntArray {
        for (ring in 0..60) {
            val r = ring * 8
            for (k in 0 until 8) {
                val ang = k * 0.7853982
                val x = 8 + (Math.cos(ang) * r).toInt()
                val z = 8 + (Math.sin(ang) * r).toInt()
                val h = heightAt(x, z)
                if (h > SEA + 2 && h < 42) return intArrayOf(x, z)
            }
        }
        return intArrayOf(8, 8)
    }

    /** Highest solid ground with two free cells above (ignores trees). -1 if none. */
    fun groundY(x: Int, z: Int): Int {
        for (y in CH - 3 downTo 1) {
            if (!Blk.ground(get(x, y, z))) continue
            val a = get(x, y + 1, z)
            val b = get(x, y + 2, z)
            if (!Blk.solid(a) && !Blk.solid(b) && a != Blk.WATER && b != Blk.WATER && a != Blk.LAVA && b != Blk.LAVA) return y
        }
        return -1
    }

    private fun tri(g: FloatArray, x: Int, y: Int, z: Int): Float {
        val gx = x shr 2
        val gy = y shr 2
        val gz = z shr 2
        val fx = (x and 3) * 0.25f
        val fy = (y and 3) * 0.25f
        val fz = (z and 3) * 0.25f
        val i = (gy * 5 + gz) * 5 + gx
        val c00 = g[i] + (g[i + 1] - g[i]) * fx
        val c10 = g[i + 5] + (g[i + 6] - g[i + 5]) * fx
        val c01 = g[i + 25] + (g[i + 26] - g[i + 25]) * fx
        val c11 = g[i + 30] + (g[i + 31] - g[i + 30]) * fx
        val a = c00 + (c10 - c00) * fz
        val b = c01 + (c11 - c01) * fz
        return a + (b - a) * fy
    }

    fun generate(c: Chunk) {
        val ox = c.cx * CS
        val oz = c.cz * CS
        val hts = IntArray(CS * CS)
        val temps = FloatArray(CS * CS)
        val hums = FloatArray(CS * CS)
        val vds = FloatArray(CS * CS)
        for (z in 0 until CS) {
            for (x in 0 until CS) {
                val i = z * CS + x
                hts[i] = heightAt(ox + x, oz + z)
                temps[i] = temperature(ox + x, oz + z)
                hums[i] = humidity(ox + x, oz + z)
                vds[i] = volcanoD(ox + x, oz + z)
                c.tint[i] = tintFor(temps[i], hums[i])
            }
        }

        // Cave noise on a coarse grid (every 4 blocks), interpolated per block.
        val gA = FloatArray(5 * 17 * 5)
        val gB = FloatArray(5 * 17 * 5)
        val gC = FloatArray(5 * 17 * 5)
        for (gy in 0 until 17) {
            for (gz in 0 until 5) {
                for (gx in 0 until 5) {
                    val i = (gy * 5 + gz) * 5 + gx
                    val wx = (ox + gx * 4).toFloat()
                    val wy = (gy * 4).toFloat()
                    val wz = (oz + gz * 4).toFloat()
                    gA[i] = noise3(wx / 30f, wy / 20f, wz / 30f, seed + 201)
                    gB[i] = noise3(wx / 30f + 57f, wy / 20f + 31f, wz / 30f - 43f, seed + 202)
                    gC[i] = noise3(wx / 52f, wy / 26f, wz / 52f, seed + 203)
                }
            }
        }

        for (z in 0 until CS) {
            for (x in 0 until CS) {
                val i = z * CS + x
                val wx = ox + x
                val wz = oz + z
                val h = hts[i]
                val temp = temps[i]
                val hum = hums[i]
                val vd = vds[i]
                val mountain = h >= 46
                val cold = temp < 0.38f
                val hot = temp > 0.62f
                val beach = h <= SEA + 1
                val desert = !beach && !mountain && hot && hum < 0.50f
                val mesa = desert && fbm(wx / 140f, wz / 140f, 2, 777) > 0.56f
                val jungle = !beach && !mountain && temp > 0.56f && hum > 0.56f
                val swamp = !beach && !mountain && !cold && h <= SEA + 3 && hum > 0.55f
                val volc = vd < 1f && volcanoAdd(vd) > 2f
                val crater = vd < 0.16f

                var top = Blk.GRASS
                var fill = Blk.DIRT
                var fillDepth = 3
                if (beach) {
                    top = Blk.SAND
                    fill = Blk.SAND
                } else if (mountain) {
                    top = if (h >= 54) Blk.SNOW else Blk.STONE
                    fill = Blk.STONE
                } else if (desert) {
                    if (mesa) {
                        top = Blk.REDSAND
                        fill = Blk.REDSAND
                    } else {
                        top = Blk.SAND
                        fill = Blk.SAND
                        fillDepth = 4
                    }
                } else if (cold) {
                    top = Blk.SNOWGRASS
                } else if (swamp) {
                    top = Blk.MUD
                }
                if (volc) {
                    top = if (hash(wx, wz, seed + 61) < 0.12f) Blk.OBSIDIAN else Blk.BASALT
                    fill = Blk.BASALT
                    fillDepth = 4
                }
                val sandy = beach || (desert && !mesa)
                val carveTop = if (h <= SEA) h - 6 else if (mountain) h else h - fillDepth - 1

                for (y in 0..h) {
                    var b: Int
                    if (y == 0) {
                        b = Blk.BEDROCK
                    } else if (y == 1 && hash3(wx, y, wz, seed + 5) < 0.5f) {
                        b = Blk.BEDROCK
                    } else if (y < h - fillDepth) {
                        b = if (mesa && y >= h - 14) terraBlock(y, wx, wz)
                        else if (sandy && y >= h - fillDepth - 3) Blk.SANDSTONE
                        else Blk.STONE
                    } else if (y < h) {
                        b = fill
                    } else {
                        b = top
                    }

                    if (y in 3..carveTop && b != Blk.BEDROCK) {
                        val a = tri(gA, x, y, z)
                        val bb = tri(gB, x, y, z)
                        if (Math.abs(a - 0.5f) < 0.04f && Math.abs(bb - 0.5f) < 0.04f) {
                            b = Blk.AIR
                        } else if (y < 40 && tri(gC, x, y, z) > 0.80f) {
                            b = Blk.AIR
                        }
                    }

                    if (b == Blk.STONE && y >= 3 && y < h - 1) {
                        val n = noise3(wx / 2.3f, y / 2.3f, wz / 2.3f, seed + 301)
                        if (n > 0.80f) {
                            val r = hash3(wx, y, wz, seed + 3)
                            b = if (y <= 12 && r < 0.10f) Blk.DIAMOND
                            else if (y <= 16 && r < 0.22f) Blk.REDSTONE
                            else if (y <= 22 && r < 0.34f) Blk.GOLD
                            else if (h >= 44 && y >= 24 && r < 0.40f) Blk.EMERALD
                            else if (y <= 40 && r < 0.62f) Blk.IRON
                            else Blk.COAL
                        } else if (n < 0.07f && y >= 6 && y <= 48) {
                            b = Blk.GRAVEL
                        } else if (y >= 6 && y <= 46) {
                            val fr = hash3(wx, y, wz, seed + 88)
                            if (fr < 0.0030f) b = Blk.FOSSIL
                            else if (fr > 0.9990f) b = Blk.AMBER
                        }
                    }
                    c.blocks[c.idx(x, y, z)] = b.toByte()
                }

                // the pool of lava in the crater of a volcano
                if (crater && h >= 6) {
                    c.blocks[c.idx(x, h, z)] = Blk.LAVA.toByte()
                    c.blocks[c.idx(x, h - 1, z)] = Blk.LAVA.toByte()
                }

                for (y in (h + 1)..SEA) {
                    val wb = if (y == SEA && temp < 0.38f) Blk.ICE else Blk.WATER
                    c.blocks[c.idx(x, y, z)] = wb.toByte()
                }

                // ---- decorations ----
                if (h > SEA + 1 && h < 56 && c.blocks[c.idx(x, h, z)].toInt() == top) {
                    val r = hash(wx, wz, seed + 7)
                    val treeP = if (top == Blk.SNOWGRASS) 0.010f
                    else if (jungle) 0.050f
                    else if (hum > 0.58f) 0.040f
                    else if (hum > 0.46f) 0.006f
                    else 0.002f
                    if (top == Blk.GRASS && jungle && r < treeP) {
                        if (x in 4..11 && z in 4..11) jungleTree(c, x, h + 1, z, wx, wz)
                    } else if ((top == Blk.GRASS || top == Blk.SNOWGRASS) && r < treeP && x in 2..13 && z in 2..13) {
                        if (top == Blk.SNOWGRASS) spruce(c, x, h + 1, z, wx, wz) else oak(c, x, h + 1, z, wx, wz)
                    } else if (top == Blk.GRASS) {
                        val r2 = hash(wx, wz, seed + 19)
                        val dense = if (hum > 0.58f) 0.05f else 0f
                        val dryZone = hot && hum < 0.58f
                        var plant = Blk.AIR
                        if (jungle) {
                            plant = if (r2 < 0.14f) Blk.FERN
                            else if (r2 < 0.22f) Blk.TALLGRASS
                            else if (r2 < 0.226f) Blk.MUSHROOM
                            else Blk.AIR
                        } else {
                            plant = if (r2 < 0.10f + dense) (if (dryZone) Blk.DRYGRASS else Blk.TALLGRASS)
                            else if (r2 < 0.112f + dense) Blk.ROSE
                            else if (r2 < 0.124f + dense) Blk.DAISY
                            else Blk.AIR
                        }
                        if (plant != Blk.AIR && c.blocks[c.idx(x, h + 1, z)].toInt() == Blk.AIR) {
                            c.blocks[c.idx(x, h + 1, z)] = plant.toByte()
                        }
                    } else if (top == Blk.MUD) {
                        val r2 = hash(wx, wz, seed + 19)
                        val plant = if (r2 < 0.12f) Blk.FERN else if (r2 < 0.14f) Blk.MUSHROOM else Blk.AIR
                        if (plant != Blk.AIR && c.blocks[c.idx(x, h + 1, z)].toInt() == Blk.AIR) {
                            c.blocks[c.idx(x, h + 1, z)] = plant.toByte()
                        }
                    } else if (desert && top == Blk.SAND && x in 1..14 && z in 1..14 && h + 5 < CH) {
                        if (hash(wx, wz, seed + 23) < 0.007f) {
                            val hg = 1 + (hash(wx, wz, seed + 29) * 3f).toInt()
                            for (k in 0 until hg) c.blocks[c.idx(x, h + 1 + k, z)] = Blk.CACTUS.toByte()
                        }
                    }
                }
            }
        }
        applyEdits(c)
    }

    /** A tall jungle tree with a wide round crown. x and z are at least 4 blocks away from the chunk border. */
    private fun jungleTree(c: Chunk, x: Int, y: Int, z: Int, wx: Int, wz: Int) {
        val trunk = 8 + (hash(wx, wz, seed + 41) * 6f).toInt()
        if (y + trunk + 5 >= CH) return
        for (i in 0 until trunk) {
            c.blocks[c.idx(x, y + i, z)] = Blk.JUNGLELOG.toByte()
        }
        val top = y + trunk
        val rad = intArrayOf(2, 3, 4, 3, 2, 1)
        for (dy in -2..3) {
            val r = rad[dy + 2]
            for (dx in -r..r) {
                for (dz in -r..r) {
                    if (dx * dx + dz * dz > r * r + 1) continue
                    if (dx != 0 || dz != 0) {
                        if (hash(wx + dx, wz + dz, seed + dy + 43) < 0.10f) continue
                    }
                    val i = c.idx(x + dx, top + dy, z + dz)
                    if (c.blocks[i].toInt() == Blk.AIR) c.blocks[i] = Blk.JUNGLELEAVES.toByte()
                }
            }
        }
    }

    private fun applyEdits(c: Chunk) {
        val em = edits[key(c.cx, c.cz)] ?: return
        for ((i, v) in em) c.blocks[i] = v
    }

    private fun oak(c: Chunk, x: Int, y: Int, z: Int, wx: Int, wz: Int) {
        val trunk = 4 + (hash(wx, wz, seed + 13) * 3f).toInt()
        if (y + trunk + 3 >= CH) return
        for (i in 0 until trunk) {
            c.blocks[c.idx(x, y + i, z)] = Blk.WOOD.toByte()
        }
        val top = y + trunk
        for (dy in -2..2) {
            val r = if (dy >= 1) 1 else 2
            for (dx in -r..r) {
                for (dz in -r..r) {
                    if (Math.abs(dx) == r && Math.abs(dz) == r) {
                        if (r == 1 || hash(wx + dx, wz + dz, seed + dy + 31) < 0.5f) continue
                    }
                    val i = c.idx(x + dx, top + dy, z + dz)
                    if (c.blocks[i].toInt() == Blk.AIR) c.blocks[i] = Blk.LEAVES.toByte()
                }
            }
        }
    }

    private fun spruce(c: Chunk, x: Int, y: Int, z: Int, wx: Int, wz: Int) {
        val trunk = 5 + (hash(wx, wz, seed + 17) * 4f).toInt()
        if (y + trunk + 2 >= CH) return
        for (i in 0 until trunk) {
            c.blocks[c.idx(x, y + i, z)] = Blk.WOOD.toByte()
        }
        var r = 0
        var layer = 0
        var dy = y + trunk
        while (dy >= y + 2) {
            for (dx in -r..r) {
                for (dz in -r..r) {
                    if (r > 0 && Math.abs(dx) == r && Math.abs(dz) == r) continue
                    val i = c.idx(x + dx, dy, z + dz)
                    if (c.blocks[i].toInt() == Blk.AIR) c.blocks[i] = Blk.SPRUCE.toByte()
                }
            }
            layer++
            r = if (layer == 1) 1 else if (layer % 2 == 0) 2 else 1
            dy--
        }
    }
}
