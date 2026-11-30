package com.blockworld.game

/** Time of day: sun direction, sky colours and the light colour used by the world shader. */
class Sky {
    val sunDir = FloatArray(3)
    val horizon = FloatArray(3)
    val zenith = FloatArray(3)
    val skyLight = FloatArray(3)
    val cloud = FloatArray(3)
    var daylight = 1f
    var night = 0f

    private fun mix3(out: FloatArray, a: FloatArray, b: FloatArray, t: Float) {
        for (i in 0 until 3) out[i] = a[i] + (b[i] - a[i]) * t
    }

    private fun mixTo(out: FloatArray, c0: Float, c1: Float, c2: Float, t: Float) {
        out[0] += (c0 - out[0]) * t
        out[1] += (c1 - out[1]) * t
        out[2] += (c2 - out[2]) * t
    }

    private val dayH = floatArrayOf(0.72f, 0.85f, 0.98f)
    private val nightH = floatArrayOf(0.035f, 0.045f, 0.11f)
    private val dayZ = floatArrayOf(0.26f, 0.50f, 0.90f)
    private val nightZ = floatArrayOf(0.008f, 0.012f, 0.045f)
    private val dayL = floatArrayOf(1.0f, 0.98f, 0.93f)
    private val nightL = floatArrayOf(0.17f, 0.21f, 0.40f)
    private val dayC = floatArrayOf(1.0f, 1.0f, 1.0f)
    private val nightC = floatArrayOf(0.10f, 0.11f, 0.17f)

    /** t: 0 = midnight, 0.25 = sunrise, 0.5 = noon, 0.75 = sunset. */
    fun update(t: Float) {
        val a = (t - 0.25f) * 6.2831853f
        val sx = Math.cos(a.toDouble()).toFloat()
        val sy = Math.sin(a.toDouble()).toFloat()
        val sz = 0.3f
        val len = Math.sqrt((sx * sx + sy * sy + sz * sz).toDouble()).toFloat()
        sunDir[0] = sx / len
        sunDir[1] = sy / len
        sunDir[2] = sz / len

        daylight = smoothstep(-0.14f, 0.22f, sy)
        night = 1f - smoothstep(-0.30f, 0.05f, sy)
        val warm = 1f - smoothstep(0.0f, 0.34f, Math.abs(sy))

        mix3(horizon, nightH, dayH, daylight)
        mixTo(horizon, 1.0f, 0.55f, 0.30f, warm * 0.65f)
        mix3(zenith, nightZ, dayZ, daylight)
        mixTo(zenith, 0.30f, 0.32f, 0.62f, warm * 0.35f)
        mix3(skyLight, nightL, dayL, daylight)
        mixTo(skyLight, 1.0f, 0.70f, 0.48f, warm * 0.55f)
        mix3(cloud, nightC, dayC, daylight)
        mixTo(cloud, 1.0f, 0.70f, 0.55f, warm * 0.5f)
    }
}
