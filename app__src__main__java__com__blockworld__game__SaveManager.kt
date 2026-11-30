package com.blockworld.game

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Saves the world seed, the player, the time of day and every block the player changed. */
object SaveManager {
    private const val MAGIC_OLD = 0x42573032
    private const val MAGIC = 0x42573033

    class Data(
        val seed: Int,
        val time: Float,
        val x: Double,
        val y: Double,
        val z: Double,
        val yaw: Float,
        val pitch: Float,
        val flying: Boolean,
        val edits: HashMap<Long, HashMap<Int, Byte>>,
        val health: Float
    )

    private fun file(ctx: Context): File = File(ctx.filesDir, "world.dat")

    fun delete(ctx: Context) {
        try {
            file(ctx).delete()
        } catch (t: Throwable) {
            Log.e("BlockWorld", "delete failed", t)
        }
    }

    fun save(ctx: Context, gr: GameRenderer) {
        try {
            // Snapshot first, so the file is consistent even while the game thread edits blocks.
            val keys = ArrayList<Long>()
            val counts = ArrayList<Int>()
            val idxs = ArrayList<Int>()
            val vals = ArrayList<Byte>()
            for ((k, m) in gr.world.edits) {
                var c = 0
                for ((i, v) in m) {
                    idxs.add(i)
                    vals.add(v)
                    c++
                }
                keys.add(k)
                counts.add(c)
            }
            val tmp = File(ctx.filesDir, "world.tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(gr.world.seed)
                out.writeFloat(gr.timeOfDay)
                out.writeDouble(gr.player.x)
                out.writeDouble(gr.player.y)
                out.writeDouble(gr.player.z)
                out.writeFloat(gr.player.yaw)
                out.writeFloat(gr.player.pitch)
                out.writeBoolean(gr.player.flying)
                out.writeFloat(gr.player.health)
                out.writeInt(keys.size)
                var p = 0
                for (n in 0 until keys.size) {
                    out.writeLong(keys[n])
                    out.writeInt(counts[n])
                    for (j in 0 until counts[n]) {
                        out.writeInt(idxs[p])
                        out.writeByte(vals[p].toInt())
                        p++
                    }
                }
            }
            val dst = file(ctx)
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
        } catch (t: Throwable) {
            Log.e("BlockWorld", "save failed", t)
        }
    }

    fun load(ctx: Context): Data? {
        val f = file(ctx)
        if (!f.exists()) return null
        var result: Data? = null
        try {
            val inp = DataInputStream(BufferedInputStream(FileInputStream(f)))
            try {
                val magic = inp.readInt()
                if (magic == MAGIC || magic == MAGIC_OLD) {
                    val seed = inp.readInt()
                    val time = inp.readFloat()
                    val x = inp.readDouble()
                    val y = inp.readDouble()
                    val z = inp.readDouble()
                    val yaw = inp.readFloat()
                    val pitch = inp.readFloat()
                    val flying = inp.readBoolean()
                    val health = if (magic == MAGIC) inp.readFloat() else 20f
                    val edits = HashMap<Long, HashMap<Int, Byte>>()
                    val chunks = inp.readInt()
                    for (n in 0 until chunks) {
                        val k = inp.readLong()
                        val cnt = inp.readInt()
                        val m = HashMap<Int, Byte>()
                        for (j in 0 until cnt) {
                            val i = inp.readInt()
                            val v = inp.readByte()
                            m[i] = v
                        }
                        edits[k] = m
                    }
                    result = Data(seed, time, x, y, z, yaw, pitch, flying, edits, health)
                }
            } finally {
                inp.close()
            }
        } catch (t: Throwable) {
            Log.e("BlockWorld", "load failed", t)
            result = null
        }
        return result
    }
}
