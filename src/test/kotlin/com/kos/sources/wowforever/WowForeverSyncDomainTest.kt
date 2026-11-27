package com.kos.sources.wowforever

import com.kos.sources.wowforever.WowForeverTestHelper.boots
import kotlin.test.Test
import kotlin.test.assertEquals

class WowForeverSyncDomainTest {

    private fun item(slotType: String, level: Int, inventoryType: String = slotType) =
        boots.copy(slotType = slotType, inventoryType = inventoryType).withLevel(level)

    @Test
    fun `equipped item level averages 16 slots leaving out shirt, tabard, ranged and ammo`() {
        val kakoshiGlaive = listOf(
            item("NECK", 20), item("SHOULDER", 27), item("SHIRT", 1, "BODY"), item("CHEST", 11),
            item("WAIST", 27), item("LEGS", 22), item("FEET", 24), item("WRIST", 29), item("HANDS", 27, "HAND"),
            item("FINGER_1", 28, "FINGER"), item("FINGER_2", 29, "FINGER"), item("BACK", 24, "CLOAK"),
            item("MAIN_HAND", 24, "WEAPONMAINHAND"), item("OFF_HAND", 32, "WEAPON"), item("RANGED", 3, "THROWN"),
            item("TABARD", 1), item("AMMO", 30)
        )

        assertEquals(20, kakoshiGlaive.equippedItemLevel())
    }

    @Test
    fun `a two-hander counts twice when the off hand is empty`() {
        assertEquals(4, listOf(item("MAIN_HAND", 32, "TWOHWEAPON")).equippedItemLevel())
    }

    @Test
    fun `a two-hander counts once when something is in the off hand`() {
        assertEquals(
            3,
            listOf(item("MAIN_HAND", 32, "TWOHWEAPON"), item("OFF_HAND", 16, "HOLDABLE")).equippedItemLevel()
        )
    }

    @Test
    fun `a naked character has item level 0`() {
        assertEquals(0, listOf<WowForeverEquippedItem>().equippedItemLevel())
    }
}
