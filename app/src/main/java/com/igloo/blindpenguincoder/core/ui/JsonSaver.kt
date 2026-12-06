package com.igloo.blindpenguincoder.core.ui

import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.json.Json

/** Restore is wrapped: a throw parsing an older build's bundle would crash the relaunch. */
internal inline fun <reified T : Any> jsonSaver(
    crossinline keep: (T) -> Boolean = { true },
): Saver<T?, Any> = Saver(
    save = { value -> value?.takeIf(keep)?.let { Json.encodeToString(it) }.orEmpty() },
    restore = { saved ->
        (saved as? String)?.ifEmpty { null }
            ?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }
    },
)
