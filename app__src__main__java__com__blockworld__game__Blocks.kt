package com.blockworld.game

/**
 * Block ids and their properties.
 * Faces: 0 top, 1 bottom, 2 north (-z), 3 south (+z), 4 west (-x), 5 east (+x).
 */
object Blk {
    const val AIR = 0
    const val GRASS = 1
    const val DIRT = 2
    const val STONE = 3
    const val SAND = 4
    const val WOOD = 5
    const val LEAVES = 6
    const val PLANKS = 7
    const val WATER = 8
    const val COBBLE = 9
    const val BRICKS = 10
    const val GLASS = 11
    const val SNOW = 12
    const val SNOWGRASS = 13
    const val ICE = 14
    const val GRAVEL = 15
    const val COAL = 16
    const val IRON = 17
    const val GOLD = 18
    const val DIAMOND = 19
    const val BEDROCK = 20
    const val SANDSTONE = 21
    const val CACTUS = 22
    const val GLOW = 23
    const val TALLGRASS = 24
    const val ROSE = 25
    const val DAISY = 26
    const val SPRUCE = 27
    const val REDSTONE = 28
    const val EMERALD = 29
    const val BASALT = 30
    const val OBSIDIAN = 31
    const val LAVA = 32
    const val MOSSCOBBLE = 33
    const val CLAY = 34
    const val REDSAND = 35
    const val TERRA_RED = 36
    const val TERRA_ORANGE = 37
    const val TERRA_YELLOW = 38
    const val TERRA_WHITE = 39
    const val TERRA_BROWN = 40
    const val JUNGLELOG = 41
    const val JUNGLELEAVES = 42
    const val FERN = 43
    const val STONEBRICKS = 44
    const val DARKPLANKS = 45
    const val FOSSIL = 46
    const val AMBER = 47
    const val MARBLE = 48
    const val SANDBRICK = 49
    const val MUD = 50
    const val WOOL_WHITE = 51
    const val WOOL_RED = 52
    const val WOOL_BLUE = 53
    const val WOOL_YELLOW = 54
    const val WOOL_GREEN = 55
    const val WOOL_BLACK = 56
    const val DRYGRASS = 57
    const val MUSHROOM = 58
    const val COUNT = 59

    private val SOLID = BooleanArray(64)
    private val OPAQUE = BooleanArray(64)
    private val CROSS = BooleanArray(64)
    private val OPACITY = IntArray(64)
    private val EMIT = IntArray(64)
    private val NAMES = Array(64) { "" }

    /** Blocks the player can pick in the inventory, in display order. */
    val PALETTE: IntArray = intArrayOf(
        GRASS, DIRT, STONE, COBBLE, SAND, GRAVEL, SANDSTONE, WOOD,
        PLANKS, LEAVES, SPRUCE, BRICKS, GLASS, SNOW, SNOWGRASS, ICE,
        COAL, IRON, GOLD, DIAMOND, REDSTONE, EMERALD, CACTUS, GLOW,
        TALLGRASS, ROSE, DAISY,
        BASALT, OBSIDIAN, MOSSCOBBLE, CLAY, REDSAND, MUD, STONEBRICKS, DARKPLANKS, MARBLE,
        SANDBRICK, TERRA_RED, TERRA_ORANGE, TERRA_YELLOW, TERRA_WHITE, TERRA_BROWN,
        JUNGLELOG, JUNGLELEAVES, FERN, DRYGRASS, MUSHROOM, FOSSIL, AMBER,
        WOOL_WHITE, WOOL_RED, WOOL_BLUE, WOOL_YELLOW, WOOL_GREEN, WOOL_BLACK
    )

