package com.blockworld.game

import java.util.Random

/** Texture tiles of the creatures in the atlas (made together with assets/atlas.png). */
object Tiles {
    private val MAP = hashMapOf<String, Int>(
        "PIG_SKIN" to 64,
        "PIG_FACE" to 65,
        "PIG_SNOUT" to 66,
        "COW_SKIN" to 67,
        "COW_FACE" to 68,
        "SHEEP_WOOL" to 69,
        "SHEEP_FACE" to 70,
        "SHEEP_SKIN" to 71,
        "CHICKEN_BODY" to 72,
        "CHICKEN_FACE" to 73,
        "BEAK" to 74,
        "COMB" to 75,
        "RABBIT_FUR" to 76,
        "RABBIT_FACE" to 77,
        "DEER_FUR" to 78,
        "DEER_FACE" to 79,
        "WOLF_FUR" to 80,
        "WOLF_FACE" to 81,
        "HORSE_FUR" to 82,
        "HORSE_FACE" to 83,
        "MANE" to 84,
        "HORN" to 85,
        "TAIL_WHITE" to 86,
        "COMPY_SKIN" to 87,
        "COMPY_FACE" to 88,
        "RAPTOR_SKIN" to 89,
        "RAPTOR_FACE" to 90,
        "TREX_SKIN" to 91,
        "TREX_FACE" to 92,
        "TEETH" to 93,
        "BELLY" to 94,
        "TRIC_SKIN" to 95,
        "TRIC_FACE" to 96,
        "FRILL" to 97,
        "BRACH_SKIN" to 98,
        "BRACH_FACE" to 99,
        "STEGO_SKIN" to 100,
        "STEGO_PLATE" to 101,
        "STEGO_FACE" to 102,
        "PTERO_SKIN" to 103,
        "PTERO_FACE" to 104,
        "PTERO_WING" to 105,
        "ANKY_SKIN" to 106,
        "ANKY_FACE" to 107,
        "ANKY_ARMOR" to 108,
        "SPINO_SKIN" to 109,
        "SPINO_FACE" to 110,
        "SPINO_SAIL" to 111,
        "ALLO_SKIN" to 112,
        "ALLO_FACE" to 113,
        "CARNO_SKIN" to 114,
        "CARNO_FACE" to 115,
        "PARA_SKIN" to 116,
        "PARA_FACE" to 117,
        "PARA_CREST" to 118,
        "DILO_SKIN" to 119,
        "DILO_FACE" to 120,
        "DILO_CREST" to 121,
        "PACHY_SKIN" to 122,
        "PACHY_FACE" to 123,
        "GALLI_SKIN" to 124,
        "GALLI_FACE" to 125,
        "CLAW" to 126,
        "PLAYER_SKIN" to 127,
        "PLAYER_FACE" to 128,
        "PLAYER_HAIR" to 129,
        "PLAYER_TORSO_FRONT" to 130,
        "PLAYER_TORSO_BACK" to 131,
        "PLAYER_TORSO_SIDE" to 132,
        "PLAYER_SLEEVE" to 133,
        "PLAYER_HAND" to 134,
        "PLAYER_BELT" to 135,
        "PLAYER_PANTS" to 136,
        "PLAYER_BOOTS" to 137,
        "PLAYER_HAT" to 138,
        "PLAYER_HAT_BAND" to 139,
        "PLAYER_BACKPACK" to 140,
        "PLAYER_STRAP" to 141
    )

    fun id(name: String): Int {
        val v = MAP[name]
        return v ?: 0
    }
}

/**
 * One box of a creature's body. Sizes are stored as half sizes. A part may swing around a pivot:
 * legs and heads turn around the X axis, tails and necks around the Y axis, wings around the Z axis.
 */
class Part(
    val kind: Int,
    val cx: Float, val cy: Float, val cz: Float,
    val hx: Float, val hy: Float, val hz: Float,
    val front: Int, val other: Int,
    val amp: Float, val phase: Float,
    val pvx: Float, val pvy: Float, val pvz: Float
) {
    companion object {
        const val NONE = 0
        const val LEG = 1
        const val SWAY = 2
        const val BOB = 3
        const val FLAP = 4
        const val JAW = 5
    }
}

/** A kind of creature: size, speed, behaviour and the boxes of its body. */
class EType(
    val id: Int,
    val key: String,
    val name: String,
    val w: Float,
    val h: Float,
    val hp: Float,
    val walk: Float,
    val run: Float,
    val mode: Int,
    val dmg: Float,
    val reach: Float,
    val cooldown: Float,
    val aggro: Float,
    val step: Int,
    val hop: Float,
    val weight: Int,
    val group: Int,
    val maxCount: Int,
    val habitat: Int,
    val voice: Int,
    val parts: Array<Part>
) {
    /** The tile used for the chips that fly out when the creature is hit. */
    val skinTile: Int
        get() = if (parts.isNotEmpty()) parts[0].other else 0
}

/** One living creature. */
class Entity(val type: EType, var x: Double, var y: Double, var z: Double) {
    var vx = 0.0
    var vy = 0.0
    var vz = 0.0
    var yaw = 0f
    var targetYaw = 0f
    var hp = type.hp
    var onGround = false
    var inWater = false
    var hurt = 0f
    var anger = 0f
    var flee = 0f
    var stateT = 0f
    var walkNow = false
    var walk = 0f
    var move = 0f
    var life = 0f
    var atkCd = 0f
    var jaw = 0f
    var flap = 0f
    var voiceT = 4f
    var cruiseY = 0.0
    var hover = 0f
    var retreat = 0f
    var checkT = 0f
    var scale = 1f
    var tint = 128
    var dead = false
    /** Seconds since the bite animation began (negative: not attacking). Used by the mesh dinosaurs. */
    var atkT = -1f
    /** World light at the body, packed as (sky shl 4) or block; set when the creature is drawn with a mesh. */
    var lit = 0
}

/** What the creatures need from the game. */
interface CreatureHost {
    fun hurtPlayer(amount: Float, fromX: Double, fromZ: Double)
    fun creatureKilled(e: Entity)
    fun burst(x: Float, y: Float, z: Float, tile: Int, count: Int)
}

