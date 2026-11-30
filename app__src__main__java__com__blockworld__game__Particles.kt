package com.blockworld.game

/** Small textured chips that fly out when a block breaks. Render thread only. */
class Particles {
    private val max = 160
    /** Size in texels of the piece of a tile that one chip shows (6 of 32 before, now scaled with the tile size). */
    private val chip = Atlas.T * 3 / 16
    private val px = FloatArray(max)
    private val py = FloatArray(max)
    private val pz = FloatArray(max)
    private val vx = FloatArray(max)
    private val vy = FloatArray(max)
    private val vz = FloatArray(max)
    private val life = FloatArray(max)
    private val size = FloatArray(max)
    private val tu = IntArray(max)
    private val tv = IntArray(max)
    private var n = 0
    private val rnd = java.util.Random()

    val count: Int get() = n

    fun burst(x: Int, y: Int, z: Int, block: Int) {
        burstTile(x + 0.5f, y + 0.5f, z + 0.5f, 1.0f, Blk.tile(block, 2), 16)
    }

    /** Chips of any texture tile, spread around a point (creatures use this when they are hit). */
    fun burstTile(x: Float, y: Float, z: Float, spread: Float, tile: Int, count: Int) {
        val tx = (tile and Atlas.MASK) * Atlas.T
        val ty = (tile shr Atlas.SHIFT) * Atlas.T
        for (k in 0 until count) {
            if (n >= max) return
            val i = n++
            px[i] = x + (rnd.nextFloat() - 0.5f) * spread
            py[i] = y + (rnd.nextFloat() - 0.5f) * spread
            pz[i] = z + (rnd.nextFloat() - 0.5f) * spread
            vx[i] = (rnd.nextFloat() - 0.5f) * 3.5f
            vy[i] = rnd.nextFloat() * 3.5f + 0.5f
            vz[i] = (rnd.nextFloat() - 0.5f) * 3.5f
            life[i] = 0.5f + rnd.nextFloat() * 0.6f
            size[i] = 0.04f + rnd.nextFloat() * 0.05f
            tu[i] = tx + rnd.nextInt(Atlas.T - chip)
            tv[i] = ty + rnd.nextInt(Atlas.T - chip)
        }
    }

    fun update(dt: Float, world: World) {
        var i = 0
        while (i < n) {
            life[i] -= dt
            if (life[i] <= 0f) {
                n--
                px[i] = px[n]; py[i] = py[n]; pz[i] = pz[n]
                vx[i] = vx[n]; vy[i] = vy[n]; vz[i] = vz[n]
                life[i] = life[n]; size[i] = size[n]
                tu[i] = tu[n]; tv[i] = tv[n]
                continue
            }
            vy[i] -= 18f * dt
            val nx = px[i] + vx[i] * dt
            val ny = py[i] + vy[i] * dt
            val nz = pz[i] + vz[i] * dt
            if (Blk.solid(world.get(floorF(nx), floorF(ny), floorF(nz)))) {
                vx[i] *= 0.5f
                vz[i] *= 0.5f
                vy[i] = if (vy[i] < -1f) -vy[i] * 0.25f else 0f
            } else {
                px[i] = nx
                py[i] = ny
                pz[i] = nz
            }
            i++
        }
    }

    /** Adds camera facing quads to buf. Positions are relative to (ox, 0, oz). */
    fun build(buf: VertexBuf, world: World, ox: Int, oz: Int, yaw: Float) {
        val rx = Math.cos(yaw.toDouble()).toFloat()
        val rz = Math.sin(yaw.toDouble()).toFloat()
        val uvs = 65535f / Atlas.SIZE
        for (i in 0 until n) {
            val l = world.lightAt(floorF(px[i]), floorF(py[i]), floorF(pz[i]))
            val sky = (l shr 4) * 17
            val bl = (l and 15) * 17
            val s = size[i]
            val cx = px[i] - ox
            val cz = pz[i] - oz
            val cy = py[i]
            val u0 = ((tu[i] + 0.05f) * uvs + 0.5f).toInt()
            val u1 = ((tu[i] + chip - 0.05f) * uvs + 0.5f).toInt()
            val v0 = ((tv[i] + 0.05f) * uvs + 0.5f).toInt()
            val v1 = ((tv[i] + chip - 0.05f) * uvs + 0.5f).toInt()
            // corners: bottom-left, top-left, top-right, bottom-right
            val ax = Math.round((cx - rx * s) * 16f)
            val az = Math.round((cz - rz * s) * 16f)
            val bx = Math.round((cx + rx * s) * 16f)
            val bz = Math.round((cz + rz * s) * 16f)
            val yb = Math.round((cy - s) * 16f)
            val yt = Math.round((cy + s) * 16f)
            buf.vertex(ax, yb, az, u0, v1, 128, 128, 128, 255, sky, bl, 255, 0)
            buf.vertex(ax, yt, az, u0, v0, 128, 128, 128, 255, sky, bl, 255, 0)
            buf.vertex(bx, yt, bz, u1, v0, 128, 128, 128, 255, sky, bl, 255, 0)
            buf.vertex(ax, yb, az, u0, v1, 128, 128, 128, 255, sky, bl, 255, 0)
            buf.vertex(bx, yt, bz, u1, v0, 128, 128, 128, 255, sky, bl, 255, 0)
            buf.vertex(bx, yb, bz, u1, v1, 128, 128, 128, 255, sky, bl, 255, 0)
        }
    }
}
