package com.blockworld.game

class Player(private val world: World) {
    var x = 8.5
    var y = 90.0
    var z = 8.5
    var vy = 0.0
    var yaw = 0f
    var pitch = 0f
    var onGround = false
    @Volatile var flying = false
    @Volatile var autoJump = true
    var inWater = false
    var headInWater = false
    var inLava = false
    var headInLava = false
    private var pendingSpawn = true

    // ---- health ----
    val maxHealth = 20f
    @Volatile var health = 20f
    /** Damage taken from falling, lava and drowning; the game takes it away once per frame. */
    var pendingDamage = 0f
    /** Seconds without natural healing after a hit. */
    var regenDelay = 0f
    private var airT = 0f
    private var lavaT = 0f
    private var kx = 0.0
    private var kz = 0.0

    /** Picks a dry start column; the exact height is found when its chunk exists. */
    fun spawn() {
        val s = world.findSpawn()
        x = s[0] + 0.5
        z = s[1] + 0.5
        y = 90.0
        vy = 0.0
        kx = 0.0
        kz = 0.0
        pendingSpawn = true
    }

    fun restore(px: Double, py: Double, pz: Double, yw: Float, pt: Float, fly: Boolean) {
        x = px
        y = py
        z = pz
        yaw = yw
        pitch = pt
        flying = fly
        vy = 0.0
        pendingSpawn = false
    }

    /** A push away from a point (a creature that hit the player). */
    fun knock(fromX: Double, fromZ: Double, power: Double) {
        val dx = x - fromX
        val dz = z - fromZ
        val l = Math.sqrt(dx * dx + dz * dz)
        if (l < 0.01) return
        kx = dx / l * power
        kz = dz / l * power
        if (onGround) {
            vy = 5.0
            onGround = false
        }
    }

    /** True when the player's box (0.6 x 1.8) overlaps a solid block at this position. */
    fun collides(px: Double, py: Double, pz: Double): Boolean {
        val x0 = floorI(px - 0.3)
        val x1 = floorI(px + 0.3)
        val y0 = floorI(py)
        val y1 = floorI(py + 1.79)
        val z0 = floorI(pz - 0.3)
        val z1 = floorI(pz + 0.3)
        for (bx in x0..x1) {
            for (by in y0..y1) {
                for (bz in z0..z1) {
                    if (Blk.solid(world.get(bx, by, bz))) return true
                }
            }
        }
        return false
    }

    /** True when the player's box overlaps the block cell (bx, by, bz). */
    fun overlapsBlock(bx: Int, by: Int, bz: Int): Boolean {
        return x + 0.3 > bx && x - 0.3 < bx + 1 &&
            y + 1.8 > by && y < by + 1 &&
            z + 0.3 > bz && z - 0.3 < bz + 1
    }

    private fun resolveSpawn() {
        val bx = floorI(x)
        val bz = floorI(z)
        for (dx in 0..5) {
            for (dz in 0..5) {
                val gy = world.groundY(bx + dx, bz + dz)
                if (gy >= SEA) {
                    x = bx + dx + 0.5
                    z = bz + dz + 0.5
                    y = gy + 1.0
                    vy = 0.0
                    pendingSpawn = false
                    return
                }
            }
        }
        y = world.heightAt(bx, bz) + 3.0
        vy = 0.0
        pendingSpawn = false
    }

    fun update(dt: Double, joyX: Float, joyY: Float, jump: Boolean, down: Boolean) {
        val cx = Math.floorDiv(floorI(x), CS)
        val cz = Math.floorDiv(floorI(z), CS)
        // Wait until the ground under the player exists, so nobody falls through the world.
        if (world.chunks[World.key(cx, cz)] == null) return
        if (pendingSpawn) resolveSpawn()

        val steps = Math.ceil(dt / 0.016).toInt().coerceAtLeast(1)
        val sdt = dt / steps
        val sy = Math.sin(yaw.toDouble())
        val cy = Math.cos(yaw.toDouble())
        var wx = sy * joyY + cy * joyX
        var wz = -cy * joyY + sy * joyX
        val len = Math.sqrt(wx * wx + wz * wz)
        if (len > 1.0) {
            wx /= len
            wz /= len
        }
        val moving = len > 0.1
        val bx = floorI(x)
        val bz = floorI(z)
        inWater = world.get(bx, floorI(y + 0.5), bz) == Blk.WATER
        headInWater = world.get(bx, floorI(y + 1.62), bz) == Blk.WATER
        inLava = world.get(bx, floorI(y + 0.3), bz) == Blk.LAVA || world.get(bx, floorI(y + 1.0), bz) == Blk.LAVA
        headInLava = world.get(bx, floorI(y + 1.62), bz) == Blk.LAVA
        val swim = inWater || inLava
        val fly = flying
        val speed = if (fly) 10.0 else if (inLava) 1.8 else if (inWater) 2.6 else 4.8

        for (i in 0 until steps) {
            if (fly) {
                val target = if (jump) 6.5 else if (down) -6.5 else 0.0
                vy += (target - vy) * Math.min(1.0, 10.0 * sdt)
            } else {
                if (jump) {
                    if (swim) {
                        vy = 3.0
                    } else if (onGround) {
                        vy = 8.6
                        onGround = false
                    }
                }
                vy -= (if (swim) 8.0 else 26.0) * sdt
                if (vy < -40.0) vy = -40.0
                if (swim && vy < -3.0) vy = -3.0
            }

            val canHop = autoJump && !fly && !swim && onGround && moving
            val nx = x + (wx * speed + kx) * sdt
            if (!collides(nx, y, z)) {
                x = nx
            } else if (canHop && !collides(nx, y + 1.05, z) && !collides(x, y + 1.05, z)) {
                vy = 8.6
                onGround = false
            }
            val nz = z + (wz * speed + kz) * sdt
            if (!collides(x, y, nz)) {
                z = nz
            } else if (canHop && !collides(x, y + 1.05, nz) && !collides(x, y + 1.05, z)) {
                vy = 8.6
                onGround = false
            }
            val ny = y + vy * sdt
            if (!collides(x, ny, z)) {
                y = ny
                onGround = false
            } else {
                if (vy < 0.0) {
                    onGround = true
                    // a hard landing hurts
                    if (!fly && !swim && vy < -14.0) pendingDamage += ((-vy - 13.0) * 0.9).toFloat()
                }
                vy = 0.0
            }
        }
        val decay = Math.max(0.0, 1.0 - 7.0 * dt)
        kx *= decay
        kz *= decay

        // lava burns, deep water drowns
        if (inLava && !fly) {
            lavaT += dt.toFloat()
            if (lavaT >= 0.5f) {
                lavaT -= 0.5f
                pendingDamage += 3f
            }
        } else {
            lavaT = 0f
        }
        if (headInWater) {
            airT += dt.toFloat()
            if (airT > 12f) {
                airT -= 1f
                pendingDamage += 2f
            }
        } else {
            airT = 0f
        }
        if (y < -30.0) spawn()
    }
}