/** The creature models and the creature table, written as text and read once at start. */
object CreatureData {
    private const val MODELS = """
# kind cx cy cz  sx sy sz  TILE FRONT  [amp phase [pvx pvy pvz]]   (forward is -Z, feet at y = 0)
@PIG
n    0 0.55 0.0     0.7 0.55 1.0     PIG_SKIN -
bob  0 0.68 -0.66   0.5 0.45 0.5     PIG_SKIN PIG_FACE   0.08 0 0 0.62 -0.42
bob  0 0.6 -0.97    0.26 0.2 0.12    PIG_SKIN PIG_SNOUT  0.08 0 0 0.62 -0.42
bob  -0.17 0.95 -0.62 0.14 0.1 0.14  PIG_SKIN -          0.08 0 0 0.62 -0.42
bob  0.17 0.95 -0.62  0.14 0.1 0.14  PIG_SKIN -          0.08 0 0 0.62 -0.42
leg  -0.2 0.2 -0.33  0.2 0.4 0.2     PIG_SKIN - 0.7 0
leg  0.2 0.2 -0.33   0.2 0.4 0.2     PIG_SKIN - 0.7 3.14
leg  -0.2 0.2 0.33   0.2 0.4 0.2     PIG_SKIN - 0.7 3.14
leg  0.2 0.2 0.33    0.2 0.4 0.2     PIG_SKIN - 0.7 0
bob  0 0.7 0.55      0.08 0.08 0.14  PIG_SKIN - 0.5 0 0 0.7 0.5
@COW
n    0 1.0 0.1       0.9 0.8 1.5     COW_SKIN -
bob  0 1.2 -0.95     0.55 0.5 0.5    COW_SKIN COW_FACE   0.1 0 0 1.25 -0.65
bob  -0.3 1.5 -0.9   0.09 0.16 0.09  HORN -              0.1 0 0 1.25 -0.65
bob  0.3 1.5 -0.9    0.09 0.16 0.09  HORN -              0.1 0 0 1.25 -0.65
bob  -0.38 1.28 -0.88 0.18 0.08 0.12 COW_SKIN -          0.1 0 0 1.25 -0.65
bob  0.38 1.28 -0.88  0.18 0.08 0.12 COW_SKIN -          0.1 0 0 1.25 -0.65
leg  -0.3 0.3 -0.4   0.22 0.6 0.22   COW_SKIN - 0.6 0
leg  0.3 0.3 -0.4    0.22 0.6 0.22   COW_SKIN - 0.6 3.14
leg  -0.3 0.3 0.6    0.22 0.6 0.22   COW_SKIN - 0.6 3.14
leg  0.3 0.3 0.6     0.22 0.6 0.22   COW_SKIN - 0.6 0
n    0 0.58 0.5      0.3 0.12 0.3    PIG_SKIN -
bob  0 1.1 0.88      0.08 0.6 0.08   COW_SKIN - 0.25 0 0 1.4 0.88
@SHEEP
n    0 0.9 0.05      0.95 0.85 1.2   SHEEP_WOOL -
bob  0 1.05 -0.78    0.44 0.44 0.44  SHEEP_SKIN SHEEP_FACE 0.1 0 0 1.1 -0.5
bob  0 1.3 -0.74     0.5 0.14 0.5    SHEEP_WOOL -        0.1 0 0 1.1 -0.5
bob  -0.3 1.1 -0.75  0.16 0.08 0.12  SHEEP_SKIN -        0.1 0 0 1.1 -0.5
bob  0.3 1.1 -0.75   0.16 0.08 0.12  SHEEP_SKIN -        0.1 0 0 1.1 -0.5
leg  -0.22 0.25 -0.4 0.18 0.5 0.18   SHEEP_SKIN - 0.6 0
leg  0.22 0.25 -0.4  0.18 0.5 0.18   SHEEP_SKIN - 0.6 3.14
leg  -0.22 0.25 0.5  0.18 0.5 0.18   SHEEP_SKIN - 0.6 3.14
leg  0.22 0.25 0.5   0.18 0.5 0.18   SHEEP_SKIN - 0.6 0
n    0 1.0 0.7       0.18 0.18 0.14  SHEEP_WOOL -
@CHICKEN
n    0 0.4 0.0       0.4 0.36 0.5    CHICKEN_BODY -
bob  0 0.74 -0.26    0.22 0.26 0.22  CHICKEN_BODY CHICKEN_FACE 0.15 0 0 0.6 -0.2
bob  0 0.7 -0.4      0.1 0.07 0.1    BEAK -              0.15 0 0 0.6 -0.2
bob  0 0.9 -0.26     0.06 0.1 0.12   COMB -              0.15 0 0 0.6 -0.2
bob  0 0.63 -0.38    0.05 0.08 0.05  COMB -              0.15 0 0 0.6 -0.2
flap 0.22 0.46 0.0   0.06 0.24 0.34  CHICKEN_BODY - 0.8 0 0.2 0.58 0
flap -0.22 0.46 0.0  0.06 0.24 0.34  CHICKEN_BODY - -0.8 0 -0.2 0.58 0
leg  -0.1 0.15 0.02  0.06 0.3 0.06   BEAK - 0.8 0
leg  0.1 0.15 0.02   0.06 0.3 0.06   BEAK - 0.8 3.14
n    0 0.55 0.3      0.2 0.26 0.1    CHICKEN_BODY -
@RABBIT
n    0 0.26 0.02     0.3 0.28 0.46   RABBIT_FUR -
bob  0 0.42 -0.28    0.24 0.22 0.24  RABBIT_FUR RABBIT_FACE 0.1 0 0 0.35 -0.2
bob  -0.07 0.66 -0.26 0.07 0.3 0.05  RABBIT_FUR -        0.2 0 0 0.52 -0.26
bob  0.07 0.66 -0.26  0.07 0.3 0.05  RABBIT_FUR -        0.2 1.5 0 0.52 -0.26
leg  -0.12 0.12 0.12 0.1 0.22 0.22   RABBIT_FUR - 0.9 0
leg  0.12 0.12 0.12  0.1 0.22 0.22   RABBIT_FUR - 0.9 0
leg  -0.1 0.1 -0.14  0.08 0.2 0.08   RABBIT_FUR - 0.9 3.14
leg  0.1 0.1 -0.14   0.08 0.2 0.08   RABBIT_FUR - 0.9 3.14
n    0 0.28 0.27     0.12 0.12 0.1   TAIL_WHITE -
@DEER
n    0 1.0 0.0       0.5 0.5 1.1     DEER_FUR -
bob  0 1.35 -0.52    0.22 0.55 0.22  DEER_FUR -          0.05 0 0 1.1 -0.45
bob  0 1.68 -0.68    0.28 0.28 0.42  DEER_FUR DEER_FACE  0.05 0 0 1.1 -0.45
bob  -0.17 1.78 -0.5 0.16 0.1 0.08   DEER_FUR -          0.05 0 0 1.1 -0.45
bob  0.17 1.78 -0.5  0.16 0.1 0.08   DEER_FUR -          0.05 0 0 1.1 -0.45
bob  -0.09 2.0 -0.62 0.05 0.32 0.05  HORN -              0.05 0 0 1.1 -0.45
bob  0.09 2.0 -0.62  0.05 0.32 0.05  HORN -              0.05 0 0 1.1 -0.45
bob  -0.16 2.12 -0.62 0.12 0.04 0.04 HORN -              0.05 0 0 1.1 -0.45
bob  0.16 2.12 -0.62  0.12 0.04 0.04 HORN -              0.05 0 0 1.1 -0.45
leg  -0.14 0.5 -0.4  0.12 1.0 0.12   DEER_FUR - 0.6 0
leg  0.14 0.5 -0.4   0.12 1.0 0.12   DEER_FUR - 0.6 3.14
leg  -0.14 0.5 0.4   0.12 1.0 0.12   DEER_FUR - 0.6 3.14
leg  0.14 0.5 0.4    0.12 1.0 0.12   DEER_FUR - 0.6 0
bob  0 1.18 0.6      0.1 0.14 0.1    TAIL_WHITE - 0.15 0 0 1.2 0.55
@HORSE
n    0 1.05 0.0      0.7 0.7 1.5     HORSE_FUR -
bob  0 1.55 -0.72    0.3 0.7 0.3     HORSE_FUR -         0.05 0 0 1.3 -0.6
bob  0 1.85 -0.98    0.3 0.34 0.6    HORSE_FUR HORSE_FACE 0.05 0 0 1.3 -0.6
bob  0 1.62 -0.55    0.1 0.8 0.16    MANE -              0.05 0 0 1.3 -0.6
bob  -0.1 2.08 -0.78 0.08 0.16 0.08  HORSE_FUR -         0.05 0 0 1.3 -0.6
bob  0.1 2.08 -0.78  0.08 0.16 0.08  HORSE_FUR -         0.05 0 0 1.3 -0.6
leg  -0.2 0.5 -0.55  0.2 1.0 0.2     HORSE_FUR - 0.55 0
leg  0.2 0.5 -0.55   0.2 1.0 0.2     HORSE_FUR - 0.55 3.14
leg  -0.2 0.5 0.55   0.2 1.0 0.2     HORSE_FUR - 0.55 3.14
leg  0.2 0.5 0.55    0.2 1.0 0.2     HORSE_FUR - 0.55 0
bob  0 1.2 0.78      0.12 0.8 0.12   MANE - 0.25 0 0 1.55 0.75
@WOLF
n    0 0.55 0.0      0.46 0.42 0.9   WOLF_FUR -
bob  0 0.72 -0.62    0.36 0.34 0.3   WOLF_FUR WOLF_FACE  0.06 0 0 0.65 -0.45
bob  0 0.64 -0.86    0.18 0.16 0.22  WOLF_FUR -          0.06 0 0 0.65 -0.45
bob  -0.12 0.94 -0.58 0.1 0.14 0.06  WOLF_FUR -          0.06 0 0 0.65 -0.45
bob  0.12 0.94 -0.58  0.1 0.14 0.06  WOLF_FUR -          0.06 0 0 0.65 -0.45
leg  -0.15 0.2 -0.32 0.14 0.4 0.14   WOLF_FUR - 0.75 0
leg  0.15 0.2 -0.32  0.14 0.4 0.14   WOLF_FUR - 0.75 3.14
leg  -0.15 0.2 0.32  0.14 0.4 0.14   WOLF_FUR - 0.75 3.14
leg  0.15 0.2 0.32   0.14 0.4 0.14   WOLF_FUR - 0.75 0
sway 0 0.62 0.62     0.12 0.12 0.45  WOLF_FUR - 0.35 0 0 0.62 0.4
@COMPY
n    0      0.36 0.05  0.24 0.26 0.5  COMPY_SKIN -
bob  0      0.58 -0.21 0.12 0.3  0.12 COMPY_SKIN -          0.1 0    0      0.45 -0.13
bob  0      0.76 -0.31 0.16 0.16 0.3  COMPY_SKIN COMPY_FACE 0.1 0    0      0.45 -0.13
sway 0      0.4  0.55  0.1  0.1  0.6  COMPY_SKIN -          0.3 0    0      0.4  0.28
leg  -0.1   0.17 0.05  0.08 0.34 0.1  COMPY_SKIN -          0.9 0    -0.1   0.34 0.05
leg  0.1    0.17 0.05  0.08 0.34 0.1  COMPY_SKIN -          0.9 3.14 0.1    0.34 0.05
bob  -0.115 0.45 -0.2  0.05 0.05 0.14 COMPY_SKIN -          0.4 0    -0.115 0.45 -0.2
bob  0.115  0.45 -0.2  0.05 0.05 0.14 COMPY_SKIN -          0.4 1.5  0.115  0.45 -0.2
@RAPTOR
n    0      0.78 0     0.4  0.46 0.9  RAPTOR_SKIN -
n    0      1.12 -0.5  0.22 0.42 0.22 RAPTOR_SKIN -
n    0      1.36 -0.72 0.26 0.26 0.5  RAPTOR_SKIN RAPTOR_FACE
jaw  0      1.22 -0.72 0.2  0.08 0.42 BELLY       -           -0.55 0    0      1.25 -0.5
sway 0      0.82 0.85  0.2  0.2  1.1  RAPTOR_SKIN -           0.18  0    0      0.82 0.45
sway 0      0.8  1.7   0.12 0.12 0.7  RAPTOR_SKIN -           0.18  0    0      0.82 0.45
leg  -0.24  0.38 0.12  0.2  0.76 0.24 RAPTOR_SKIN -           0.7   0    -0.24  0.76 0.12
leg  0.24   0.38 0.12  0.2  0.76 0.24 RAPTOR_SKIN -           0.7   3.14 0.24   0.76 0.12
leg  -0.24  0.06 -0.08 0.16 0.12 0.4  RAPTOR_SKIN -           0.7   0    -0.24  0.76 0.12
leg  0.24   0.06 -0.08 0.16 0.12 0.4  RAPTOR_SKIN -           0.7   3.14 0.24   0.76 0.12
leg  -0.24  0.1  -0.3  0.06 0.06 0.14 HORN        -           0.7   0    -0.24  0.76 0.14
leg  0.24   0.1  -0.3  0.06 0.06 0.14 HORN        -           0.7   3.14 0.24   0.76 0.14
bob  -0.193 0.9  -0.42 0.07 0.07 0.3  RAPTOR_SKIN -           0.4   0    -0.193 0.9  -0.42
bob  0.193  0.9  -0.42 0.07 0.07 0.3  RAPTOR_SKIN -           0.4   1.5  0.193  0.9  -0.42
@TREX
n    0     2     0.2   1.3  1.5  2.4  TREX_SKIN -
n    0     2.65  -1.1  0.95 1    0.9  TREX_SKIN -
n    0     3.05  -1.8  0.95 0.85 1.2  TREX_SKIN TREX_FACE
jaw  0     2.7   -1.85 0.8  0.2  1    BELLY     -         -0.55 0    0      2.78 -1.25
n    0     2.63  -2.3  0.7  0.1  0.1  TEETH     TEETH
sway 0     1.95  1.7   0.85 0.85 1.3  TREX_SKIN -         0.1   0    0      2    1.2
sway 0     1.85  2.8   0.55 0.55 1    TREX_SKIN -         0.1   0    0      2    1.2
sway 0     1.75  3.7   0.32 0.32 0.9  TREX_SKIN -         0.1   0    0      2    1.2
leg  -0.6  0.9   0.3   0.55 1.8  0.7  TREX_SKIN -         0.5   0    -0.6   1.8  0.3
leg  0.6   0.9   0.3   0.55 1.8  0.7  TREX_SKIN -         0.5   3.14 0.6    1.8  0.3
leg  -0.6  0.14  0     0.55 0.28 1    TREX_SKIN -         0.5   0    -0.6   1.8  0.3
leg  0.6   0.14  0     0.55 0.28 1    TREX_SKIN -         0.5   3.14 0.6    1.8  0.3
bob  -0.55 2.3   -0.95 0.16 0.16 0.5  TREX_SKIN -         0.3   0    -0.55  2.3  -0.95
bob  0.55  2.3   -0.95 0.16 0.16 0.5  TREX_SKIN -         0.3   1.5  0.55   2.3  -0.95
n    -0.42 3.495 -1.75 0.3  0.14 0.55 TREX_SKIN -
n    0.42  3.495 -1.75 0.3  0.14 0.55 TREX_SKIN -
bob  -0.55 2.22  -1.22 0.1  0.1  0.24 CLAW      -         0.3   0    -0.475 2.33 -0.95
bob  0.55  2.22  -1.22 0.1  0.1  0.24 CLAW      -         0.3   1.5  0.475  2.33 -0.95
leg  -0.6  0.1   -0.6  0.14 0.14 0.3  CLAW      -         0.5   0    -0.6   1.8  0.32
leg  0.6   0.1   -0.6  0.14 0.14 0.3  CLAW      -         0.5   3.14 0.6    1.8  0.32
@TRIC
n    0     1.25  0.3    1.5  1.3  2.4  TRIC_SKIN -
n    0     1.1   -1.475 0.9  0.85 1.2  TRIC_SKIN TRIC_FACE
n    0     0.85  -2.125 0.4  0.3  0.4  HORN      HORN
n    0     1.65  -0.925 1.7  1.2  0.15 FRILL     FRILL
n    -0.32 1.535 -1.9   0.12 0.12 0.8  HORN      -
n    0.32  1.535 -1.9   0.12 0.12 0.8  HORN      -
n    0     1.4   -1.975 0.14 0.18 0.4  HORN      -
leg  -0.55 0.5   -0.45  0.42 1    0.42 TRIC_SKIN -         0.5  0    -0.55 1   -0.45
leg  0.55  0.5   -0.45  0.42 1    0.42 TRIC_SKIN -         0.5  3.14 0.55  1   -0.45
leg  -0.55 0.5   1      0.42 1    0.42 TRIC_SKIN -         0.5  3.14 -0.55 1   1
leg  0.55  0.5   1      0.42 1    0.42 TRIC_SKIN -         0.5  0    0.55  1   1
sway 0     1.1   1.9    0.4  0.4  1.1  TRIC_SKIN -         0.15 0    0     1.2 1.4
@BRACH
n    0    3    0.3   2    1.8  3.2  BRACH_SKIN -
sway 0    3.9  -1.6  0.9  1    0.9  BRACH_SKIN -          0.08 0    0    3.6 -1.3
sway 0    4.8  -1.95 0.75 1    0.75 BRACH_SKIN -          0.08 0    0    3.6 -1.3
sway 0    5.7  -2.3  0.65 1    0.65 BRACH_SKIN -          0.08 0    0    3.6 -1.3
sway 0    6.5  -2.6  0.55 0.8  0.55 BRACH_SKIN -          0.08 0    0    3.6 -1.3
sway 0    7.05 -2.9  0.5  0.45 0.85 BRACH_SKIN BRACH_FACE 0.08 0    0    3.6 -1.3
leg  -0.8 1.2  -0.9  0.65 2.4  0.65 BRACH_SKIN -          0.3  0    -0.8 2.4 -0.9
leg  0.8  1.2  -0.9  0.65 2.4  0.65 BRACH_SKIN -          0.3  3.14 0.8  2.4 -0.9
leg  -0.8 1.2  1.3   0.65 2.4  0.65 BRACH_SKIN -          0.3  3.14 -0.8 2.4 1.3
leg  0.8  1.2  1.3   0.65 2.4  0.65 BRACH_SKIN -          0.3  0    0.8  2.4 1.3
sway 0    3    2.65  0.9  0.8  1.6  BRACH_SKIN -          0.1  0    0    3   1.85
sway 0    2.7  3.95  0.5  0.5  1.2  BRACH_SKIN -          0.1  0    0    3   1.85
@STEGO
n    0     1.15  0     1.2  1.1  2.4  STEGO_SKIN  -
bob  0     0.95  -1.35 0.5  0.55 0.5  STEGO_SKIN  -           0.08 0    0     1    -1.2
bob  0     0.8   -1.8  0.4  0.4  0.7  STEGO_SKIN  STEGO_FACE  0.08 0    0     1    -1.2
n    0     1.95  -0.85 0.1  0.6  0.45 STEGO_PLATE STEGO_PLATE
n    0     2.05  -0.35 0.1  0.8  0.5  STEGO_PLATE STEGO_PLATE
n    0     2.15  0.15  0.1  1    0.55 STEGO_PLATE STEGO_PLATE
n    0     2.075 0.65  0.1  0.85 0.5  STEGO_PLATE STEGO_PLATE
n    0     2     1.075 0.1  0.6  0.45 STEGO_PLATE STEGO_PLATE
sway 0     1.1   1.75  0.5  0.5  1.2  STEGO_SKIN  -           0.15 0    0     1.1  1.05
sway -0.2  1.15  2.5   0.08 0.08 0.5  HORN        -           0.15 0    0     1.1  1.05
sway 0.2   1.15  2.5   0.08 0.08 0.5  HORN        -           0.15 0    0     1.1  1.05
sway -0.12 1.32  2.55  0.08 0.08 0.5  HORN        -           0.15 0    0     1.1  1.05
sway 0.12  1.32  2.55  0.08 0.08 0.5  HORN        -           0.15 0    0     1.1  1.05
leg  -0.5  0.5   0.7   0.4  1    0.45 STEGO_SKIN  -           0.4  0    -0.5  1    0.7
leg  0.5   0.5   0.7   0.4  1    0.45 STEGO_SKIN  -           0.4  3.14 0.5   1    0.7
leg  -0.45 0.38  -0.7  0.32 0.76 0.34 STEGO_SKIN  -           0.4  3.14 -0.45 0.76 -0.7
leg  0.45  0.38  -0.7  0.32 0.76 0.34 STEGO_SKIN  -           0.4  0    0.45  0.76 -0.7
@PTERO
n    0     0.45 0     0.3  0.26 0.7  PTERO_SKIN -
n    0     0.5  -0.55 0.2  0.2  0.3  PTERO_SKIN PTERO_FACE
n    0     0.52 -0.95 0.1  0.1  0.6  PTERO_SKIN -
n    0     0.65 -0.4  0.06 0.24 0.4  PTERO_WING PTERO_WING
flap 0.6   0.47 0     1    0.05 0.8  PTERO_WING -          0.55  0    0.1   0.47 0
flap 1.5   0.47 0.15  0.9  0.05 0.55 PTERO_WING -          0.55  0    0.1   0.47 0
flap -0.6  0.47 0     1    0.05 0.8  PTERO_WING -          -0.55 0    -0.1  0.47 0
flap -1.5  0.47 0.15  0.9  0.05 0.55 PTERO_WING -          -0.55 0    -0.1  0.47 0
n    0     0.42 0.5   0.1  0.06 0.4  PTERO_SKIN -
n    0     0.42 0.75  0.3  0.04 0.2  PTERO_WING -
leg  -0.08 0.27 0.1   0.05 0.2  0.05 PTERO_SKIN -          0.3   0    -0.08 0.37 0.1
leg  0.08  0.27 0.1   0.05 0.2  0.05 PTERO_SKIN -          0.3   3.14 0.08  0.37 0.1
@ALLO
n    0      1.45 0.1   0.95 1.05 1.9  ALLO_SKIN -
n    0      1.95 -0.8  0.7  0.8  0.7  ALLO_SKIN -
n    0      2.3  -1.15 0.55 0.6  0.55 ALLO_SKIN -
n    0      2.45 -1.75 0.62 0.62 0.95 ALLO_SKIN ALLO_FACE
jaw  0      2.15 -1.7  0.54 0.14 0.8  BELLY     -         -0.5 0    0      2.22  -1.3
n    0      2.22 -2.2  0.5  0.08 0.08 TEETH     TEETH
n    -0.22  2.79 -1.6  0.1  0.16 0.3  HORN      -
n    0.22   2.79 -1.6  0.1  0.16 0.3  HORN      -
sway 0      1.4  1.4   0.7  0.7  1.2  ALLO_SKIN -         0.12 0    0      1.45  0.95
sway 0      1.35 2.4   0.5  0.5  1    ALLO_SKIN -         0.12 0    0      1.45  0.95
sway 0      1.3  3.25  0.3  0.3  0.8  ALLO_SKIN -         0.12 0    0      1.45  0.9
bob  -0.495 1.55 -0.75 0.14 0.14 0.4  ALLO_SKIN -         0.3  0    -0.495 1.55  -0.75
bob  0.495  1.55 -0.75 0.14 0.14 0.4  ALLO_SKIN -         0.3  1.5  0.495  1.55  -0.75
bob  -0.52  1.5  -0.98 0.1  0.08 0.2  CLAW      -         0.3  0    -0.52  1.618 -0.75
bob  0.52   1.5  -0.98 0.1  0.08 0.2  CLAW      -         0.3  1.5  0.52   1.618 -0.75
leg  -0.4   0.75 0.2   0.45 1.5  0.6  ALLO_SKIN -         0.5  0    -0.4   1.5   0.2
leg  0.4    0.75 0.2   0.45 1.5  0.6  ALLO_SKIN -         0.5  3.14 0.4    1.5   0.2
leg  -0.4   0.1  -0.05 0.4  0.2  0.8  ALLO_SKIN -         0.5  0    -0.4   1.5   0.2
leg  0.4    0.1  -0.05 0.4  0.2  0.8  ALLO_SKIN -         0.5  3.14 0.4    1.5   0.2
leg  -0.4   0.1  -0.5  0.12 0.12 0.24 CLAW      -         0.5  0    -0.4   1.5   0.2
leg  0.4    0.1  -0.5  0.12 0.12 0.24 CLAW      -         0.5  3.14 0.4    1.5   0.2
@CARNO
n    0     1.3  0.1    0.9  1    1.7  CARNO_SKIN -
n    0     1.75 -0.7   0.65 0.75 0.65 CARNO_SKIN -
n    0     1.95 -1.25  0.6  0.6  0.9  CARNO_SKIN CARNO_FACE
jaw  0     1.68 -1.2   0.52 0.14 0.8  BELLY      -          -0.5 0    0     1.75 -0.85
n    0     1.78 -1.692 0.5  0.08 0.08 TEETH      TEETH
n    -0.2  2.38 -1.45  0.1  0.36 0.1  HORN       -
n    0.2   2.38 -1.45  0.1  0.36 0.1  HORN       -
n    0     2.25 -1     0.3  0.1  0.4  CARNO_SKIN -
bob  -0.45 1.15 -0.7   0.1  0.1  0.26 CARNO_SKIN -          0.25 0    -0.45 1.15 -0.7
bob  0.45  1.15 -0.7   0.1  0.1  0.26 CARNO_SKIN -          0.25 1.5  0.45  1.15 -0.7
sway 0     1.25 1.2    0.7  0.7  1.1  CARNO_SKIN -          0.12 0    0     1.3  0.8
sway 0     1.2  2.1    0.5  0.5  0.9  CARNO_SKIN -          0.12 0    0     1.3  0.8
sway 0     1.15 2.9    0.3  0.3  0.8  CARNO_SKIN -          0.12 0    0     1.3  0.8
leg  -0.38 0.7  0.2    0.4  1.4  0.55 CARNO_SKIN -          0.55 0    -0.38 1.4  0.2
leg  0.38  0.7  0.2    0.4  1.4  0.55 CARNO_SKIN -          0.55 3.14 0.38  1.4  0.2
leg  -0.38 0.1  -0.05  0.38 0.2  0.8  CARNO_SKIN -          0.55 0    -0.38 1.4  0.2
leg  0.38  0.1  -0.05  0.38 0.2  0.8  CARNO_SKIN -          0.55 3.14 0.38  1.4  0.2
leg  -0.38 0.1  -0.5   0.12 0.12 0.24 CLAW       -          0.55 0    -0.38 1.4  0.2
leg  0.38  0.1  -0.5   0.12 0.12 0.24 CLAW       -          0.55 3.14 0.38  1.4  0.2
@SPINO
n    0     1.7  0.3   1.1  1.2  2.3  SPINO_SKIN -
n    0     2.15 -1.1  0.8  0.85 0.8  SPINO_SKIN -
n    0     2.3  -1.6  0.6  0.65 0.6  SPINO_SKIN -
n    0     2.35 -2.3  0.55 0.5  1.4  SPINO_SKIN SPINO_FACE
jaw  0     2.05 -2.3  0.5  0.14 1.3  BELLY      -          -0.5 0    0     2.15 -1.7
n    0     2.15 -2.98 0.5  0.08 0.1  TEETH      TEETH
n    0     2.63 -2.3  0.12 0.16 0.5  SPINO_SAIL SPINO_SAIL
n    0     2.7  -0.7  0.1  0.8  0.55 SPINO_SAIL SPINO_SAIL
n    0     2.85 -0.15 0.1  1.2  0.55 SPINO_SAIL SPINO_SAIL
n    0     2.95 0.35  0.1  1.3  0.55 SPINO_SAIL SPINO_SAIL
n    0     2.8  0.95  0.1  1.1  0.55 SPINO_SAIL SPINO_SAIL
n    0     2.6  1.5   0.1  0.7  0.55 SPINO_SAIL SPINO_SAIL
bob  -0.58 1.4  -1    0.2  0.2  0.6  SPINO_SKIN -          0.25 0    -0.58 1.4  -1
bob  0.58  1.4  -1    0.2  0.2  0.6  SPINO_SKIN -          0.25 1.5  0.58  1.4  -1
bob  -0.58 1.3  -1.35 0.12 0.1  0.2  CLAW       -          0.25 0    -0.58 1.4  -0.97
bob  0.58  1.3  -1.35 0.12 0.1  0.2  CLAW       -          0.25 1.5  0.58  1.4  -0.97
sway 0     1.6  1.8   0.8  0.8  1.4  SPINO_SKIN -          0.12 0    0     1.7  1.4
sway 0     1.5  3     0.55 0.6  1.2  SPINO_SKIN -          0.12 0    0     1.7  1.4
sway 0     1.4  4     0.35 0.4  1    SPINO_SKIN -          0.12 0    0     1.7  1.4
leg  -0.5  0.7  0.5   0.45 1.4  0.65 SPINO_SKIN -          0.45 0    -0.5  1.4  0.5
leg  0.5   0.7  0.5   0.45 1.4  0.65 SPINO_SKIN -          0.45 3.14 0.5   1.4  0.5
leg  -0.5  0.12 0.2   0.42 0.24 0.9  SPINO_SKIN -          0.45 0    -0.5  1.4  0.5
leg  0.5   0.12 0.2   0.42 0.24 0.9  SPINO_SKIN -          0.45 3.14 0.5   1.4  0.5
@ANKYLO
n    0     0.85 0.1   1.5  0.7  2    ANKY_SKIN  -
n    0     1.25 -0.25 1.55 0.2  0.8  ANKY_ARMOR ANKY_ARMOR
n    0     1.25 0.55  1.55 0.2  0.8  ANKY_ARMOR ANKY_ARMOR
n    0     1.25 1.1   1.2  0.2  0.4  ANKY_ARMOR ANKY_ARMOR
n    -0.77 1    -0.45 0.14 0.14 0.5  HORN       -
n    0.77  1    -0.45 0.14 0.14 0.5  HORN       -
n    -0.77 1    0.35  0.14 0.14 0.5  HORN       -
n    0.77  1    0.35  0.14 0.14 0.5  HORN       -
n    -0.45 1.41 -0.2  0.12 0.22 0.12 HORN       -
n    0.45  1.41 -0.2  0.12 0.22 0.12 HORN       -
n    -0.45 1.41 0.6   0.12 0.22 0.12 HORN       -
n    0.45  1.41 0.6   0.12 0.22 0.12 HORN       -
bob  0     0.75 -1.2  0.8  0.5  0.7  ANKY_SKIN  ANKY_FACE  0.06 0    0     0.8  -0.85
bob  0     1    -1.2  0.84 0.16 0.7  ANKY_ARMOR ANKY_ARMOR 0.06 0    0     0.8  -0.9
bob  -0.36 0.97 -1.55 0.1  0.12 0.3  HORN       -          0.06 0    0.02  0.85 -1
bob  0.36  0.97 -1.55 0.1  0.12 0.3  HORN       -          0.06 0    -0.02 0.85 -1
sway 0     0.7  1.55  0.7  0.5  1.2  ANKY_SKIN  -          0.2  0    0     0.75 1.1
sway 0     0.65 2.5   0.45 0.4  1    ANKY_SKIN  -          0.2  0    0     0.75 1.1
sway 0     0.72 3.3   0.85 0.55 0.7  ANKY_ARMOR ANKY_ARMOR 0.2  0    0     0.75 1.1
leg  -0.65 0.3  -0.7  0.4  0.6  0.4  ANKY_SKIN  -          0.5  0    -0.65 0.6  -0.7
leg  0.65  0.3  -0.7  0.4  0.6  0.4  ANKY_SKIN  -          0.5  3.14 0.65  0.6  -0.7
leg  -0.65 0.3  0.9   0.4  0.6  0.4  ANKY_SKIN  -          0.5  3.14 -0.65 0.6  0.9
leg  0.65  0.3  0.9   0.4  0.6  0.4  ANKY_SKIN  -          0.5  0    0.65  0.6  0.9
@PARA
n    0     1.5  0.1   0.8  0.9  1.7  PARA_SKIN  -
bob  0     2.1  -0.9  0.45 0.9  0.5  PARA_SKIN  -          0.06 0    0     1.75 -0.7
bob  0     2.6  -1.2  0.45 0.5  0.9  PARA_SKIN  PARA_FACE  0.06 0    0     1.75 -0.7
bob  0     2.52 -1.72 0.5  0.2  0.3  PARA_SKIN  -          0.06 0    0     1.75 -0.7
bob  0     2.87 -0.8  0.14 0.14 1.3  PARA_CREST PARA_CREST 0.06 0    0     1.7  -0.7
bob  0     2.78 -0.3  0.14 0.2  0.5  PARA_CREST PARA_CREST 0.06 0    0     1.75 -0.7
bob  -0.42 1.15 -0.75 0.14 0.5  0.14 PARA_SKIN  -          0.4  0    -0.42 1.15 -0.75
bob  0.42  1.15 -0.75 0.14 0.5  0.14 PARA_SKIN  -          0.4  1.5  0.42  1.15 -0.75
sway 0     1.4  1.25  0.6  0.6  1    PARA_SKIN  -          0.1  0    0     1.5  0.95
sway 0     1.3  2.15  0.4  0.4  0.9  PARA_SKIN  -          0.1  0    0     1.5  0.95
sway 0     1.25 2.95  0.25 0.25 0.8  PARA_SKIN  -          0.1  0    0     1.5  0.95
leg  -0.35 0.75 0.25  0.35 1.5  0.5  PARA_SKIN  -          0.5  0    -0.35 1.5  0.25
leg  0.35  0.75 0.25  0.35 1.5  0.5  PARA_SKIN  -          0.5  3.14 0.35  1.5  0.25
leg  -0.35 0.1  0     0.35 0.2  0.7  PARA_SKIN  -          0.5  0    -0.35 1.5  0.25
leg  0.35  0.1  0     0.35 0.2  0.7  PARA_SKIN  -          0.5  3.14 0.35  1.5  0.25
@DILO
n    0     1.05 0.1   0.6  0.7  1.4  DILO_SKIN  -
n    0     1.45 -0.6  0.4  0.6  0.4  DILO_SKIN  -
n    0     1.62 -0.5  0.75 0.5  0.08 DILO_CREST DILO_CREST
n    0     1.75 -0.95 0.42 0.4  0.75 DILO_SKIN  DILO_FACE
jaw  0     1.58 -0.95 0.36 0.1  0.65 BELLY      -          -0.5 0    0     1.62 -0.65
n    -0.1  2.02 -0.85 0.06 0.3  0.5  DILO_CREST DILO_CREST
n    0.1   2.02 -0.85 0.06 0.3  0.5  DILO_CREST DILO_CREST
bob  -0.3  1.05 -0.55 0.1  0.1  0.35 DILO_SKIN  -          0.4  0    -0.3  1.05 -0.55
bob  0.3   1.05 -0.55 0.1  0.1  0.35 DILO_SKIN  -          0.4  1.5  0.3   1.05 -0.55
sway 0     1    1     0.45 0.45 0.9  DILO_SKIN  -          0.15 0    0     1.05 0.7
sway 0     0.95 1.8   0.3  0.3  0.8  DILO_SKIN  -          0.15 0    0     1.05 0.7
sway 0     0.9  2.5   0.2  0.2  0.7  DILO_SKIN  -          0.15 0    0     1.05 0.7
leg  -0.28 0.5  0.15  0.28 1    0.38 DILO_SKIN  -          0.7  0    -0.28 1    0.15
leg  0.28  0.5  0.15  0.28 1    0.38 DILO_SKIN  -          0.7  3.14 0.28  1    0.15
leg  -0.28 0.08 -0.1  0.3  0.16 0.6  DILO_SKIN  -          0.7  0    -0.28 1    0.15
leg  0.28  0.08 -0.1  0.3  0.16 0.6  DILO_SKIN  -          0.7  3.14 0.28  1    0.15
leg  -0.28 0.1  -0.42 0.08 0.08 0.14 CLAW       -          0.7  0    -0.28 1    0.15
leg  0.28  0.1  -0.42 0.08 0.08 0.14 CLAW       -          0.7  3.14 0.28  1    0.15
@PACHY
n    0      1     0.1   0.65 0.8  1.3  PACHY_SKIN -
n    0      1.35  -0.55 0.4  0.5  0.4  PACHY_SKIN -
bob  0      1.55  -0.85 0.5  0.45 0.6  PACHY_SKIN PACHY_FACE 0.05 0    0      1.4   -0.55
bob  0      1.835 -0.8  0.46 0.22 0.5  PACHY_SKIN PACHY_FACE 0.05 0    0      1.385 -0.55
bob  -0.25  1.55  -0.62 0.1  0.1  0.12 HORN       -          0.05 0    0.03   1.4   -0.55
bob  0.25   1.55  -0.62 0.1  0.1  0.12 HORN       -          0.05 0    -0.03  1.4   -0.55
bob  -0.325 0.95  -0.5  0.1  0.35 0.1  PACHY_SKIN -          0.4  0    -0.325 0.95  -0.5
bob  0.325  0.95  -0.5  0.1  0.35 0.1  PACHY_SKIN -          0.4  1.5  0.325  0.95  -0.5
sway 0      0.95  0.95  0.5  0.45 0.9  PACHY_SKIN -          0.1  0    0      1     0.7
sway 0      0.9   1.75  0.3  0.3  0.8  PACHY_SKIN -          0.1  0    0      1     0.7
leg  -0.28  0.45  0.15  0.3  0.9  0.4  PACHY_SKIN -          0.6  0    -0.28  0.9   0.15
leg  0.28   0.45  0.15  0.3  0.9  0.4  PACHY_SKIN -          0.6  3.14 0.28   0.9   0.15
leg  -0.28  0.07  -0.05 0.32 0.14 0.6  PACHY_SKIN -          0.6  0    -0.28  0.9   0.15
leg  0.28   0.07  -0.05 0.32 0.14 0.6  PACHY_SKIN -          0.6  3.14 0.28   0.9   0.15
@GALLI
n    0      1.05 0.1    0.45 0.55 1.1  GALLI_SKIN -
bob  0      1.5  -0.5   0.2  0.8  0.2  GALLI_SKIN -          0.1  0    0      1.25 -0.4
bob  0      1.95 -0.7   0.22 0.22 0.45 GALLI_SKIN GALLI_FACE 0.1  0    0      1.25 -0.4
bob  0      1.88 -0.975 0.16 0.12 0.2  GALLI_SKIN -          0.1  0    0      1.25 -0.375
bob  -0.218 1.1  -0.45  0.07 0.07 0.4  GALLI_SKIN -          0.5  0    -0.218 1.1  -0.45
bob  0.218  1.1  -0.45  0.07 0.07 0.4  GALLI_SKIN -          0.5  1.5  0.218  1.1  -0.45
sway 0      1.05 0.95   0.18 0.2  1    GALLI_SKIN -          0.15 0    0      1.05 0.6
sway 0      1    1.8    0.12 0.12 0.8  GALLI_SKIN -          0.15 0    0      1.05 0.6
leg  -0.2   0.55 0.15   0.14 1.1  0.2  GALLI_SKIN -          0.9  0    -0.2   1.1  0.15
leg  0.2    0.55 0.15   0.14 1.1  0.2  GALLI_SKIN -          0.9  3.14 0.2    1.1  0.15
leg  -0.2   0.06 -0.1   0.18 0.12 0.45 GALLI_SKIN -          0.9  0    -0.2   1.1  0.15
leg  0.2    0.06 -0.1   0.18 0.12 0.45 GALLI_SKIN -          0.9  3.14 0.2    1.1  0.15
@PLAYER
n   0      1.02 0     0.46 0.68 0.24 PLAYER_TORSO_SIDE PLAYER_TORSO_FRONT
n   0      0.72 0     0.5  0.12 0.28 PLAYER_BELT       PLAYER_BELT
n   -0.1   1.06 0     0.07 0.52 0.27 PLAYER_STRAP      PLAYER_STRAP
n   0.1    1.06 0     0.07 0.52 0.27 PLAYER_STRAP      PLAYER_STRAP
n   0      1.08 0.17  0.4  0.44 0.2  PLAYER_BACKPACK   PLAYER_BACKPACK
n   0      1.55 0     0.46 0.5  0.46 PLAYER_HAIR       PLAYER_FACE
n   0      1.78 0     0.62 0.05 0.62 PLAYER_HAT        PLAYER_HAT
n   0      1.83 0     0.4  0.16 0.4  PLAYER_HAT_BAND   PLAYER_HAT_BAND
leg -0.115 0.37 0     0.23 0.74 0.24 PLAYER_PANTS      -                  0.6  0    -0.115 0.7  0
leg -0.115 0.09 -0.02 0.25 0.18 0.3  PLAYER_BOOTS      -                  0.6  0    -0.115 0.7  0
leg 0.115  0.37 0     0.23 0.74 0.24 PLAYER_PANTS      -                  0.6  3.14 0.115  0.7  0
leg 0.115  0.09 -0.02 0.25 0.18 0.3  PLAYER_BOOTS      -                  0.6  3.14 0.115  0.7  0
leg -0.28  1.05 0     0.2  0.66 0.22 PLAYER_SLEEVE     -                  0.55 3.14 -0.28  1.34 0
leg -0.28  0.7  0     0.21 0.14 0.23 PLAYER_HAND       -                  0.55 3.14 -0.28  1.34 0
leg 0.28   1.05 0     0.2  0.66 0.22 PLAYER_SLEEVE     -                  0.55 0    0.28   1.34 0
leg 0.28   0.7  0     0.21 0.14 0.23 PLAYER_HAND       -                  0.55 0    0.28   1.34 0
"""

