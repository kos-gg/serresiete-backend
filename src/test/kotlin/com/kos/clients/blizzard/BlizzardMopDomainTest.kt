package com.kos.clients.blizzard

import com.kos.clients.domain.GetMopCharacterStatsResponse
import com.kos.clients.domain.GetMopEquipmentResponse
import com.kos.clients.domain.GetMopSpecializationsResponse
import com.kos.datacache.BlizzardMockHelper.getMopLevel90EquipmentResponse
import com.kos.datacache.BlizzardMockHelper.getMopLevel90SpecializationsResponse
import com.kos.datacache.BlizzardMockHelper.getMopLevel90StatsResponse
import com.kos.datacache.BlizzardMockHelper.wowClassicResponse
import com.kos.datacache.domain.*
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import kotlin.test.Test

class BlizzardMopDomainTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `a level 90 statistics response maps to mop stats with mastery and haste`() {
        assertEquals(
            WowMopStats(
                health = 487163,
                resource = WowResource("Mana", 300000),
                strength = 180,
                agility = 189,
                intellect = 18922,
                stamina = 24340,
                spirit = 8152,
                mastery = 28.243752,
                meleeCrit = 10.328391,
                meleeHaste = 9.14588,
                rangedCrit = 10.328391,
                rangedHaste = 9.14588,
                spellCrit = 12.016571,
                spellHaste = 9.14588,
                dodge = 5.181475,
                parry = 0.0,
                block = 0.0,
                armor = 19339,
                bonusArmor = 0,
                attackPower = 440,
                spellPower = 27838.0,
                spellPenetration = 0.0,
                manaRegen = 15201.0,
                manaRegenCombat = 11060.0,
                mainHandStats = WowWeaponStats(2414.2856, 4441.2856, 1.466, 2338.1895),
                offHandStats = WowWeaponStats(0.0, 0.0, 1.832, 0.0)
            ),
            getMopLevel90StatsResponse.toWowMopStats()
        )
    }

    @Test
    fun `a level 90 specializations response maps to the active specialization and each specialization's talents and glyphs`() {
        assertEquals(
            WowMopTalents(
                activeSpecialization = "Restoration",
                specializations = listOf(
                    WowMopSpecialization(
                        name = "Balance",
                        talents = listOf(
                            WowMopTalent(18570, "Displacer Beast"),
                            WowMopTalent(18577, "Typhoon"),
                            WowMopTalent(18584, "Heart of the Wild"),
                            WowMopTalent(18580, "Force of Nature"),
                            WowMopTalent(18582, "Ursol's Vortex"),
                            WowMopTalent(18572, "Ysera's Gift")
                        ),
                        glyphs = listOf(WowMopGlyph(676, "Glyph of Barkskin"), WowMopGlyph(675, "Glyph of Cyclone"))
                    ),
                    WowMopSpecialization(
                        name = "Restoration",
                        talents = listOf(
                            WowMopTalent(18570, "Displacer Beast"),
                            WowMopTalent(18584, "Heart of the Wild"),
                            WowMopTalent(18577, "Typhoon"),
                            WowMopTalent(18574, "Cenarion Ward"),
                            WowMopTalent(18581, "Disorienting Roar"),
                            WowMopTalent(19677, "Soul of the Forest")
                        ),
                        glyphs = listOf(
                            WowMopGlyph(675, "Glyph of Cyclone"),
                            WowMopGlyph(676, "Glyph of Barkskin"),
                            WowMopGlyph(1062, "Glyph of Efflorescence")
                        )
                    )
                )
            ),
            getMopLevel90SpecializationsResponse.toWowMopTalents()
        )
    }

    @Test
    fun `a specializations response with only the character has no specializations`() {
        val response =
            json.decodeFromString<GetMopSpecializationsResponse>(wowClassicResponse("mop-specializations-response.json"))

        assertEquals(WowMopTalents(null, emptyList()), response.toWowMopTalents())
    }

    @Test
    fun `an equipment response skips the socket bonus enchantments that have no text`() {
        val waist = getMopLevel90EquipmentResponse.toEquippedItemRefs().single { it.slot == "Waist" }

        assertEquals(16, getMopLevel90EquipmentResponse.equippedItems.size)
        assertEquals(listOf("+80 Intellect and +160 Spirit", "+160 Intellect", "+60 Intellect"), waist.enchantments)
    }

    @Test
    fun `the mop readers parse the responses of a level 83 character`() {
        json.decodeFromString<GetMopCharacterStatsResponse>(wowClassicResponse("mop-statistics-response.json"))
        json.decodeFromString<GetMopEquipmentResponse>(wowClassicResponse("mop-equipment-response.json"))
    }
}
