package com.blockworld.game

fun smoothstep(a: Float, b: Float, v: Float): Float {
    val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

fun floorI(v: Double): Int {
    val i = v.toInt()
    return if (v < i.toDouble()) i - 1 else i
}

fun floorF(v: Float): Int {
    val i = v.toInt()
    return if (v < i.toFloat()) i - 1 else i
}

fun sinF(v: Float): Float = Math.sin(v.toDouble()).toFloat()

fun cosF(v: Float): Float = Math.cos(v.toDouble()).toFloat()
