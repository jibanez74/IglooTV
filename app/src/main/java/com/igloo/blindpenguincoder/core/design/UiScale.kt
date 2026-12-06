package com.igloo.blindpenguincoder.core.design

/** §2: Android TV reports ~960x540dp whatever the panel, and viewing distance is undetectable. */
enum class UiScale(val factor: Float) {
    Compact(0.875f),
    Standard(1.0f),
    Large(1.15f),
    ;

    companion object {
        fun fromName(name: String?): UiScale = entries.firstOrNull { it.name == name } ?: Standard
    }
}

const val TV_REFERENCE_WIDTH_DP = 960f

/** Well above any real TV viewport, well below the 1920dp misreported-density case. */
private const val VIEWPORT_GUARD_DP = 1200f

private const val MAX_VIEWPORT_FACTOR = 2f

/** Devices reporting density 1.0 give a 1920dp viewport; restores size, never layout. */
internal fun viewportFactor(widthDp: Float): Float =
    if (widthDp >= VIEWPORT_GUARD_DP) {
        (widthDp / TV_REFERENCE_WIDTH_DP).coerceAtMost(MAX_VIEWPORT_FACTOR)
    } else {
        1f
    }