    private const val TYPES = """
# key name w h hp walk run mode dmg reach cd aggro step hop weight group max habitat voice
PIG خنزير 0.85 0.9 8 1.1 3.2 0 0 0 0 0 1 0 10 3 8 3 0
COW بقرة 0.95 1.5 12 1.0 3.0 0 0 0 0 0 1 0 9 3 7 3 1
SHEEP خروف 0.95 1.35 8 1.1 3.4 0 0 0 0 0 1 0 9 4 8 67 2
CHICKEN دجاجة 0.5 0.7 4 1.0 3.0 1 0 0 0 9 1 8 8 3 8 3 3
RABBIT أرنب 0.5 0.5 3 1.6 5.0 1 0 0 0 11 1 8 8 2 8 27 4
DEER غزال 0.8 1.9 10 1.6 6.0 1 0 0 0 16 1 8 6 3 5 19 5
HORSE حصان 1.0 1.9 16 1.5 6.5 0 0 0 0 0 1 8 4 2 4 1 6
WOLF ذئب 0.8 0.95 10 1.7 5.4 2 2.5 1.4 1.0 0 1 8 4 3 5 18 7
COMPY كومبسوغناثوس 0.5 0.8 5 1.3 5.8 1 0 0 0 12 1 8 7 4 8 15 8
RAPTOR فيلوسيرابتور 0.9 1.5 14 1.8 6.4 3 3 1.5 1.1 22 1 8 5 3 6 14 9
TREX تيرانوصور 2.2 3.6 60 1.5 4.4 3 7 2.8 1.8 26 1 0 2 1 2 13 10
TRIC ترايسيراتوبس 2.0 2.0 50 1.0 4.8 2 5 2.2 1.6 0 1 0 4 3 4 7 11
BRACH براكيوصور 2.6 7.2 120 0.9 0.9 4 0 0 0 0 2 0 2 2 3 37 12
STEGO ستيغوصور 2.1 2.2 45 0.9 4.2 2 5 2.0 1.4 0 1 0 3 2 3 37 13
PTERO بتيروصور 1.0 0.8 12 3.2 6.5 5 2 1.4 1.4 24 1 0 3 2 3 77 14
ALLO ألوصور 1.5 2.9 45 1.6 5.0 3 5 2.4 1.5 24 1 0 2 1 2 3 10
CARNO كارنوتور 1.4 2.5 38 1.7 5.8 3 4.5 2.2 1.3 22 1 0 2 1 2 9 9
SPINO سبينوصور 1.7 3.1 55 1.4 4.2 3 6 2.8 1.7 24 1 0 1 1 1 36 10
ANKYLO أنكيلوصور 1.7 1.5 55 0.9 3.2 2 5 2.4 1.8 0 1 0 3 2 3 41 13
PARA باراصوروفوس 1.1 3.0 24 1.3 6.0 1 0 0 0 18 1 0 4 4 8 7 11
DILO ديلوفوصور 0.9 2.1 14 1.8 6.2 3 3 1.6 1.1 18 1 8 4 2 4 6 9
PACHY باخيسيفالوصور 0.9 1.9 20 1.4 5.0 2 3 1.5 1.4 0 1 8 4 3 6 65 11
GALLI غاليميموس 0.9 2.1 10 2.0 7.5 1 0 0 0 20 1 8 6 5 10 9 8
"""

