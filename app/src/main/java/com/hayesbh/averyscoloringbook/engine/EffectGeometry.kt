package com.hayesbh.averyscoloringbook.engine

import kotlin.math.hypot

internal data class RadialGradientGeometry(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
)

internal fun calculateRadialGradientGeometry(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    seed: Long,
): RadialGradientGeometry {
    require(
        left.isFinite() &&
            top.isFinite() &&
            right.isFinite() &&
            bottom.isFinite(),
    )
    require(right >= left && bottom >= top)

    val width = right - left
    val height = bottom - top
    val random = StableEffectRandom(seed)
    val centerX = (left + right) / 2f +
        (random.nextFloat() - 0.5f) * width * RADIAL_CENTER_VARIATION
    val centerY = (top + bottom) / 2f +
        (random.nextFloat() - 0.5f) * height * RADIAL_CENTER_VARIATION
    val horizontalRadius = maxOf(centerX - left, right - centerX)
    val verticalRadius = maxOf(centerY - top, bottom - centerY)
    return RadialGradientGeometry(
        centerX = centerX,
        centerY = centerY,
        radius = hypot(horizontalRadius, verticalRadius).coerceAtLeast(1f),
    )
}

internal class StableEffectRandom(seed: Long) {
    private var state = seed.takeIf { it != 0L } ?: NON_ZERO_SEED

    fun nextFloat(): Float {
        var value = state
        value = value xor (value shl 13)
        value = value xor (value ushr 7)
        value = value xor (value shl 17)
        state = value
        return ((value ushr 40) and 0xFFFFFF).toFloat() / 0x1000000
    }

    fun nextInt(bound: Int): Int {
        require(bound > 0)
        return (nextFloat() * bound).toInt().coerceIn(0, bound - 1)
    }

    private companion object {
        const val NON_ZERO_SEED = -7046029254386353131L
    }
}

private const val RADIAL_CENTER_VARIATION = 0.22f
