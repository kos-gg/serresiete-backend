package com.kos.sources.wowforever

import com.kos.sources.wowclassic.WowEquippedItemRef
import com.kos.sources.wowclassic.WowItemDetails

data class WowForeverEquippedItem(
    val ref: WowEquippedItemRef,
    val details: WowItemDetails,
    val slotType: String,
    val inventoryType: String
) {
    // Blizzard stopped sending item levels for Wow Forever; 0 means we still have to resolve it elsewhere.
    val hasUnknownLevel: Boolean get() = details.level == 0

    fun withLevel(level: Int) = copy(details = details.copy(level = level))

    fun toWowItem(icon: String?) = details.toWowItem(ref, icon)
}

private val slotsOutOfItemLevel = setOf("SHIRT", "TABARD", "RANGED", "AMMO")

// Retail formula: 16 slots, ranged excluded and a two-hander counting twice when the off hand is empty.
fun List<WowForeverEquippedItem>.equippedItemLevel(): Int {
    val counted = filterNot { it.slotType in slotsOutOfItemLevel }
    val emptyOffHand = counted.none { it.slotType == "OFF_HAND" }
    return counted.sumOf {
        if (emptyOffHand && it.inventoryType == "TWOHWEAPON") it.details.level * 2 else it.details.level
    } / 16
}
