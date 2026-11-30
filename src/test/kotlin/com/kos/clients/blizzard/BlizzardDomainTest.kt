package com.kos.clients.blizzard

import com.kos.clients.domain.*
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponse
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponseString
import com.kos.datacache.BlizzardMockHelper.getWowEquipmentResponse
import com.kos.datacache.BlizzardMockHelper.getWowEquipmentResponseString
import com.kos.datacache.BlizzardMockHelper.getWowItemResponse
import com.kos.datacache.BlizzardMockHelper.getWowItemResponseString
import com.kos.datacache.BlizzardMockHelper.getWowSpecializationsResponse
import com.kos.datacache.BlizzardMockHelper.getWowSpecializationsResponseString
import com.kos.datacache.BlizzardMockHelper.getWowStatsResponse
import com.kos.datacache.BlizzardMockHelper.getWowStatsResponseString
import com.kos.datacache.domain.WowResistances
import com.kos.datacache.domain.WowSpecialization
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import kotlin.test.Test

class BlizzardDomainTest {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    @Test
    fun `i can deserialize a character response`() {
        assertEquals(
            getWowCharacterResponse,
            json.decodeFromString<GetWowCharacterResponse>(getWowCharacterResponseString)
        )
    }

    @Test
    fun `i can deserialize a character equipment response`() {
        assertEquals(
            getWowEquipmentResponse,
            json.decodeFromString<GetWowEquipmentResponse>(getWowEquipmentResponseString)
        )
    }

    @Test
    fun `i can deserialize a character stats response`() {
        assertEquals(
            getWowStatsResponse,
            json.decodeFromString<GetWowCharacterStatsResponse>(getWowStatsResponseString)
        )
    }

    @Test
    fun `i can deserialize a character specializations response`() {
        assertEquals(
            getWowSpecializationsResponse,
            json.decodeFromString<GetWowSpecializationsResponse>(getWowSpecializationsResponseString)
        )
    }

    @Test
    fun `i can deserialize an item response`() {
        assertEquals(getWowItemResponse, json.decodeFromString<GetWowItemResponse>(getWowItemResponseString))
    }

    @Test
    fun `i can deserialize a weapon without dps nor attack speed`() {
        val weapon = """{"damage": {"min_value": 1, "max_value": 2, "display_string": "1 - 2 Damage"}}"""

        assertEquals(
            WowWeaponStatsResponse(damage = "1 - 2 Damage"),
            json.decodeFromString<WowWeaponStatsResponse>(weapon)
        )
    }

    private fun mopResponse(file: String) =
        javaClass.classLoader.getResourceAsStream("unit/wow-classic/$file")!!.bufferedReader().readText()

    @Test
    fun `a mop classic stats response has no defense nor resistances`() {
        val stats = json.decodeFromString<GetWowCharacterStatsResponse>(mopResponse("mop-statistics-response.json")).toWowStats()

        assertEquals(null, stats.defense)
        assertEquals(WowResistances(), stats.resistances)
    }

    @Test
    fun `a mop classic specializations response without specialization groups has no active specializations`() {
        val specializations = json.decodeFromString<GetWowSpecializationsResponse>(mopResponse("mop-specializations-response.json"))

        assertEquals(emptyList<WowSpecialization>(), specializations.toActiveSpecializations())
    }

    @Test
    fun `a mop classic equipment response skips the enchantments blizzard gives no text`() {
        val equipment = json.decodeFromString<GetWowEquipmentResponse>(mopResponse("mop-equipment-response.json"))

        val waist = equipment.equippedItems.single { it.slot.name == "Waist" }
        assertEquals(true, waist.enchantments.none { it.isBlank() })
        assertEquals(15, equipment.equippedItems.size)
    }
}