    private val models = HashMap<String, ArrayList<Part>>()
    val types: Array<EType>

    init {
        parseModels()
        types = parseTypes()
    }

    private fun parseModels() {
        val ws = Regex("\\s+")
        var cur: ArrayList<Part>? = null
        for (raw in MODELS.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("@")) {
                val l = ArrayList<Part>()
                models[line.substring(1).trim()] = l
                cur = l
                continue
            }
            val list = cur ?: continue
            try {
                val t = line.split(ws)
                val n = t.size
                val kind = when (t[0]) {
                    "leg" -> Part.LEG
                    "sway" -> Part.SWAY
                    "bob" -> Part.BOB
                    "flap" -> Part.FLAP
                    "jaw" -> Part.JAW
                    else -> Part.NONE
                }
                val cx = t[1].toFloat()
                val cy = t[2].toFloat()
                val cz = t[3].toFloat()
                val sx = t[4].toFloat()
                val sy = t[5].toFloat()
                val sz = t[6].toFloat()
                val tile = Tiles.id(t[7])
                val front = if (t[8] == "-") tile else Tiles.id(t[8])
                val amp = if (n >= 11) t[9].toFloat() else 0f
                val ph = if (n >= 11) t[10].toFloat() else 0f
                var pvx = cx
                var pvy = if (kind == Part.LEG) cy + sy * 0.5f else cy
                var pvz = cz
                if (n >= 14) {
                    pvx = t[11].toFloat()
                    pvy = t[12].toFloat()
                    pvz = t[13].toFloat()
                }
                list.add(Part(kind, cx, cy, cz, sx * 0.5f, sy * 0.5f, sz * 0.5f, front, tile, amp, ph, pvx, pvy, pvz))
            } catch (e: Exception) {
                android.util.Log.e("BlockWorld", "bad model line: " + line)
            }
        }
    }

    private fun parseTypes(): Array<EType> {
        val ws = Regex("\\s+")
        val out = ArrayList<EType>()
        for (raw in TYPES.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            try {
                val t = line.split(ws)
                val parts = models[t[0]] ?: continue
                out.add(
                    EType(
                        out.size, t[0], t[1].replace('_', ' '),
                        t[2].toFloat(), t[3].toFloat(), t[4].toFloat(), t[5].toFloat(), t[6].toFloat(),
                        t[7].toInt(), t[8].toFloat(), t[9].toFloat(), t[10].toFloat(), t[11].toFloat(),
                        t[12].toInt(), t[13].toFloat(), t[14].toInt(), t[15].toInt(), t[16].toInt(),
                        t[17].toInt(), t[18].toInt(), parts.toTypedArray()
                    )
                )
            } catch (e: Exception) {
                android.util.Log.e("BlockWorld", "bad creature line: " + line)
            }
        }
        return out.toTypedArray()
    }
}

