package com.igloo.blindpenguincoder.data.model

/** The ids mirror the server's fixed `HLSAllowedProfiles` list, the contract's path enum. */
enum class PlaybackMode(val hlsProfileId: String?) {
    Direct(null),
    Remux("remux"),
    P2160Mbps16("2160p_16mbps"),
    P1080Mbps8("1080p_8mbps"),
    P1080Mbps6("1080p_6mbps"),
    P1080Mbps4("1080p_4mbps"),
    P720Mbps3("720p_3mbps"),
    ;

    val wireId: String get() = hlsProfileId ?: DIRECT_WIRE_ID
}

fun playbackModeOf(wireId: String): PlaybackMode? = PlaybackMode.entries.firstOrNull { it.wireId == wireId }

private const val DIRECT_WIRE_ID = "direct"
