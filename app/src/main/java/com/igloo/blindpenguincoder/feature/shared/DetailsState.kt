package com.igloo.blindpenguincoder.feature.shared

/** §11.4.1, §11.5.1 */
sealed interface DetailsState<out T> {
    data object Loading : DetailsState<Nothing>
    data class Loaded<T>(val value: T) : DetailsState<T>
    data class Error(val message: String) : DetailsState<Nothing>
}

internal fun <T, R> DetailsState<T>.map(transform: (T) -> R): DetailsState<R> = when (this) {
    is DetailsState.Loaded -> DetailsState.Loaded(transform(value))
    DetailsState.Loading -> DetailsState.Loading
    is DetailsState.Error -> this
}

/**
 * A background refresh keeps content already on screen: a TV waking from standby must not swap a
 * readable page for an error card the user never asked for.
 */
internal fun <T> DetailsState<T>.errorOrKeep(
    message: String,
    userInitiated: Boolean,
): DetailsState<T> =
    if (!userInitiated && this is DetailsState.Loaded) this else DetailsState.Error(message)