/** Spawns, moves, draws and fights the creatures (animals and dinosaurs). Render thread only. */
class Creatures(private val world: World, private val sfx: Sfx) {
    val list = ArrayList<Entity>()
    /** The visible creatures that are drawn with a skinned mesh (filled by build()). */
    val skinned = ArrayList<Entity>()
    @Volatile var enabled = true
    /** 0 peaceful, 1 normal, 2 hard. */
    @Volatile var difficulty = 1
    @Volatile var count = 0
    /** Distance of the last pick() hit. */
    var pickT = 0.0

    private val rnd = Random()
    private var spawnT = 1f
    private val slabTmp = DoubleArray(2)
    private val cornerBuf = IntArray(24)

    companion object {
        const val MODE_PASSIVE = 0
        const val MODE_SKITTISH = 1
        const val MODE_NEUTRAL = 2
        const val MODE_HOSTILE = 3
        const val MODE_GIANT = 4
        const val MODE_FLYER = 5

        const val H_PLAINS = 1
        const val H_FOREST = 2
        const val H_JUNGLE = 4
        const val H_DESERT = 8
        const val H_SNOW = 16
        const val H_SWAMP = 32
        const val H_ROCK = 64

        private const val MAX_TOTAL = 34
        private const val UVS = 65535f / Atlas.SIZE
        private const val EPS = 0.04f
        private const val PI_F = 3.1415927f
        private const val TWO_PI_F = 6.2831853f
        private val SHADE = intArrayOf(255, 128, 204, 204, 166, 166)
        private val TRI = intArrayOf(0, 1, 2, 0, 2, 3)
    }

