package com.kos.datacache.domain

import kotlinx.serialization.Serializable

@Serializable
data class WowCustomization(val optionId: Long, val choiceId: Long)

@Serializable
data class WowAppearanceItem(val itemId: Long, val slot: String, val displayId: Long, val inventoryType: Int)

@Serializable
data class WowAppearance(
    val raceId: Long,
    val customizations: List<WowCustomization>,
    val items: List<WowAppearanceItem>
)