    init {
        for (b in 1 until COUNT) {
            SOLID[b] = true
            OPAQUE[b] = true
            OPACITY[b] = 15
        }
        // water
        SOLID[WATER] = false
        OPAQUE[WATER] = false
        OPACITY[WATER] = 1
        // lava: shines, can be walked into, blocks the light of the sky
        SOLID[LAVA] = false
        OPAQUE[LAVA] = false
        OPACITY[LAVA] = 15
        // see-through cubes
        OPAQUE[GLASS] = false
        OPACITY[GLASS] = 0
        for (b in intArrayOf(LEAVES, SPRUCE, ICE, JUNGLELEAVES)) {
            OPAQUE[b] = false
            OPACITY[b] = 1
        }
        // plants (cross shaped, no collision)
        for (b in intArrayOf(TALLGRASS, ROSE, DAISY, FERN, DRYGRASS, MUSHROOM)) {
            SOLID[b] = false
            OPAQUE[b] = false
            CROSS[b] = true
            OPACITY[b] = 0
        }
        EMIT[GLOW] = 15
        EMIT[LAVA] = 15
        EMIT[AMBER] = 9

        NAMES[GRASS] = "عشب"
        NAMES[DIRT] = "تراب"
        NAMES[STONE] = "حجر"
        NAMES[SAND] = "رمل"
        NAMES[WOOD] = "جذع"
        NAMES[LEAVES] = "أوراق"
        NAMES[PLANKS] = "ألواح"
        NAMES[WATER] = "ماء"
        NAMES[COBBLE] = "حجر مرصوف"
        NAMES[BRICKS] = "طوب"
        NAMES[GLASS] = "زجاج"
        NAMES[SNOW] = "ثلج"
        NAMES[SNOWGRASS] = "عشب ثلجي"
        NAMES[ICE] = "جليد"
        NAMES[GRAVEL] = "حصى"
        NAMES[COAL] = "فحم"
        NAMES[IRON] = "حديد"
        NAMES[GOLD] = "ذهب"
        NAMES[DIAMOND] = "ألماس"
        NAMES[BEDROCK] = "صخر أساسي"
        NAMES[SANDSTONE] = "حجر رملي"
        NAMES[CACTUS] = "صبار"
        NAMES[GLOW] = "حجر مضيء"
        NAMES[TALLGRASS] = "عشب طويل"
        NAMES[ROSE] = "وردة"
        NAMES[DAISY] = "زهرة"
        NAMES[SPRUCE] = "أوراق التنوب"
        NAMES[REDSTONE] = "حجر أحمر"
        NAMES[EMERALD] = "زمرد"
        NAMES[BASALT] = "بازلت"
        NAMES[OBSIDIAN] = "سبج"
        NAMES[LAVA] = "حمم"
        NAMES[MOSSCOBBLE] = "حجر طحلبي"
        NAMES[CLAY] = "طين صلصال"
        NAMES[REDSAND] = "رمل أحمر"
        NAMES[TERRA_RED] = "فخار أحمر"
        NAMES[TERRA_ORANGE] = "فخار برتقالي"
        NAMES[TERRA_YELLOW] = "فخار أصفر"
        NAMES[TERRA_WHITE] = "فخار أبيض"
        NAMES[TERRA_BROWN] = "فخار بني"
        NAMES[JUNGLELOG] = "جذع الغابة"
        NAMES[JUNGLELEAVES] = "أوراق الغابة"
        NAMES[FERN] = "سرخس"
        NAMES[STONEBRICKS] = "طوب حجري"
        NAMES[DARKPLANKS] = "ألواح داكنة"
        NAMES[FOSSIL] = "حفرية"
        NAMES[AMBER] = "كهرمان"
        NAMES[MARBLE] = "رخام"
        NAMES[SANDBRICK] = "طوب رملي"
        NAMES[MUD] = "وحل"
        NAMES[WOOL_WHITE] = "صوف أبيض"
        NAMES[WOOL_RED] = "صوف أحمر"
        NAMES[WOOL_BLUE] = "صوف أزرق"
        NAMES[WOOL_YELLOW] = "صوف أصفر"
        NAMES[WOOL_GREEN] = "صوف أخضر"
        NAMES[WOOL_BLACK] = "صوف أسود"
        NAMES[DRYGRASS] = "عشب جاف"
        NAMES[MUSHROOM] = "فطر"
    }

    /** Collides with the player. */
    fun solid(b: Int): Boolean = SOLID[b]

    /** Hides the faces of its neighbours and blocks light completely. */
    fun opaque(b: Int): Boolean = OPAQUE[b]

    /** Drawn as two crossed quads (plants). */
    fun cross(b: Int): Boolean = CROSS[b]

    /** 0 = clear, 15 = fully blocks light. */
    fun opacity(b: Int): Int = OPACITY[b]

    /** Light level the block gives off. */
    fun emit(b: Int): Int = EMIT[b]

    fun name(b: Int): String = NAMES[b]

    /** The block can be aimed at (broken). */
    fun targetable(b: Int): Boolean = b != AIR && b != WATER && b != LAVA

    /** Solid ground the player can stand on (not trees). */
    fun ground(b: Int): Boolean =
        SOLID[b] && !isLeaf(b) && b != WOOD && b != JUNGLELOG && b != CACTUS

    fun isLeaf(b: Int): Boolean = b == LEAVES || b == SPRUCE || b == JUNGLELEAVES

    /** Texture tile (in the 16x16 atlas) of one face of a block. */
    fun tile(b: Int, face: Int): Int = when (b) {
        GRASS -> if (face == 0) 0 else if (face == 1) 2 else 1
        DIRT -> 2
        STONE -> 3
        SAND -> 4
        WOOD -> if (face <= 1) 6 else 5
        LEAVES -> 7
        PLANKS -> 8
        WATER -> 9
        COBBLE -> 10
        BRICKS -> 11
        GLASS -> 12
        SNOW -> 13
        SNOWGRASS -> if (face == 0) 13 else if (face == 1) 2 else 14
        ICE -> 15
        GRAVEL -> 16
        COAL -> 17
        IRON -> 18
        GOLD -> 19
        DIAMOND -> 20
        BEDROCK -> 21
        SANDSTONE -> if (face <= 1) 23 else 22
        CACTUS -> if (face <= 1) 25 else 24
        GLOW -> 26
        TALLGRASS -> 27
        ROSE -> 28
        DAISY -> 29
        SPRUCE -> 30
        REDSTONE -> 31
        EMERALD -> 32
        BASALT -> 33
        OBSIDIAN -> 34
        LAVA -> 35
        MOSSCOBBLE -> 36
        CLAY -> 37
        REDSAND -> 38
        TERRA_RED -> 39
        TERRA_ORANGE -> 40
        TERRA_YELLOW -> 41
        TERRA_WHITE -> 42
        TERRA_BROWN -> 43
        JUNGLELOG -> if (face <= 1) 45 else 44
        JUNGLELEAVES -> 46
        FERN -> 47
        STONEBRICKS -> 48
        DARKPLANKS -> 49
        FOSSIL -> 50
        AMBER -> 51
        MARBLE -> 52
        SANDBRICK -> 53
        MUD -> 54
        WOOL_WHITE -> 55
        WOOL_RED -> 56
        WOOL_BLUE -> 57
        WOOL_YELLOW -> 58
        WOOL_GREEN -> 59
        WOOL_BLACK -> 60
        DRYGRASS -> 61
        MUSHROOM -> 62
        else -> 3
    }
}
