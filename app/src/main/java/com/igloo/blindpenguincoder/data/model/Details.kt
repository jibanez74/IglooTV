package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Genre(
    val tag: String,
)

@Serializable
data class ProductionCompany(
    val name: String,
)

@Serializable
data class ExtraVideo(
    val id: Long,
    val title: String,
    val key: String,
    val type: String,
    val site: String,
)