    fun clear() {
        list.clear()
        count = 0
    }

    // ---------- spawning ----------

    private fun habitat(b: Int, temp: Float, hum: Float): Int {
        if (b == Blk.SAND || b == Blk.REDSAND || b == Blk.SANDSTONE || (b >= Blk.TERRA_RED && b <= Blk.TERRA_BROWN)) return H_DESERT
        if (b == Blk.SNOW || b == Blk.SNOWGRASS) return H_SNOW
        if (b == Blk.MUD) return H_SWAMP
        if (b == Blk.STONE || b == Blk.BASALT || b == Blk.OBSIDIAN || b == Blk.GRAVEL) return H_ROCK
        if (b == Blk.GRASS) {
            if (temp > 0.56f && hum > 0.56f) return H_JUNGLE
            if (hum > 0.5f) return H_FOREST
            return H_PLAINS
        }
        return 0
    }

    private fun trySpawn(p: Player) {
        if (list.size >= MAX_TOTAL) return
        val types = CreatureData.types
        if (types.isEmpty()) return
        val ang = rnd.nextDouble() * 6.283185307
        val dist = 24.0 + rnd.nextDouble() * 44.0
        val sx = floorI(p.x + Math.cos(ang) * dist)
        val sz = floorI(p.z + Math.sin(ang) * dist)
        val ch = world.chunks[World.key(Math.floorDiv(sx, CS), Math.floorDiv(sz, CS))] ?: return
        if (!ch.meshed) return
        val gy = surfaceY(sx, sz)
        if (gy < SEA) return
        val hab = habitat(world.get(sx, gy, sz), world.temperature(sx, sz), world.humidity(sx, sz))
        if (hab == 0) return

        val counts = IntArray(types.size)
        for (e in list) counts[e.type.id]++
        var total = 0
        for (t in types) {
            if (allowed(t, hab, counts)) total += t.weight
        }
        if (total <= 0) return
        var r = rnd.nextInt(total)
        var chosen: EType? = null
        for (t in types) {
            if (!allowed(t, hab, counts)) continue
            r -= t.weight
            if (r < 0) {
                chosen = t
                break
            }
        }
        val t = chosen ?: return
        val n = 1 + rnd.nextInt(t.group)
        for (k in 0 until n) {
            if (list.size >= MAX_TOTAL || counts[t.id] + k >= t.maxCount) break
            val x = sx + (if (k == 0) 0 else rnd.nextInt(5) - 2)
            val z = sz + (if (k == 0) 0 else rnd.nextInt(5) - 2)
            val g = surfaceY(x, z)
            if (g < SEA) continue
            val e = Entity(t, x + 0.5, g + 1.0, z + 0.5)
            e.yaw = rnd.nextFloat() * TWO_PI_F
            e.targetYaw = e.yaw
            e.scale = 0.92f + rnd.nextFloat() * 0.16f
            e.tint = 112 + rnd.nextInt(32)
            e.voiceT = 3f + rnd.nextFloat() * 12f
            e.stateT = rnd.nextFloat() * 3f
            if (t.mode == MODE_FLYER) {
                e.hover = rnd.nextFloat() * 5f
                e.cruiseY = g + 12.0 + e.hover
                e.y = e.cruiseY
            }
            list.add(e)
        }
    }

    /** Height of the highest block of a column that is not air or a plant (trees and water count). -1 if none. */
    private fun topY(x: Int, z: Int): Int {
        for (y in CH - 2 downTo 1) {
            val b = world.get(x, y, z)
            if (b != Blk.AIR && !Blk.cross(b)) return y
        }
        return -1
    }

    /** Height of the ground a creature can stand on at the real surface of a column. -1 when that is a tree, water or lava. */
    private fun surfaceY(x: Int, z: Int): Int {
        val y = topY(x, z)
        if (y < 1) return -1
        if (!Blk.ground(world.get(x, y, z))) return -1
        if (Blk.solid(world.get(x, y + 1, z)) || Blk.solid(world.get(x, y + 2, z))) return -1
        return y
    }

    private fun allowed(t: EType, hab: Int, counts: IntArray): Boolean {
        if ((t.habitat and hab) == 0) return false
        if (counts[t.id] >= t.maxCount) return false
        if (difficulty == 0 && (t.mode == MODE_HOSTILE || t.mode == MODE_FLYER)) return false
        return true
    }

    // ---------- update ----------

    /** safe: the player cannot be hurt (creative mode or dead). */
    fun update(dt: Float, p: Player, safe: Boolean, host: CreatureHost) {
        if (!enabled) {
            if (list.isNotEmpty()) list.clear()
            count = 0
            return
        }
        spawnT -= dt
        if (spawnT <= 0f) {
            spawnT = if (list.size < 16) 0.4f else 1.5f
            trySpawn(p)
        }
        var i = 0
        while (i < list.size) {
            val e = list[i]
            val dx = e.x - p.x
            val dz = e.z - p.z
            val d2 = dx * dx + dz * dz
            if (d2 > 110.0 * 110.0 || e.y < -10.0 || e.dead) {
                list.removeAt(i)
                continue
            }
            if (chunkReady(e)) update1(e, dt, p, safe, host, d2)
            i++
        }
        separate()
        count = list.size
    }

    private fun chunkReady(e: Entity): Boolean =
        world.chunks.containsKey(World.key(Math.floorDiv(floorI(e.x), CS), Math.floorDiv(floorI(e.z), CS)))

    private fun update1(e: Entity, dt: Float, p: Player, safe: Boolean, host: CreatureHost, d2: Double) {
        val t = e.type
        e.life += dt
        if (e.hurt > 0f) e.hurt -= dt
        if (e.anger > 0f) e.anger -= dt
        if (e.flee > 0f) e.flee -= dt
        if (e.atkCd > 0f) e.atkCd -= dt
        if (e.atkT >= 0f) {
            e.atkT += dt
            val sk = SkinModels.get(t.key)
            if (sk == null || e.atkT > sk.atkTime) e.atkT = -1f
        }
        if (e.jaw > 0f) e.jaw = Math.max(0f, e.jaw - dt * 2.5f)
        e.stateT -= dt
        e.voiceT -= dt

        val dxp = p.x - e.x
        val dzp = p.z - e.z
        val dist = Math.sqrt(d2)
        val calm = safe || difficulty == 0

        if (e.voiceT <= 0f) {
            e.voiceT = 7f + rnd.nextFloat() * 14f
            val range = if (t.w > 1.5f) 70.0 else 26.0
            if (dist < range) sfx.playVoice(t.voice, (1.0 - dist / range).toFloat())
        }

        if (t.mode == MODE_FLYER) {
            flyer(e, dt, p, calm, host, dist, dxp, dzp)
        } else {
            walker(e, dt, p, calm, host, dist, dxp, dzp)
        }

        if (e.hp <= 0f && !e.dead) {
            e.dead = true
            host.burst(e.x.toFloat(), (e.y + t.h * 0.5).toFloat(), e.z.toFloat(), t.skinTile, 14)
        }
    }

