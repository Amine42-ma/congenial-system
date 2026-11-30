package com.blockworld.game

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** What the game tells the screen about the player (always called from the render thread). */
interface GameListener {
    fun onHealth(health: Float, hurt: Boolean)
    fun onDeath()
    fun onMessage(text: String)
}

class GameRenderer(seed: Int) : GLSurfaceView.Renderer, CreatureHost {
    val world = World(seed)
    val player = Player(world)
    val sky = Sky()
    val particles = Particles()
    val sfx = Sfx()
    val creatures = Creatures(world, sfx)

    // Game state.
    @Volatile var creative = false
    @Volatile var dead = false
    @Volatile var targetInfo = ""
    var listener: GameListener? = null
    private var shownHealth = -1
    private var targetEntity: Entity? = null
    private var entVbo = 0
    private val entBuf = VertexBuf()

    // Controls (written by the UI thread, read by the render thread).
    @Volatile var joyX = 0f
    @Volatile var joyY = 0f
    @Volatile var jump = false
    @Volatile var down = false
    @Volatile var radius = 7
    @Volatile var placeMode = false
    @Volatile var selected = Blk.STONE
    @Volatile var holdAction = false
    /** Seconds between repeats while a finger is held on the screen (break / place speed). */
    @Volatile var holdInterval = 0.24f
    @Volatile var timeFrozen = false
    @Volatile var timeOfDay = 0.32f
    @Volatile var fps = 0

    private var lookDx = 0f
    private var lookDy = 0f
    private val lookLock = Any()

    fun addLook(dx: Float, dy: Float) {
        synchronized(lookLock) {
            lookDx += dx
            lookDy += dy
        }
    }

    private class MeshJob(val chunk: Chunk, val mesh: MeshData)

    private val uploads = ConcurrentLinkedQueue<MeshJob>()

    @Volatile private var running = false
    private var worker: Thread? = null
    @Volatile private var pChunkX = 0
    @Volatile private var pChunkZ = 0

    private var world3d: Prog? = null
    private var water3d: Prog? = null
    private var skyProg: Prog? = null
    private var flatProg: Prog? = null
    private var skinProg: Prog? = null
    private val boneArr = FloatArray(SkinModel.MAX_BONES * 12)
    private var texId = 0
    private var quadVbo = 0
    private var partVbo = 0
    private var lineVbo = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val invVp = FloatArray(16)
    private val ident = FloatArray(16)
    private val frustum = Frustum()
    private var aspect = 1.8f
    private var lastNs = 0L
    private var frame = 0
    private var spawned = false
    private var simTime = 0.0
    private var fpsAcc = 0.0
    private var fpsFrames = 0
    private var holdTimer = 0f
    private var target: IntArray? = null
    private val waterList = ArrayList<Chunk>()
    private val waterCmp = Comparator<Chunk> { a, b -> b.d2.compareTo(a.d2) }
    private val fogUnder = floatArrayOf(0.05f, 0.20f, 0.36f)
    private val fogTmp = FloatArray(3)

