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
import com.kos.datacache.BlizzardMockHelper.wowClassicResponse
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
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

    @Test
    fun `the era stats reader rejects a response without defense nor resistances`() {
        assertThrows<SerializationException> {
            json.decodeFromString<GetWowCharacterStatsResponse>(wowClassicResponse("mop-level-90-statistics-response.json"))
        }
    }

    @Test
    fun `the era specializations reader rejects a response without specialization groups`() {
        assertThrows<SerializationException> {
            json.decodeFromString<GetWowSpecializationsResponse>(wowClassicResponse("mop-specializations-response.json"))
        }
    }

    @Test
    fun `the era equipment reader rejects an enchantment without text`() {
        assertThrows<IllegalArgumentException> {
            json.decodeFromString<GetWowEquipmentResponse>(wowClassicResponse("mop-level-90-equipment-response.json"))
        }
    }
}
