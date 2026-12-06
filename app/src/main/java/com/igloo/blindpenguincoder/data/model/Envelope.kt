package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ApiEnvelope<T>(
    val data: T? = null,
)

@Serializable
data class MessageResponse(
    val message: String? = null,
)

@Serializable
data class LikedData(
    @SerialName("is_liked") val isLiked: Boolean,
)

@Serializable
data class WatchedData(
    val watched: Boolean,
)

/** Go `sql.NullString` wire format: `{ "String": "...", "Valid": bool }`. */
@Serializable
data class SqlNullString(
    @SerialName("String") val value: String,
    @SerialName("Valid") val valid: Boolean,
) {
    fun orNull(): String? = if (valid) value else null

    fun orNullIfBlank(): String? = orNull()?.takeUnless { it.isBlank() }
}

@Serializable
data class SqlNullInt64(
    @SerialName("Int64") val value: Long,
    @SerialName("Valid") val valid: Boolean,
) {
    fun orNull(): Long? = if (valid) value else null
}

@Serializable
data class SqlNullFloat64(
    @SerialName("Float64") val value: Double,
    @SerialName("Valid") val valid: Boolean,
) {
    fun orNull(): Double? = if (valid) value else null
}

enum class SortOrder(val wireName: String) {
    Ascending("asc"),
    Descending("desc"),
}
