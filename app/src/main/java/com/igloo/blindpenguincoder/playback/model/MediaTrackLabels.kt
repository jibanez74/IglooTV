package com.igloo.blindpenguincoder.playback.model

import java.util.Locale

// The pre-play dialog and the in-player menus must describe a stream in the same words.

/** The web's `describePlaybackChannelLayout`. */
internal fun describeChannelLayout(channelLayout: String?, channels: Long): String {
    val layout = channelLayout?.lowercase(Locale.US).orEmpty()
    return when {
        layout.contains("mono") || channels == 1L -> "Mono"
        layout.contains("stereo") || channels == 2L -> "Stereo"
        layout.contains("5.1") -> "5.1 surround"
        layout.contains("7.1") -> "7.1 surround"
        layout.contains("quad") || layout.contains("4.0") -> "Quad"
        channels >= 6 -> "Surround"
        else -> "$channels channels"
    }
}

internal fun describeAudioTrack(languageCode: String?, channels: String?, ordinal: Int): String {
    val language = languageDisplayName(languageCode) ?: "Track ${ordinal + 1}"
    return if (channels != null) "$language · $channels" else language
}

internal fun describeSubtitleTrack(
    languageCode: String?,
    title: String?,
    forced: Boolean,
    isDefault: Boolean,
    ordinal: Int,
): String {
    val language = languageDisplayName(languageCode)
    val parts = buildList {
        language?.let { add(it) }
        title?.takeIf { it.isNotBlank() && it != language }?.let { add(it) }
        if (forced) add("Forced")
        if (isDefault) add("Default")
    }
    return if (parts.isNotEmpty()) parts.joinToString(" · ") else "Track ${ordinal + 1}"
}

/**
 * Unlike the web's `formatLanguageName`, maps 639-2 codes whose prefix isn't their 639-1 form
 * ("spa", "deu").
 */
internal fun languageDisplayName(code: String?): String? {
    val raw = code?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
    val two = if (raw.length == 3) ISO_639_2_TO_1[raw] else raw
    two?.let { LANGUAGE_NAMES[it] }?.let { return it }
    return if (raw.length <= 3) {
        raw.uppercase(Locale.US)
    } else {
        raw.replaceFirstChar { it.uppercase(Locale.US) }
    }
}

/** 639-1 where known, so "fre", "fra" and "fr" agree; null for no language. */
internal fun normalizedLanguageCode(code: String?): String? {
    val raw = code?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
    if (raw in NO_LANGUAGE_CODES) return null
    return if (raw.length == 3) ISO_639_2_TO_1[raw] ?: raw else raw
}

private val NO_LANGUAGE_CODES = setOf("und", "mul", "zxx", "mis")

private val ISO_639_2_TO_1 = mapOf(
    "ara" to "ar",
    "ces" to "cs",
    "cze" to "cs",
    "dan" to "da",
    "deu" to "de",
    "ger" to "de",
    "ell" to "el",
    "gre" to "el",
    "eng" to "en",
    "spa" to "es",
    "fin" to "fi",
    "fra" to "fr",
    "fre" to "fr",
    "heb" to "he",
    "hin" to "hi",
    "hun" to "hu",
    "ita" to "it",
    "jpn" to "ja",
    "kor" to "ko",
    "nld" to "nl",
    "dut" to "nl",
    "nor" to "no",
    "pol" to "pl",
    "por" to "pt",
    "ron" to "ro",
    "rum" to "ro",
    "rus" to "ru",
    "swe" to "sv",
    "tha" to "th",
    "tur" to "tr",
    "ukr" to "uk",
    "vie" to "vi",
    "zho" to "zh",
    "chi" to "zh",
)

private val LANGUAGE_NAMES = mapOf(
    "ar" to "Arabic",
    "cs" to "Czech",
    "da" to "Danish",
    "de" to "German",
    "el" to "Greek",
    "en" to "English",
    "es" to "Spanish",
    "fi" to "Finnish",
    "fr" to "French",
    "he" to "Hebrew",
    "hi" to "Hindi",
    "hu" to "Hungarian",
    "it" to "Italian",
    "ja" to "Japanese",
    "ko" to "Korean",
    "nl" to "Dutch",
    "no" to "Norwegian",
    "pl" to "Polish",
    "pt" to "Portuguese",
    "ro" to "Romanian",
    "ru" to "Russian",
    "sv" to "Swedish",
    "th" to "Thai",
    "tr" to "Turkish",
    "uk" to "Ukrainian",
    "vi" to "Vietnamese",
    "zh" to "Chinese",
)