    companion object {
        private const val MAX_R = 12
        private const val DAY_SECONDS = 600.0
        private const val CLOUD_H = 84f

        // Chunk offsets around the player, nearest first (two rings more than the view distance, for light and meshing).
        private val OFFSETS: List<IntArray> = run {
            val list = ArrayList<IntArray>()
            val m = MAX_R + 2
            for (dx in -m..m) {
                for (dz in -m..m) {
                    if (dx * dx + dz * dz <= m * m) list.add(intArrayOf(dx, dz))
                }
            }
            list.sortBy { it[0] * it[0] + it[1] * it[1] }
            list
        }

        private val EDGES = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 0, 2, 1, 3, 4, 6, 5, 7, 0, 4, 1, 5, 2, 6, 3, 7)
    }

    fun applySave(d: SaveManager.Data) {
        timeOfDay = d.time
        player.restore(d.x, d.y, d.z, d.yaw, d.pitch, d.flying)
        player.health = d.health.coerceIn(1f, player.maxHealth)
        for ((k, m) in d.edits) {
            val cm = java.util.concurrent.ConcurrentHashMap<Int, Byte>()
            for ((i, v) in m) cm[i] = v
            world.edits[k] = cm
        }
        spawned = true
    }

    // ---------- background world builder ----------

    private fun startWorker() {
        if (worker?.isAlive == true) return
        running = true
        worker = Thread { workerLoop() }.also {
            it.name = "world-builder"
            it.isDaemon = true
            it.start()
        }
    }

    fun stopWorker() {
        running = false
        worker?.interrupt()
    }

    private fun neighborsReady(c: Chunk): Boolean {
        for (dx in -1..1) {
            for (dz in -1..1) {
                if (!world.chunks.containsKey(World.key(c.cx + dx, c.cz + dz))) return false
            }
        }
        return true
    }

    private fun remesh(c: Chunk) {
        c.dirty = false
        try {
            val data = Mesher.build(world, c)
            uploads.add(MeshJob(c, data))
        } catch (t: Throwable) {
            Log.e("BlockWorld", "mesh error", t)
        }
        c.meshed = true
    }

    private fun relightChunk(c: Chunk) {
        try {
            Lighting.compute(world, c)
        } catch (t: Throwable) {
            Log.e("BlockWorld", "light error", t)
            c.lit = true
        }
    }

    private fun workerLoop() {
        while (running) {
            try {
                val pcx = pChunkX
                val pcz = pChunkZ
                val r = radius
                val r2 = r * r + r
                val g2 = (r + 2) * (r + 2)   // two rings more than the view: light needs all 8 neighbours of a meshed chunk
                var did = false

                // 1. Chunks changed by the player (broken or placed blocks) come first.
                for (c in world.chunks.values) {
                    if (c.dirty && c.meshed && c.lit) {
                        remesh(c)
                        did = true
                        break
                    }
                }
                // 2. Light that has to be recalculated after a change.
                if (!did) {
                    for (c in world.chunks.values) {
                        if (c.relight && c.lit) {
                            c.relight = false
                            relightChunk(c)
                            if (c.meshed) remesh(c)
                            did = true
                            break
                        }
                    }
                }
                // 3. Generate, light and mesh the nearest chunk that still needs it.
                if (!did) {
                    for (o in OFFSETS) {
                        val d2 = o[0] * o[0] + o[1] * o[1]
                        if (d2 > g2) break
                        val cx = pcx + o[0]
                        val cz = pcz + o[1]
                        val k = World.key(cx, cz)
                        val c = world.chunks[k]
                        if (c == null) {
                            val nc = Chunk(cx, cz)
                            world.generate(nc)
                            world.chunks[k] = nc
                            did = true
                            break
                        }
                        if (d2 > r2) continue
                        if (!c.lit) {
                            if (neighborsReady(c)) {
                                relightChunk(c)
                                did = true
                                break
                            }
                        } else if (!c.meshed) {
                            remesh(c)
                            did = true
                            break
                        }
                    }
                }
                if (!did) Thread.sleep(25)
            } catch (e: InterruptedException) {
                return
            } catch (t: Throwable) {
                Log.e("BlockWorld", "builder error", t)
                try {
                    Thread.sleep(100)
                } catch (e: InterruptedException) {
                    return
                }
            }
        }
    }

    // ---------- OpenGL ----------

    private fun makeVbo(): Int {
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        return ids[0]
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.53f, 0.81f, 0.92f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)

        val attrs = arrayOf("aPos", "aUV", "aCol", "aLit")
        world3d = Prog(Shaders.WORLD_VS, Shaders.WORLD_FS, attrs)
        water3d = Prog(Shaders.WORLD_VS, Shaders.WATER_FS, attrs)
        skyProg = Prog(Shaders.SKY_VS, Shaders.SKY_FS, arrayOf("aPos"))
        flatProg = Prog(Shaders.FLAT_VS, Shaders.FLAT_FS, arrayOf("aPos"))
        skinProg = Prog(Shaders.SKIN_VS, Shaders.SKIN_FS, arrayOf("aPos", "aNor", "aUV", "aBone", "aW"))
        SkinModels.glLost()

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        Atlas.uploadToGL()

        // full screen quad for the sky
        quadVbo = makeVbo()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
        val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, quad.size * 4, FloatBuffer.wrap(quad), GLES20.GL_STATIC_DRAW)
        partVbo = makeVbo()
        lineVbo = makeVbo()
        entVbo = makeVbo()
        Matrix.setIdentityM(ident, 0)

        // The graphics context was (re)created: old buffers are gone, so every chunk needs a new mesh.
        uploads.clear()
        for (c in world.chunks.values) {
            c.vbo = 0
            c.vertCount = 0
            c.wvbo = 0
            c.wVertCount = 0
            c.meshed = false
        }
        if (!spawned) {
            player.spawn()
            spawned = true
        }
        startWorker()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
    }

    private fun fill(vbo: Int, data: ByteArray): Int {
        var id = vbo
        if (id == 0) id = makeVbo()
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size, ByteBuffer.wrap(data), GLES20.GL_STATIC_DRAW)
        return id
    }

    private fun upload(job: MeshJob) {
        val c = job.chunk
        if (world.chunks[World.key(c.cx, c.cz)] !== c) return
        val m = job.mesh
        c.vertCount = m.solidCount
        if (m.solidCount > 0) c.vbo = fill(c.vbo, m.solid)
        c.wVertCount = m.waterCount
        if (m.waterCount > 0) c.wvbo = fill(c.wvbo, m.water)
    }

    private fun freeBuffers(c: Chunk) {
        if (c.vbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(c.vbo), 0)
            c.vbo = 0
        }
        if (c.wvbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(c.wvbo), 0)
            c.wvbo = 0
        }
    }

    private fun unloadFar() {
        val r = radius + 3
        for (c in world.chunks.values) {
            val dx = c.cx - pChunkX
            val dz = c.cz - pChunkZ
            if (dx * dx + dz * dz > r * r) {
                world.chunks.remove(World.key(c.cx, c.cz))
                freeBuffers(c)
            }
        }
    }

    private fun setAttribs(count: Int) {
        for (i in 0 until 4) {
            if (i < count) GLES20.glEnableVertexAttribArray(i) else GLES20.glDisableVertexAttribArray(i)
        }
    }

    private fun pointers(vbo: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(0, 4, GLES20.GL_SHORT, false, 20, 0)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_UNSIGNED_SHORT, true, 20, 8)
        GLES20.glVertexAttribPointer(2, 4, GLES20.GL_UNSIGNED_BYTE, true, 20, 12)
        GLES20.glVertexAttribPointer(3, 4, GLES20.GL_UNSIGNED_BYTE, true, 20, 16)
    }

    private fun worldUniforms(
        p: Prog, ex: Float, ey: Float, ez: Float, time: Float,
        fogC: FloatArray, fogS: Float, fogE: Float, bright: Float
    ) {
        GLES20.glUniformMatrix4fv(p.u("uVP"), 1, false, vp, 0)
        GLES20.glUniform3f(p.u("uCam"), ex, ey, ez)
        GLES20.glUniform1f(p.u("uTime"), time)
        GLES20.glUniform3f(p.u("uFogColor"), fogC[0], fogC[1], fogC[2])
        GLES20.glUniform1f(p.u("uFogStart"), fogS)
        GLES20.glUniform1f(p.u("uFogEnd"), fogE)
        GLES20.glUniform3f(p.u("uSkyLight"), sky.skyLight[0], sky.skyLight[1], sky.skyLight[2])
        GLES20.glUniform1f(p.u("uBright"), bright)
        GLES20.glUniform1f(p.u("uScale"), 0.0625f)
    }

    /** Hurt jerk of the mesh dinosaurs: 0 -> 1 in a tenth of a second, then back to 0 (hurt counts down from 0.4). */
    private fun hurtAmount(h: Float): Float {
        if (h <= 0f) return 0f
        val u = 1f - Math.min(1f, h / 0.4f)
        val a = Math.min(1f, u / 0.25f)
        val up = a * a * (3f - 2f * a)
        val b = Math.min(1f, Math.max(0f, (u - 0.25f) / 0.75f))
        val dn = b * b * (3f - 2f * b)
        return up * (1f - dn)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        var dt = if (lastNs == 0L) 0.016 else (now - lastNs) / 1e9
        lastNs = now
        if (dt > 0.05) dt = 0.05
        fpsAcc += dt
        fpsFrames++
        if (fpsAcc >= 1.0) {
            fps = (fpsFrames / fpsAcc).toInt()
            fpsAcc = 0.0
            fpsFrames = 0
        }
        startWorker()
        simTime += dt

        var dx = 0f
        var dy = 0f
        synchronized(lookLock) {
            dx = lookDx
            dy = lookDy
            lookDx = 0f
            lookDy = 0f
        }
        if (!dead) {
            player.yaw += dx * 0.0035f
            player.pitch = (player.pitch - dy * 0.0035f).coerceIn(-1.5f, 1.5f)
            player.update(dt, joyX, joyY, jump, down)
        } else {
            player.update(dt, 0f, 0f, false, false)
        }
        if (!creative && player.flying) player.flying = false
        handleHealth(dt.toFloat())
        creatures.update(dt.toFloat(), player, creative || dead, this)
        pChunkX = Math.floorDiv(floorI(player.x), CS)
        pChunkZ = Math.floorDiv(floorI(player.z), CS)

        if (!timeFrozen) timeOfDay = (timeOfDay + (dt / DAY_SECONDS).toFloat()) % 1f
        sky.update(timeOfDay)
        particles.update(dt.toFloat(), world)

        var n = 0
        while (n < 3) {
            val job = uploads.poll() ?: break
            upload(job)
            n++
        }
        frame++
        if (frame % 90 == 0) unloadFar()

        val ex = player.x.toFloat()
        val ey = (player.y + 1.62).toFloat()
        val ez = player.z.toFloat()
        val cp = Math.cos(player.pitch.toDouble()).toFloat()
        val fx = (Math.sin(player.yaw.toDouble()) * cp).toFloat()
        val fy = Math.sin(player.pitch.toDouble()).toFloat()
        val fz = (-Math.cos(player.yaw.toDouble()) * cp).toFloat()
        val r = radius
        val far = (r + 3) * CS * 1.3f

        Matrix.perspectiveM(proj, 0, 70f, aspect, 0.12f, far)
        Matrix.setLookAtM(view, 0, ex, ey, ez, ex + fx, ey + fy, ez + fz, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        frustum.update(vp)

        // what the player looks at (for the outline and for breaking / placing)
        target = raycast(player.x, player.y + 1.62, player.z, fx.toDouble(), fy.toDouble(), fz.toDouble(), 6.0)

        // a creature in front of the crosshair (and in front of any block behind it) is what a tap hits
        val ent = creatures.pick(ex.toDouble(), ey.toDouble(), ez.toDouble(), fx.toDouble(), fy.toDouble(), fz.toDouble(), 3.8)
        var entFront = ent != null
        val tg0 = target
        if (ent != null && tg0 != null) {
            val bdx = tg0[0] + 0.5 - ex
            val bdy = tg0[1] + 0.5 - ey
            val bdz = tg0[2] + 0.5 - ez
            val bd = Math.sqrt(bdx * bdx + bdy * bdy + bdz * bdz) - 0.5
            if (creatures.pickT > bd) entFront = false
        }
        targetEntity = if (entFront) ent else null
        if (frame % 6 == 0) {
            val te = targetEntity
            targetInfo = if (te == null) "" else te.type.name + "  " + Math.ceil(te.hp.toDouble()).toInt() + "/" + te.type.hp.toInt()
        }

        // hold a finger on the screen to repeat the action
        if (holdAction) {
            holdTimer -= dt.toFloat()
            if (holdTimer <= 0f) {
                holdTimer = holdInterval
                tap()
            }
        } else {
            holdTimer = 0f
        }

        val underLava = player.headInLava
        val under = player.headInWater || underLava
        val fogC: FloatArray
        val fogS: Float
        val fogE: Float
        val bright: Float
        if (under) {
            if (underLava) {
                fogTmp[0] = 0.85f
                fogTmp[1] = 0.28f
                fogTmp[2] = 0.04f
                fogS = 0f
                fogE = 7f
                bright = 0.9f
            } else {
                val k = 0.25f + 0.75f * sky.daylight
                fogTmp[0] = fogUnder[0] * k
                fogTmp[1] = fogUnder[1] * k
                fogTmp[2] = fogUnder[2] * k
                fogS = 0f
                fogE = 24f
                bright = 0.10f
            }
            fogC = fogTmp
        } else {
            fogC = sky.horizon
            val fe = r * CS - 8f
            fogS = fe * 0.5f
            fogE = fe
            bright = 0.06f + 0.04f * sky.daylight
        }
        GLES20.glClearColor(fogC[0], fogC[1], fogC[2], 1f)
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val shaderTime = (simTime % 3600.0).toFloat()
        val wp = world3d
        val wt = water3d
        if (wp == null || wt == null || wp.id == 0) return

        // ---- opaque world ----
        GLES20.glUseProgram(wp.id)
        worldUniforms(wp, ex, ey, ez, shaderTime, fogC, fogS, fogE, bright)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(wp.u("uTex"), 0)
        setAttribs(4)

        val uOff = wp.u("uOff")
        val maxD = (r + 1) * CS.toFloat()
        waterList.clear()
        for (c in world.chunks.values) {
            if (c.vertCount == 0 && c.wVertCount == 0) continue
            val ox = c.cx * CS
            val oz = c.cz * CS
            val ddx = ox + CS / 2f - ex
            val ddz = oz + CS / 2f - ez
            val d2 = ddx * ddx + ddz * ddz
            if (d2 > maxD * maxD) continue
            if (!frustum.box(ox.toFloat(), 0f, oz.toFloat(), (ox + CS).toFloat(), CH.toFloat(), (oz + CS).toFloat())) continue
            c.d2 = d2
            if (c.vertCount > 0 && c.vbo != 0) {
                GLES20.glUniform3f(uOff, ox.toFloat(), 0f, oz.toFloat())
                pointers(c.vbo)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, c.vertCount)
            }
            if (c.wVertCount > 0 && c.wvbo != 0) waterList.add(c)
        }

        // ---- break particles ----
        if (particles.count > 0) {
            val ox = floorI(player.x)
            val oz = floorI(player.z)
            val pb = VertexBuf()
            particles.build(pb, world, ox, oz, player.yaw)
            if (pb.count > 0) {
                GLES20.glUniform3f(uOff, ox.toFloat(), 0f, oz.toFloat())
                val bytes = pb.bytes()
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, partVbo)
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bytes.size, ByteBuffer.wrap(bytes), GLES20.GL_DYNAMIC_DRAW)
                pointers(partVbo)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, pb.count)
            }
        }

        // ---- creatures (animals and dinosaurs) ----
        if (creatures.list.isNotEmpty()) {
            val cox = floorI(player.x)
            val coz = floorI(player.z)
            val md = Math.max(40f, Math.min(100f, (r + 1) * CS.toFloat()))
            creatures.build(entBuf, cox, coz, frustum, ex, ez, md)
            if (entBuf.count > 0) {
                GLES20.glUniform1f(wp.u("uScale"), 1f / 256f)
                GLES20.glUniform3f(uOff, cox.toFloat(), 0f, coz.toFloat())
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, entVbo)
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, entBuf.size(), entBuf.view(), GLES20.GL_DYNAMIC_DRAW)
                pointers(entVbo)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, entBuf.count)
                GLES20.glUniform1f(wp.u("uScale"), 0.0625f)
            }
        }

        // ---- the big dinosaurs: real meshes moved by a skeleton ----
        val kp = skinProg
        if (kp != null && kp.id != 0 && creatures.skinned.isNotEmpty()) {
            val cox = floorI(player.x)
            val coz = floorI(player.z)
            GLES20.glUseProgram(kp.id)
            worldUniforms(kp, ex, ey, ez, shaderTime, fogC, fogS, fogE, bright)
            GLES20.glUniform3f(kp.u("uSun"), sky.sunDir[0], sky.sunDir[1], sky.sunDir[2])
            GLES20.glUniform3f(kp.u("uOff"), cox.toFloat(), 0f, coz.toFloat())
            GLES20.glUniform1i(kp.u("uTex"), 0)
            for (i in 0 until 5) GLES20.glEnableVertexAttribArray(i)
            val uPos = kp.u("uPos")
            val uRot = kp.u("uRot")
            val uSc = kp.u("uSc")
            val uTint = kp.u("uTint")
            val uLit = kp.u("uLit")
            val uBone = kp.u("uBone")
            for (m in SkinModels.loaded()) {
                var bound = false
                for (e in creatures.skinned) {
                    if (e.type.key != m.key) continue
                    if (!bound) {
                        if (!m.bind(SkinModels.context())) break
                        bound = true
                    }
                    val sc = m.scale * e.scale
                    GLES20.glUniform3f(uPos, (e.x - cox).toFloat(), (e.y + m.lift * sc * e.move).toFloat(), (e.z - coz).toFloat())
                    GLES20.glUniform2f(uRot, cosF(e.yaw), sinF(e.yaw))
                    GLES20.glUniform1f(uSc, sc)
                    if (e.hurt > 0f) {
                        GLES20.glUniform3f(uTint, 2f, 0.63f, 0.63f)
                    } else {
                        val tn = e.tint / 255f * 2f
                        GLES20.glUniform3f(uTint, tn, tn, tn)
                    }
                    GLES20.glUniform2f(uLit, (e.lit shr 4) / 15f, (e.lit and 15) / 15f)
                    m.pose(boneArr, e.walk, e.move, e.atkT, hurtAmount(e.hurt))
                    GLES20.glUniform4fv(uBone, m.nb * 3, boneArr, 0)
                    m.draw()
                }
            }
            GLES20.glDisableVertexAttribArray(4)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            GLES20.glUseProgram(wp.id)
            setAttribs(4)
        }

        // ---- sky (only where nothing was drawn: depth is exactly 1) ----
        val sp = skyProg
        if (!under && sp != null && sp.id != 0) {
            Matrix.invertM(invVp, 0, vp, 0)
            GLES20.glUseProgram(sp.id)
            GLES20.glDepthMask(false)
            GLES20.glUniformMatrix4fv(sp.u("uInvVP"), 1, false, invVp, 0)
            GLES20.glUniform3f(sp.u("uCam"), ex, ey, ez)
            GLES20.glUniform3f(sp.u("uSunDir"), sky.sunDir[0], sky.sunDir[1], sky.sunDir[2])
            GLES20.glUniform3f(sp.u("uHorizon"), sky.horizon[0], sky.horizon[1], sky.horizon[2])
            GLES20.glUniform3f(sp.u("uZenith"), sky.zenith[0], sky.zenith[1], sky.zenith[2])
            GLES20.glUniform3f(sp.u("uCloudCol"), sky.cloud[0], sky.cloud[1], sky.cloud[2])
            val cx = ((player.x * 0.012 + simTime * 0.02) % 1000.0).toFloat()
            val cz = ((player.z * 0.012) % 1000.0).toFloat()
            GLES20.glUniform2f(sp.u("uCloud"), cx, cz)
            GLES20.glUniform1f(sp.u("uCloudH"), CLOUD_H)
            GLES20.glUniform1f(sp.u("uNight"), sky.night)
            GLES20.glUniform1f(sp.u("uTime"), shaderTime)
            setAttribs(1)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 8, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDepthMask(true)
        }

        // ---- water (transparent, far to near) ----
        if (waterList.isNotEmpty() && wt.id != 0) {
            waterList.sortWith(waterCmp)
            GLES20.glUseProgram(wt.id)
            worldUniforms(wt, ex, ey, ez, shaderTime, fogC, fogS, fogE, bright)
            GLES20.glUniform3f(wt.u("uCamF"), ex, ey, ez)
            GLES20.glUniform1f(wt.u("uTimeF"), shaderTime)
            GLES20.glUniform3f(wt.u("uSkyRefl"), sky.horizon[0], sky.horizon[1], sky.horizon[2])
            setAttribs(4)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            val wOff = wt.u("uOff")
            for (c in waterList) {
                GLES20.glUniform3f(wOff, (c.cx * CS).toFloat(), 0f, (c.cz * CS).toFloat())
                pointers(c.wvbo)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, c.wVertCount)
            }
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        // ---- block outline and under water tint ----
        val fp = flatProg
        if (fp != null && fp.id != 0) {
            val tg = target
            GLES20.glUseProgram(fp.id)
            setAttribs(1)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            if (tg != null && targetEntity == null) {
                val lines = outlineVerts(tg[0], tg[1], tg[2])
                GLES20.glUniformMatrix4fv(fp.u("uVP"), 1, false, vp, 0)
                GLES20.glUniform4f(fp.u("uColor"), 0f, 0f, 0f, 0.65f)
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, lineVbo)
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, lines.size * 4, FloatBuffer.wrap(lines), GLES20.GL_DYNAMIC_DRAW)
                GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 12, 0)
                GLES20.glLineWidth(3f)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, 24)
            }
            if (under) {
                GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                GLES20.glUniformMatrix4fv(fp.u("uVP"), 1, false, ident, 0)
                if (underLava) {
                    GLES20.glUniform4f(fp.u("uColor"), 0.95f, 0.30f, 0.02f, 0.55f)
                } else {
                    GLES20.glUniform4f(fp.u("uColor"), 0.06f, 0.24f, 0.46f, 0.30f)
                }
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
                GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 8, 0)
                // the quad has only x, y: attribute size 2 gives z = 0, w = 1 which is on screen
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            }
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun outlineVerts(x: Int, y: Int, z: Int): FloatArray {
        val e = 0.004f
        val x0 = x - e
        val x1 = x + 1 + e
        val y0 = y - e
        val y1 = y + 1 + e
        val z0 = z - e
        val z1 = z + 1 + e
        val out = FloatArray(72)
        for (i in 0 until 24) {
            val ci = EDGES[i]
            out[i * 3] = if ((ci and 1) != 0) x1 else x0
            out[i * 3 + 1] = if ((ci and 2) != 0) y1 else y0
            out[i * 3 + 2] = if ((ci and 4) != 0) z1 else z0
        }
        return out
    }

    // ---------- health, damage, death ----------

    private fun handleHealth(dt: Float) {
        val p = player
        if (creative) {
            p.pendingDamage = 0f
            if (p.health < p.maxHealth) p.health = p.maxHealth
            return
        }
        if (dead) {
            p.pendingDamage = 0f
            return
        }
        if (p.pendingDamage > 0f) {
            val d = p.pendingDamage
            p.pendingDamage = 0f
            applyDamage(d)
        }
        if (!dead) {
            if (p.regenDelay > 0f) {
                p.regenDelay -= dt
            } else if (p.health < p.maxHealth) {
                p.health = Math.min(p.maxHealth, p.health + dt * 0.25f)
            }
            val shown = Math.ceil(p.health.toDouble()).toInt()
            if (shown != shownHealth) {
                shownHealth = shown
                listener?.onHealth(p.health, false)
            }
        }
    }

    private fun applyDamage(a: Float) {
        if (creative || dead) return
        val p = player
        p.health -= a
        p.regenDelay = 6f
        sfx.playHurt()
        if (p.health <= 0f) {
            p.health = 0f
            dead = true
            listener?.onHealth(0f, true)
            listener?.onDeath()
        } else {
            shownHealth = Math.ceil(p.health.toDouble()).toInt()
            listener?.onHealth(p.health, true)
        }
    }

    /** Called from the screen thread through queueEvent. */
    fun respawn() {
        player.health = player.maxHealth
        player.pendingDamage = 0f
        player.regenDelay = 0f
        player.spawn()
        dead = false
        shownHealth = -1
        creatures.clear()
        listener?.onHealth(player.health, false)
    }

    /** Switch between survival and creative mode. */
    @JvmName("applyCreativeMode")
    fun setCreative(c: Boolean) {
        creative = c
        shownHealth = -1
        if (c) player.health = player.maxHealth else player.flying = false
        listener?.onHealth(player.health, false)
    }

    override fun hurtPlayer(amount: Float, fromX: Double, fromZ: Double) {
        if (creative || dead) return
        val mul = if (creatures.difficulty == 2) 1.5f else 1f
        player.knock(fromX, fromZ, 6.0)
        applyDamage(amount * mul)
    }

    override fun creatureKilled(e: Entity) {
        val heal = Math.min(8f, 2f + e.type.hp * 0.2f)
        sfx.playEat()
        if (creative) {
            listener?.onMessage(e.type.name)
            return
        }
        if (player.health < player.maxHealth) {
            player.health = Math.min(player.maxHealth, player.health + heal)
            shownHealth = Math.ceil(player.health.toDouble()).toInt()
            listener?.onHealth(player.health, false)
        }
        listener?.onMessage(e.type.name + "  +" + heal.toInt() + " ♥")
    }

    override fun burst(x: Float, y: Float, z: Float, tile: Int, count: Int) {
        particles.burstTile(x, y, z, 1.0f, tile, count)
    }

    // ---------- break / place blocks (render thread) ----------

    fun tap() {
        if (dead) return
        val te = targetEntity
        if (te != null) {
            creatures.hit(te, 3f, player.x, player.z, this)
            sfx.playHit()
            return
        }
        val hit = target ?: return
        if (!placeMode) {
            val b = world.get(hit[0], hit[1], hit[2])
            if (hit[1] > 0 && b != Blk.BEDROCK) {
                world.set(hit[0], hit[1], hit[2], Blk.AIR)
                particles.burst(hit[0], hit[1], hit[2], b)
                sfx.playBreak()
            }
        } else {
            val bx = hit[0] + hit[3]
            val by = hit[1] + hit[4]
            val bz = hit[2] + hit[5]
            if (by < 0 || by >= CH) return
            val old = world.get(bx, by, bz)
            val replaceable = old == Blk.AIR || old == Blk.WATER || old == Blk.LAVA || Blk.cross(old)
            if (!replaceable) return
            if (Blk.solid(selected) && player.overlapsBlock(bx, by, bz)) return
            world.set(bx, by, bz, selected)
            sfx.playPlace()
        }
    }

    /** Voxel ray walk. Returns x, y, z of the block hit and the normal of the face that was hit. */
    private fun raycast(
        ox: Double, oy: Double, oz: Double,
        dx: Double, dy: Double, dz: Double, maxD: Double
    ): IntArray? {
        var x = floorI(ox)
        var y = floorI(oy)
        var z = floorI(oz)
        val sx = if (dx > 0) 1 else -1
        val sy = if (dy > 0) 1 else -1
        val sz = if (dz > 0) 1 else -1
        val inf = 1e30
        val tdx = if (dx != 0.0) Math.abs(1.0 / dx) else inf
        val tdy = if (dy != 0.0) Math.abs(1.0 / dy) else inf
        val tdz = if (dz != 0.0) Math.abs(1.0 / dz) else inf
        var tmx = if (dx > 0) (x + 1 - ox) / dx else if (dx < 0) (ox - x) / (-dx) else inf
        var tmy = if (dy > 0) (y + 1 - oy) / dy else if (dy < 0) (oy - y) / (-dy) else inf
        var tmz = if (dz > 0) (z + 1 - oz) / dz else if (dz < 0) (oz - z) / (-dz) else inf
        var nx = 0
        var ny = 0
        var nz = 0
        var t = 0.0
        while (t <= maxD) {
            if ((nx != 0 || ny != 0 || nz != 0) && Blk.targetable(world.get(x, y, z))) {
                return intArrayOf(x, y, z, nx, ny, nz)
            }
            if (tmx < tmy && tmx < tmz) {
                t = tmx
                tmx += tdx
                x += sx
                nx = -sx
                ny = 0
                nz = 0
            } else if (tmy < tmz) {
                t = tmy
                tmy += tdy
                y += sy
                nx = 0
                ny = -sy
                nz = 0
            } else {
                t = tmz
                tmz += tdz
                z += sz
                nx = 0
                ny = 0
                nz = -sz
            }
        }
        return null
    }
}