    private fun walker(
        e: Entity, dt: Float, p: Player, calm: Boolean, host: CreatureHost,
        dist: Double, dxp: Double, dzp: Double
    ) {
        val t = e.type
        val dirToPlayer = Math.atan2(dxp, -dzp).toFloat()
        val aggro = t.aggro * (if (difficulty == 2) 1.3f else 1f)
        var chase = false
        var fleeing = false
        when (t.mode) {
            MODE_PASSIVE -> if (e.flee > 0f) fleeing = true
            MODE_SKITTISH -> if (e.flee > 0f || dist < aggro) fleeing = true
            MODE_NEUTRAL -> if (e.anger > 0f && !calm) chase = true
            MODE_HOSTILE -> if (!calm && (dist < aggro || (e.anger > 0f && dist < aggro * 2f))) chase = true
        }

        var heading = e.targetYaw
        var speed = 0f
        if (chase) {
            heading = dirToPlayer
            speed = t.run
        } else if (fleeing) {
            heading = dirToPlayer + PI_F
            speed = t.run
        } else {
            if (e.stateT <= 0f) {
                if (rnd.nextFloat() < 0.35f) {
                    e.walkNow = false
                    e.stateT = 1.5f + rnd.nextFloat() * 3.5f
                } else {
                    e.walkNow = true
                    e.targetYaw = rnd.nextFloat() * TWO_PI_F
                    e.stateT = 2f + rnd.nextFloat() * 4f
                }
            }
            heading = e.targetYaw
            speed = if (e.walkNow) t.walk else 0f
        }

        // turn towards the heading
        var dyaw = heading - e.yaw
        while (dyaw > PI_F) dyaw -= TWO_PI_F
        while (dyaw < -PI_F) dyaw += TWO_PI_F
        val maxTurn = (if (chase || fleeing) 6f else 3f) * dt
        e.yaw += if (dyaw > maxTurn) maxTurn else if (dyaw < -maxTurn) -maxTurn else dyaw
        if (Math.abs(dyaw) > 1.2f) speed *= 0.3f

        // do not walk off cliffs or into water or lava while wandering
        if (speed > 0f && !chase && !fleeing) {
            val ahead = t.w * 0.5 + 0.8
            val ax = e.x + Math.sin(e.yaw.toDouble()) * ahead
            val az = e.z - Math.cos(e.yaw.toDouble()) * ahead
            if (!safeStep(ax, e.y, az)) {
                e.targetYaw = e.yaw + 2.0f + rnd.nextFloat() * 2.2f
                e.stateT = 1.0f
                speed = 0f
            }
        }

        // bite
        if (chase) {
            val rng = t.reach + t.w * 0.5f + 0.3f
            if (dist <= rng.toDouble()) {
                speed = 0f
                if (e.atkCd <= 0f && p.y < e.y + t.h && p.y + 1.8 > e.y) {
                    e.atkCd = t.cooldown
                    e.jaw = 1f
                    e.atkT = 0f
                    host.hurtPlayer(t.dmg, e.x, e.z)
                    sfx.playVoice(t.voice, 0.8f)
                }
            }
        }

        if (e.inWater) speed *= 0.5f
        val ys = e.yaw.toDouble()
        val acc = Math.min(1.0, 8.0 * dt)
        e.vx += (Math.sin(ys) * speed - e.vx) * acc
        e.vz += (-Math.cos(ys) * speed - e.vz) * acc
        physics(e, dt, speed > 0f, chase || fleeing)

        // animation state
        val hs = Math.sqrt(e.vx * e.vx + e.vz * e.vz).toFloat()
        val sk = SkinModels.get(t.key)
        if (sk != null) {
            // one gait cycle (2 pi) covers exactly one stride of the model, so the feet do not slide
            e.walk += hs * dt * TWO_PI_F / (sk.stride * sk.scale * e.scale)
            if (e.walk > TWO_PI_F * 1000f) e.walk -= TWO_PI_F * 1000f
        } else {
            e.walk += hs * dt * 7f / (0.6f + t.h * 0.5f)
        }
        val tm = Math.min(1f, hs / Math.max(0.5f, t.walk))
        e.move += (tm - e.move) * Math.min(1f, 8f * dt)
        e.flap = if (e.onGround) 0.12f else 1f
    }

    private fun flyer(
        e: Entity, dt: Float, p: Player, calm: Boolean, host: CreatureHost,
        dist: Double, dxp: Double, dzp: Double
    ) {
        val t = e.type
        val sdt = dt.toDouble()
        if (e.retreat > 0f) e.retreat -= dt
        val dyp = p.y + 1.2 - e.y
        val attack = !calm && e.retreat <= 0f && dist < t.aggro * (if (difficulty == 2) 1.3f else 1f)
        var tx = e.x
        var tz = e.z
        var ty = e.cruiseY
        var speed = t.walk
        if (attack) {
            tx = p.x
            tz = p.z
            ty = p.y + 1.2
            speed = t.run
        } else if (e.retreat > 0f) {
            tx = e.x - dxp * 4.0
            tz = e.z - dzp * 4.0
            ty = e.cruiseY + 6.0
            speed = t.run
        } else {
            if (e.stateT <= 0f) {
                e.stateT = 2f + rnd.nextFloat() * 4f
                e.targetYaw = e.yaw + (rnd.nextFloat() - 0.5f) * 2.4f
            }
            tx = e.x + Math.sin(e.targetYaw.toDouble()) * 10.0
            tz = e.z - Math.cos(e.targetYaw.toDouble()) * 10.0
        }

        // keep a safe height above the ground
        e.checkT -= dt
        if (e.checkT <= 0f) {
            e.checkT = 1.5f
            val g = topY(floorI(e.x), floorI(e.z))
            if (g >= 0) e.cruiseY = Math.min(g + 12.0 + e.hover, CH - 3.0)
        }

        val want = Math.atan2(tx - e.x, -(tz - e.z)).toFloat()
        var dyaw = want - e.yaw
        while (dyaw > PI_F) dyaw -= TWO_PI_F
        while (dyaw < -PI_F) dyaw += TWO_PI_F
        val maxTurn = 3.5f * dt
        e.yaw += if (dyaw > maxTurn) maxTurn else if (dyaw < -maxTurn) -maxTurn else dyaw

        val ys = e.yaw.toDouble()
        val acc = Math.min(1.0, 4.0 * sdt)
        e.vx += (Math.sin(ys) * speed - e.vx) * acc
        e.vz += (-Math.cos(ys) * speed - e.vz) * acc
        var vyT = (ty - e.y) * 1.5
        if (vyT > 4.0) vyT = 4.0
        if (vyT < -4.0) vyT = -4.0
        e.vy += (vyT - e.vy) * Math.min(1.0, 3.0 * sdt)

        val hw = t.w * 0.5
        val h = t.h.toDouble()
        val nx = e.x + e.vx * sdt
        if (!hits(nx, e.y, e.z, hw, h)) {
            e.x = nx
        } else {
            e.vx = 0.0
            e.cruiseY += 3.0
            e.targetYaw = e.yaw + 1.8f
            e.stateT = 2f
        }
        val nz = e.z + e.vz * sdt
        if (!hits(e.x, e.y, nz, hw, h)) {
            e.z = nz
        } else {
            e.vz = 0.0
            e.cruiseY += 3.0
            e.targetYaw = e.yaw + 1.8f
            e.stateT = 2f
        }
        if (e.cruiseY > CH - 3.0) e.cruiseY = CH - 3.0
        val ny = e.y + e.vy * sdt
        if (!hits(e.x, ny, e.z, hw, h)) e.y = ny else e.vy = 0.0

        e.move = 0.6f
        e.flap = 1f
        e.onGround = false

        // a swoop that reaches the player bites and then flies away
        if (attack && e.atkCd <= 0f) {
            val d3 = Math.sqrt(dxp * dxp + dyp * dyp + dzp * dzp)
            if (d3 < t.reach + 0.6) {
                e.atkCd = t.cooldown
                e.jaw = 1f
                e.retreat = 3.5f
                host.hurtPlayer(t.dmg, e.x, e.z)
                sfx.playVoice(t.voice, 0.8f)
            }
        }
    }

    /** True when there is something to stand on within 3 blocks below (y) and no water or lava on the way. */
    private fun safeStep(x: Double, y: Double, z: Double): Boolean {
        val bx = floorI(x)
        val bz = floorI(z)
        val fy = floorI(y)
        for (k in 0..3) {
            val b = world.get(bx, fy - k, bz)
            if (b == Blk.LAVA || b == Blk.WATER) return false
            if (Blk.solid(b)) return true
        }
        return false
    }

    private fun hits(x: Double, y: Double, z: Double, hw: Double, h: Double): Boolean {
        val x0 = floorI(x - hw)
        val x1 = floorI(x + hw)
        val y0 = floorI(y)
        val y1 = floorI(y + h - 0.01)
        val z0 = floorI(z - hw)
        val z1 = floorI(z + hw)
        for (bx in x0..x1) {
            for (by in y0..y1) {
                for (bz in z0..z1) {
                    if (Blk.solid(world.get(bx, by, bz))) return true
                }
            }
        }
        return false
    }

    private fun tryStep(e: Entity, nx: Double, nz: Double, hw: Double, h: Double): Boolean {
        if (!e.onGround) return false
        val maxS = e.type.step
        for (s in 1..maxS) {
            val up = s.toDouble()
            if (!hits(nx, e.y + up, nz, hw, h) && !hits(e.x, e.y + up, e.z, hw, h)) {
                e.x = nx
                e.z = nz
                e.y += up
                return true
            }
        }
        return false
    }

    private fun physics(e: Entity, dt: Float, wantMove: Boolean, hurry: Boolean) {
        val t = e.type
        val hw = t.w * 0.5
        val h = t.h.toDouble()
        val sdt = dt.toDouble()
        val fx = floorI(e.x)
        val fz = floorI(e.z)
        e.inWater = world.get(fx, floorI(e.y + 0.3), fz) == Blk.WATER
        if (world.get(fx, floorI(e.y + 0.3), fz) == Blk.LAVA) {
            e.hp -= 4f * dt
            e.hurt = 0.2f
        }
        // pushed into a block (one was placed on it): rise out of it
        if (hits(e.x, e.y, e.z, hw, h)) e.y += 4.0 * sdt

        var blocked = false
        val nx = e.x + e.vx * sdt
        if (!hits(nx, e.y, e.z, hw, h)) {
            e.x = nx
        } else if (!tryStep(e, nx, e.z, hw, h)) {
            e.vx = 0.0
            blocked = true
        }
        val nz = e.z + e.vz * sdt
        if (!hits(e.x, e.y, nz, hw, h)) {
            e.z = nz
        } else if (!tryStep(e, e.x, nz, hw, h)) {
            e.vz = 0.0
            blocked = true
        }
        if (blocked && wantMove && e.onGround) {
            if (t.hop > 0f) {
                e.vy = t.hop.toDouble()
                e.onGround = false
            } else if (!hurry) {
                e.targetYaw = e.yaw + 1.6f + rnd.nextFloat() * 1.6f
                e.stateT = 1.5f
            }
        }

        if (e.inWater) {
            e.vy += 14.0 * sdt
            if (e.vy > 2.0) e.vy = 2.0
        } else {
            if (wantMove && e.onGround && t.key == "RABBIT") e.vy = 5.5
            e.vy -= 26.0 * sdt
            if (e.vy < -35.0) e.vy = -35.0
        }
        val ny = e.y + e.vy * sdt
        if (!hits(e.x, ny, e.z, hw, h)) {
            e.y = ny
            e.onGround = false
        } else {
            if (e.vy < 0.0) e.onGround = true
            e.vy = 0.0
        }
    }

    private fun separate() {
        val n = list.size
        for (i in 0 until n) {
            val a = list[i]
            if (a.type.mode == MODE_FLYER) continue
            for (j in i + 1 until n) {
                val b = list[j]
                if (b.type.mode == MODE_FLYER) continue
                val dx = b.x - a.x
                val dz = b.z - a.z
                val r = (a.type.w + b.type.w) * 0.45
                val d2 = dx * dx + dz * dz
                if (d2 < r * r && d2 > 0.0001) {
                    val d = Math.sqrt(d2)
                    val k = (r - d) * 6.0
                    val ux = dx / d
                    val uz = dz / d
                    val wa = a.type.w / (a.type.w + b.type.w)
                    val wb = 1.0 - wa
                    a.vx -= ux * k * wb
                    a.vz -= uz * k * wb
                    b.vx += ux * k * wa
                    b.vz += uz * k * wa
                }
            }
        }
    }

    // ---------- fighting ----------

    private fun slab(o: Double, d: Double, lo: Double, hi: Double, r: DoubleArray): Boolean {
        if (Math.abs(d) < 1e-9) return o >= lo && o <= hi
        var t1 = (lo - o) / d
        var t2 = (hi - o) / d
        if (t1 > t2) {
            val tmp = t1
            t1 = t2
            t2 = tmp
        }
        if (t1 > r[0]) r[0] = t1
        if (t2 < r[1]) r[1] = t2
        return r[0] <= r[1]
    }

    /** The nearest creature on the line of sight (origin o, direction d) within maxD blocks. Its distance is left in pickT. */
    fun pick(ox: Double, oy: Double, oz: Double, dx: Double, dy: Double, dz: Double, maxD: Double): Entity? {
        var best: Entity? = null
        var bt = maxD
        for (e in list) {
            if (e.dead) continue
            val hw = e.type.w * 0.5 + 0.1
            val r = slabTmp
            r[0] = 0.0
            r[1] = bt
            if (!slab(ox, dx, e.x - hw, e.x + hw, r)) continue
            if (!slab(oy, dy, e.y - 0.05, e.y + e.type.h, r)) continue
            if (!slab(oz, dz, e.z - hw, e.z + hw, r)) continue
            bt = r[0]
            best = e
        }
        pickT = bt
        return best
    }

    /** The player hits a creature. */
    fun hit(e: Entity, dmg: Float, fromX: Double, fromZ: Double, host: CreatureHost) {
        if (e.dead) return
        val t = e.type
        e.hp -= dmg
        e.hurt = 0.4f
        val dx = e.x - fromX
        val dz = e.z - fromZ
        val l = Math.sqrt(dx * dx + dz * dz)
        if (l > 0.01) {
            val kb = 7.0 / (1.0 + t.w * t.h * 0.6)
            e.vx += dx / l * kb
            e.vz += dz / l * kb
        }
        if (e.onGround && t.w * t.h < 4f) {
            e.vy = 4.0
            e.onGround = false
        }
        when (t.mode) {
            MODE_PASSIVE -> e.flee = 5f
            MODE_SKITTISH -> e.flee = 5f
            MODE_NEUTRAL -> {
                e.anger = 10f
                alertPack(e)
            }
            MODE_HOSTILE -> {
                e.anger = 10f
                alertPack(e)
            }
            MODE_FLYER -> e.retreat = 2f
        }
        if (rnd.nextFloat() < 0.6f) sfx.playVoice(t.voice, 0.7f)
        if (e.hp <= 0f) {
            e.dead = true
            host.burst(e.x.toFloat(), (e.y + t.h * 0.5).toFloat(), e.z.toFloat(), t.skinTile, 18)
            host.creatureKilled(e)
        } else {
            host.burst(e.x.toFloat(), (e.y + t.h * 0.5).toFloat(), e.z.toFloat(), t.skinTile, 5)
        }
    }

    private fun alertPack(e: Entity) {
        for (o in list) {
            if (o === e || o.dead || o.type !== e.type) continue
            val dx = o.x - e.x
            val dz = o.z - e.z
            if (dx * dx + dz * dz < 400.0) o.anger = 10f
        }
    }

    // ---------- drawing ----------

    private fun angle(p: Part, e: Entity): Float {
        return when (p.kind) {
            Part.LEG -> p.amp * sinF(e.walk + p.phase) * e.move
            Part.SWAY -> p.amp * sinF(e.life * 2.4f + p.phase) * (0.35f + 0.65f * e.move)
            Part.BOB -> p.amp * sinF(e.life * 1.8f + p.phase)
            Part.FLAP -> p.amp * sinF(e.life * 9f + p.phase) * e.flap
            Part.JAW -> p.amp * e.jaw
            else -> 0f
        }
    }

    /**
     * Writes the boxes of every visible creature into buf. Positions are in 1/256 block, relative to (ox, 0, oz),
     * so the world shader must be drawn with a scale of 1/256 for this buffer.
     */
    fun build(buf: VertexBuf, ox: Int, oz: Int, frustum: Frustum, camX: Float, camZ: Float, maxDist: Float) {
        buf.clear()
        skinned.clear()
        val md2 = maxDist * maxDist
        for (e in list) {
            if (e.dead) continue
            val dx = (e.x - camX).toFloat()
            val dz = (e.z - camZ).toFloat()
            if (dx * dx + dz * dz > md2) continue
            val t = e.type
            val r = (if (t.w > t.h) t.w else t.h) * 0.8f + 2.0f
            val ex = e.x.toFloat()
            val ey = e.y.toFloat()
            val ez = e.z.toFloat()
            if (!frustum.box(ex - r, ey - 0.5f, ez - r, ex + r, ey + t.h + 1f, ez + r)) continue
            if (SkinModels.get(t.key) != null) {
                e.lit = world.lightAt(floorI(e.x), floorI(e.y + t.h * 0.5), floorI(e.z))
                skinned.add(e)
                continue
            }
            emit(buf, e, ox, oz)
        }
    }

    private fun emit(buf: VertexBuf, e: Entity, ox: Int, oz: Int) {
        val t = e.type
        val l = world.lightAt(floorI(e.x), floorI(e.y + t.h * 0.5), floorI(e.z))
        val sky = (l shr 4) * 17
        val bl = (l and 15) * 17
        var tr = e.tint
        var tg = e.tint
        var tb = e.tint
        if (e.hurt > 0f) {
            tr = 255
            tg = 80
            tb = 80
        }
        val sc = e.scale
        val c = cosF(e.yaw)
        val s = sinF(e.yaw)
        val bx = e.x - ox
        val bz = e.z - oz
        val corner = cornerBuf
        for (p in t.parts) {
            val a = angle(p, e)
            val ca = cosF(a)
            val sa = sinF(a)
            for (k in 0 until 8) {
                var lx = p.cx + (if ((k and 1) != 0) p.hx else -p.hx)
                var ly = p.cy + (if ((k and 2) != 0) p.hy else -p.hy)
                var lz = p.cz + (if ((k and 4) != 0) p.hz else -p.hz)
                if (p.kind != Part.NONE) {
                    var rx = lx - p.pvx
                    var ry = ly - p.pvy
                    var rz = lz - p.pvz
                    when (p.kind) {
                        Part.LEG, Part.BOB, Part.JAW -> {
                            val ny = ry * ca - rz * sa
                            val nz = ry * sa + rz * ca
                            ry = ny
                            rz = nz
                        }
                        Part.SWAY -> {
                            val nx = rx * ca + rz * sa
                            val nz = -rx * sa + rz * ca
                            rx = nx
                            rz = nz
                        }
                        Part.FLAP -> {
                            val nx = rx * ca - ry * sa
                            val ny = rx * sa + ry * ca
                            rx = nx
                            ry = ny
                        }
                    }
                    lx = p.pvx + rx
                    ly = p.pvy + ry
                    lz = p.pvz + rz
                }
                lx *= sc
                ly *= sc
                lz *= sc
                val wx = bx + (lx * c - lz * s)
                val wz = bz + (lx * s + lz * c)
                var wy = e.y + ly
                if (p.kind == Part.LEG && wy < e.y) wy = e.y
                corner[k * 3] = Math.round(wx * 256.0).toInt()
                corner[k * 3 + 1] = Math.round(wy * 256.0).toInt()
                corner[k * 3 + 2] = Math.round(wz * 256.0).toInt()
            }
            for (f in 0 until 6) {
                val tile = if (f == 2) p.front else p.other
                val tx = (tile and Atlas.MASK) * Atlas.T
                val ty = (tile shr Atlas.SHIFT) * Atlas.T
                val cf = Mesher.CORNER[f]
                val uf = Mesher.CUV[f]
                for (j in 0 until 6) {
                    val k = TRI[j]
                    val ci = cf[k * 3] + cf[k * 3 + 1] * 2 + cf[k * 3 + 2] * 4
                    val u = ((tx + (if (uf[k * 2] == 1) Atlas.T - EPS else EPS)) * UVS + 0.5f).toInt()
                    val v = ((ty + (if (uf[k * 2 + 1] == 1) Atlas.T - EPS else EPS)) * UVS + 0.5f).toInt()
                    buf.vertex(
                        corner[ci * 3], corner[ci * 3 + 1], corner[ci * 3 + 2], u, v,
                        tr, tg, tb, 255, sky, bl, SHADE[f], 0
                    )
                }
            }
        }
    }
}
