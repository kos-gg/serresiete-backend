package com.kos.clients.blizzard

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.JsonParseError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardHttpClientHelper.client
import com.kos.clients.config.RetryConfig
import com.kos.clients.config.blizzardHttpClientConfig
import com.kos.datacache.BlizzardMockHelper
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponse
import com.kos.datacache.domain.ClassSpec
import com.kos.datacache.domain.RunDetails
import com.kos.datacache.domain.RunMember
import com.kos.datacache.domain.WowAppearance
import com.kos.datacache.domain.WowAppearanceItem
import com.kos.datacache.domain.WowCustomization
import com.kos.datacache.domain.WowForeverProfession
import com.kos.datacache.domain.WowForeverProfessions
import com.kos.datacache.domain.WowForeverPvp
import com.kos.datacache.domain.WowForeverSpecialization
import com.kos.datacache.domain.WowForeverTalentGroup
import com.kos.datacache.domain.WowForeverTalent
import com.kos.datacache.domain.WowPrice
import com.kos.datacache.domain.WowResistances
import com.kos.datacache.domain.WowResource
import com.kos.datacache.domain.WowStats
import com.kos.datacache.domain.WowWeaponStats
import com.kos.datacache.domain.WowWeaponDisplayableStats
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.domain.WowCharacter
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowForeverCharacter
import com.kos.entities.domain.WowForeverGuildMember
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import com.kos.sources.wow.KeystoneBestRun
import com.kos.sources.wow.MythicKeystoneProfile
import com.kos.sources.wowforever.WowForeverEquippedItem
import com.kos.sources.wowclassic.WowEquippedItemRef
import com.kos.sources.wowclassic.WowItemDetails
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlizzardHttpClientTest {

    private val blizzardAuthClient = mock(BlizzardAuthClient::class.java)
    private val blizzardClient = BlizzardHttpClient(HttpClient(client.engine) {
        blizzardHttpClientConfig(
            RetryConfig(0, 0),
            blizzardAuthClient
        )
    })

    @Test
    fun `getCharacterProfile returns successful response`() {
        runBlocking {
            givenAValidToken()
            val result: Either<ClientError, WowCharacter?> = blizzardClient.getClassicProfile(
                WowClassicMode.ERA, "region", "realm", "name"
            )
            assertEquals(Either.Right(getWowCharacterResponse.toWowCharacter()), result)
        }
    }

    @Test
    fun `getClassicProfile returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getClassicProfile(WowClassicMode.ERA, "region", "realm", "unknown"))
    }

    @Test
    fun `getRetailProfile returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getRetailProfile("eu", "realm", "unknown"))
    }

    @Test
    fun `getRetailGuildRoster returns not found when blizzard doesn't find the guild`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getRetailGuildRoster("us", "realm", "unknown"))
    }

    @Test
    fun `getCharacterMedia returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getCharacterMedia(WowClassicMode.ERA, "region", "realm", "name")

        assertEquals(
            BlizzardMockHelper.getCharacterMedia(basicWowEntity),
            result
        )
    }

    @Test
    fun `getCharacterEquipment returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getCharacterEquipment(WowClassicMode.ERA, "region", "realm", "name")

        assertEquals(
            Either.Right(BlizzardMockHelper.getWowEquipmentResponse.toEquippedItemRefs()),
            result
        )
    }

    @Test
    fun `getCharacterSpecializations returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getCharacterSpecializations(WowClassicMode.ERA, "region", "realm", "name")

        assertEquals(
            Either.Right(BlizzardMockHelper.getWowSpecializationsResponse.toActiveSpecializations()),
            result
        )
    }

    @Test
    fun `getCharacterStats returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getCharacterStats(WowClassicMode.ERA, "region", "realm", "name")

        assertEquals(
            Either.Right(BlizzardMockHelper.getWowStatsResponse.toWowStats()),
            result
        )
    }

    @Test
    fun `getItemMedia returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getItemMedia(WowClassicMode.ERA, "region", 123L)

        assertEquals(
            BlizzardMockHelper.getItemMedia(),
            result
        )
    }

    @Test
    fun `getItem returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getItem(WowClassicMode.ERA, "region", 18421)

        assertEquals(
            Either.Right(BlizzardMockHelper.getWowItemResponse.toWowItemDetails()),
            result
        )
    }

    @Test
    fun `getGuildRoster returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getClassicGuildRoster(WowClassicMode.ERA, "region", "realm", "guild")

        assertEquals(
            Either.Right(BlizzardMockHelper.getWowGuildRosterResponse.toGuildRoster()),
            result
        )
    }


    @Test
    fun `getRetailGuildRoster returns successful response`() = runBlocking {
        givenAValidToken()

        val result =
            blizzardClient.getRetailGuildRoster("us", "realm", "guild")

        assertEquals(Either.Right(BlizzardMockHelper.getWowRetailGuildRosterResponse.toGuildRoster()), result)
    }

    @Test
    fun `getMythicKeystoneProfile returns the rating and the members of each best run`() = runBlocking {
        givenAValidToken()

        val sanxei = RunMember("Sanxei", "zuljin", "Mage", ClassSpec(62, "Arcane", "dps"), "Dwarf", 328)
        val sanxeiTank = RunMember("Sanxeitank", "kazzak", "Paladin", ClassSpec(66, "Protection", "tank"), "Human", 330)

        assertEquals(
            Either.Right(
                MythicKeystoneProfile(
                    rating = 3521.2056,
                    bestRuns = listOf(
                        KeystoneBestRun(249, 11, false, RunDetails(listOf(sanxei.copy(itemLevel = 292)))),
                        KeystoneBestRun(249, 20, true, RunDetails(listOf(sanxei, sanxeiTank)))
                    )
                )
            ),
            blizzardClient.getMythicKeystoneProfile("eu", "realm", "name", 16)
        )
    }

    @Test
    fun `getMythicKeystoneProfile returns no rating and no runs when the character has not played the season`() =
        runBlocking {
            givenAValidToken()

            assertEquals(
                Either.Right(MythicKeystoneProfile(0.0, emptyList())),
                blizzardClient.getMythicKeystoneProfile("eu", "realm", "unrated", 16)
            )
        }

    @Test
    fun `getMythicKeystoneProfile returns not found when blizzard doesn't find the character`() =
        runBlocking {
            givenAValidToken()

            assertEquals(
                Either.Left(NotFound),
                blizzardClient.getMythicKeystoneProfile("eu", "realm", "unknown", 16)
            )
        }

    @Test
    fun `getMythicKeystoneProfile fails when a member has a spec we don't know`() = runBlocking {
        givenAValidToken()

        val result = blizzardClient.getMythicKeystoneProfile("eu", "realm", "unknownspec", 16)

        assertTrue(result.isLeft { it is JsonParseError })
    }

    @Test
    fun `getForeverProfile fetches the character by name and surname from the forever namespace`() = runBlocking {
        givenAValidToken()

        val expected = WowForeverCharacter(
            id = 6880137,
            name = "Siempre",
            surname = "Tarde",
            level = 14,
            averageItemLevel = 8,
            equippedItemLevel = 8,
            characterClass = "Warrior",
            faction = "Horde",
            race = "Orc",
            gender = "Female",
            guild = "TSALAB",
            experience = 11355,
            ruleset = "PvP",
            lastLogin = OffsetDateTime.ofInstant(Instant.ofEpochMilli(1793926086000), ZoneId.systemDefault())
        )

        assertEquals(Either.Right(expected), blizzardClient.getForeverProfile("eu", "Siempre", "Tarde"))
    }

    @Test
    fun `getForeverGuildRoster fetches every member of the guild from the forever namespace`() = runBlocking {
        givenAValidToken()

        val result = blizzardClient.getForeverGuildRoster("eu", "TSALAB")

        assertEquals(Either.Right(104078L), result.map { it.guildId })
        assertEquals(Either.Right(32), result.map { it.members.size })
        assertEquals(
            Either.Right(true),
            result.map {
                it.members.containsAll(
                    listOf(
                        WowForeverGuildMember(10613158, "Sanxei", "Zugzug", 13),
                        WowForeverGuildMember(11318652, "Eredeth", "Why", 1),
                        WowForeverGuildMember(18285263, "Smårips", "Balast", 2)
                    )
                )
            }
        )
    }

    @Test
    fun `getForeverGuildRoster returns not found when blizzard doesn't find the guild`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverGuildRoster("eu", "unknown"))
    }

    private suspend fun requestedUrl(call: suspend BlizzardHttpClient.() -> Unit): Url {
        givenAValidToken()
        val engine = MockEngine { respond("", HttpStatusCode.NotFound) }
        BlizzardHttpClient(HttpClient(engine) { blizzardHttpClientConfig(RetryConfig(0, 0), blizzardAuthClient) }).call()
        return engine.requestHistory.single().url
    }

    @Test
    fun `a guild name can't change the path or the query of the forever roster request`() = runBlocking {
        val url = requestedUrl { getForeverGuildRoster("eu", "tsalab/../profile?namespace=evil#x") }

        assertEquals("/data/wow/guild/tsalab%2f..%2fprofile%3fnamespace%3devil%23x/roster", url.encodedPath)
        assertEquals(listOf("locale"), url.parameters.names().toList())
    }

    @Test
    fun `a guild name with spaces is sent as a slug`() = runBlocking {
        val url = requestedUrl { getForeverGuildRoster("eu", " los   del sur ") }

        assertEquals("/data/wow/guild/los-del-sur/roster", url.encodedPath)
    }

    @Test
    fun `a realm can't change the path of the retail guild roster request`() = runBlocking {
        val url = requestedUrl { getRetailGuildRoster("eu", "../../profile", "method") }

        assertEquals("/data/wow/guild/..%2f..%2fprofile/method/roster", url.encodedPath)
    }

    @Test
    fun `getForeverProfile returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverProfile("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverEquipment maps every equipped item with its details from the forever namespace`() = runBlocking {
        givenAValidToken()

        val expected = listOf(
            WowForeverEquippedItem(
                WowEquippedItemRef(6125, "Shirt", listOf()),
                WowItemDetails(
                    id = 6125,
                    quality = "Common",
                    name = "Brawler's Harness",
                    level = 1,
                    binding = null,
                    requiredLevel = 0,
                    itemSubclass = "Miscellaneous",
                    armor = null,
                    stats = listOf(),
                    spells = listOf(),
                    sellPrice = WowPrice("Sell Price:", "0", "0", "1"),
                    durability = null,
                    weaponStats = null
                ),
                slotType = "SHIRT",
                inventoryType = "BODY"
            ),
            WowForeverEquippedItem(
                WowEquippedItemRef(15487, "Chest", listOf()),
                WowItemDetails(
                    id = 15487,
                    quality = "Uncommon",
                    name = "War Torn Tunic of Stamina",
                    level = 16,
                    binding = "Binds when equipped",
                    requiredLevel = 11,
                    itemSubclass = "Mail",
                    armor = "151 Armor",
                    stats = listOf("+4 Stamina"),
                    spells = listOf(),
                    sellPrice = WowPrice("Sell Price:", "0", "4", "79"),
                    durability = "Durability 50 / 75",
                    weaponStats = null
                ),
                slotType = "CHEST",
                inventoryType = "CHEST"
            ),
            WowForeverEquippedItem(
                WowEquippedItemRef(6350, "Feet", listOf("Enchanted: Stamina +1 and Armor +8")),
                WowItemDetails(
                    id = 6350,
                    quality = "Uncommon",
                    name = "Rough Bronze Boots",
                    level = 18,
                    binding = "Binds when equipped",
                    requiredLevel = 13,
                    itemSubclass = "Mail",
                    armor = "111 Armor",
                    stats = listOf("+2 Strength", "+3 Stamina"),
                    spells = listOf(),
                    sellPrice = WowPrice("Sell Price:", "0", "2", "95"),
                    durability = "Durability 30 / 40",
                    weaponStats = null
                ),
                slotType = "FEET",
                inventoryType = "FEET"
            ),
            WowForeverEquippedItem(
                WowEquippedItemRef(15424, "Main Hand", listOf()),
                WowItemDetails(
                    id = 15424,
                    quality = "Rare",
                    name = "Axe of Orgrimmar",
                    level = 18,
                    binding = "Binds when picked up",
                    requiredLevel = 0,
                    itemSubclass = "Axe",
                    armor = null,
                    stats = listOf("+6 Stamina", "+6 Spirit"),
                    spells = listOf(),
                    sellPrice = WowPrice("Sell Price:", "0", "16", "14"),
                    durability = "Durability 54 / 70",
                    weaponStats = WowWeaponDisplayableStats("42 - 64 Damage", "(16.1 damage per second)", "Speed 3.30")
                ),
                slotType = "MAIN_HAND",
                inventoryType = "TWOHWEAPON"
            )
        )

        assertEquals(Either.Right(expected), blizzardClient.getForeverEquipment("eu", "Siempre", "Tarde"))
    }

    @Test
    fun `getForeverProfile accepts characters without item levels`() = runBlocking {
        givenAValidToken()

        val result = blizzardClient.getForeverProfile("eu", "Fatniss", "Everbean")

        assertEquals(Pair(null, null), result.map { it.averageItemLevel to it.equippedItemLevel }.getOrNull())
        assertEquals(52, result.getOrNull()?.level)
    }

    @Test
    fun `getForeverEquipment maps items without item level to level 0 keeping their slot and inventory types`() =
        runBlocking {
            givenAValidToken()

            val expected = listOf(
                WowForeverEquippedItem(
                    WowEquippedItemRef(9624, "Legs", listOf("Enchanted: Attack Power +6 and Armor +24")),
                    WowItemDetails(
                        id = 9624,
                        quality = "Rare",
                        name = "Triprunner Dungarees",
                        level = 0,
                        binding = "Binds when picked up",
                        requiredLevel = 0,
                        itemSubclass = "Leather",
                        armor = "101 Armor",
                        stats = listOf("+18 Agility", "+3 Strength", "+6 Stamina"),
                        spells = listOf(),
                        sellPrice = WowPrice("Sell Price:", "0", "52", "52"),
                        durability = "Durability 69 / 75",
                        weaponStats = null
                    ),
                    slotType = "LEGS",
                    inventoryType = "LEGS"
                ),
                WowForeverEquippedItem(
                    WowEquippedItemRef(250605, "Main Hand", listOf()),
                    WowItemDetails(
                        id = 250605,
                        quality = "Uncommon",
                        name = "Steel Spear",
                        level = 0,
                        binding = "Binds when equipped",
                        requiredLevel = 32,
                        itemSubclass = "Polearm",
                        armor = null,
                        stats = listOf("+13 Agility", "+10 Attack Power"),
                        spells = listOf(),
                        sellPrice = WowPrice("Sell Price:", "0", "25", "1"),
                        durability = "Durability 83 / 85",
                        weaponStats = WowWeaponDisplayableStats("67 - 102 Damage", "(25.6 damage per second)", "Speed 3.30")
                    ),
                    slotType = "MAIN_HAND",
                    inventoryType = "TWOHWEAPON"
                )
            )

            assertEquals(Either.Right(expected), blizzardClient.getForeverEquipment("eu", "Fatniss", "Everbean"))
        }

    @Test
    fun `getForeverEquipment returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverEquipment("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverSpecializations maps the talents of every specialization group`() = runBlocking {
        givenAValidToken()

        val expected = listOf(
            WowForeverTalentGroup(
                active = true,
                specializations = listOf(
                    WowForeverSpecialization(
                        name = "Arms",
                        points = 5,
                        talents = listOf(
                            WowForeverTalent(
                                name = "Improved Heroic Strike",
                                spellId = 12282,
                                rank = 2,
                                description = "Reduces the cost of your Heroic Strike ability by 2 Rage.",
                                icon = null
                            ),
                            WowForeverTalent(
                                name = "Improved Rend",
                                spellId = 12286,
                                rank = 3,
                                description = "Increases the Bleed damage done by your Rend ability by 35%.",
                                icon = null
                            )
                        )
                    )
                )
            ),
            WowForeverTalentGroup(
                active = false,
                specializations = listOf(
                    WowForeverSpecialization(
                        name = "Fury",
                        points = 1,
                        talents = listOf(
                            WowForeverTalent(
                                name = "Cruelty",
                                spellId = 12320,
                                rank = 1,
                                description = "Increases your chance to get a critical strike with melee weapons by 1%.",
                                icon = null
                            )
                        )
                    )
                )
            )
        )

        assertEquals(Either.Right(expected), blizzardClient.getForeverSpecializations("eu", "Siempre", "Tarde"))
    }

    @Test
    fun `getForeverSpecializations returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverSpecializations("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverStatistics maps the statistics`() = runBlocking {
        givenAValidToken()

        val expected = WowStats(
            health = 794,
            resource = WowResource("Rage", 100),
            strength = 91,
            agility = 36,
            intellect = 20,
            stamina = 75,
            meleeCrit = 4.5,
            attackPower = 228,
            mainHandStats = WowWeaponStats(97.85715, 122.85715, 3.0, 36.785717),
            offHandStats = WowWeaponStats(16.785715, 16.785715, 2.0, 8.392858),
            spellPower = 0.0,
            spellPenetration = 0.0,
            spellCrit = 0.0,
            manaRegen = 0.0,
            manaRegenCombat = 0.0,
            armor = 835,
            dodge = 4.5,
            parry = 5.0,
            block = 5.0,
            rangedCrit = 1.9399998,
            spirit = 30,
            defense = 110,
            resistances = WowResistances(fire = 0, shadow = 5, nature = 0, arcane = 0, frost = 0)
        )

        assertEquals(Either.Right(expected), blizzardClient.getForeverStatistics("eu", "Siempre", "Tarde"))
    }

    @Test
    fun `getForeverStatistics returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverStatistics("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverAvatar returns the sd avatar`() = runBlocking {
        givenAValidToken()

        assertEquals(
            Either.Right("https://render.worldofwarcraft.com/forever-eu/character/137/6880137-avatar-sd.jpg"),
            blizzardClient.getForeverAvatar("eu", "Siempre", "Tarde")
        )
    }

    @Test
    fun `getForeverAvatar returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverAvatar("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverPvpSummary maps the honorable kills and the rank`() = runBlocking {
        givenAValidToken()

        assertEquals(
            Either.Right(WowForeverPvp(honorableKills = 20, rank = 0)),
            blizzardClient.getForeverPvpSummary("eu", "Siempre", "Tarde")
        )
    }

    @Test
    fun `getForeverPvpSummary returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverPvpSummary("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverProfessions maps primary and secondary professions with their skill points`() = runBlocking {
        givenAValidToken()

        assertEquals(
            Either.Right(
                WowForeverProfessions(
                    primaries = listOf(
                        WowForeverProfession(186, "Mining", 202, 225),
                        WowForeverProfession(164, "Blacksmithing", 129, 150)
                    ),
                    secondaries = listOf(
                        WowForeverProfession(185, "Cooking", 4, 75),
                        WowForeverProfession(356, "Fishing", 1, 75),
                        WowForeverProfession(129, "First Aid", 142, 150)
                    )
                )
            ),
            blizzardClient.getForeverProfessions("eu", "Siempre", "Tarde")
        )
    }

    @Test
    fun `getForeverProfessions returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverProfessions("eu", "unknown", "tarde"))
    }

    @Test
    fun `getForeverProfessionMedia fetches the icon from the forever static namespace`() = runBlocking {
        givenAValidToken()

        assertEquals(
            Either.Right("https://render.worldofwarcraft.com/forever-eu/icons/56/136248.jpg"),
            blizzardClient.getForeverProfessionMedia("eu", 186)
        )
    }

    @Test
    fun `getForeverSpellMedia fetches the icon from the forever static namespace`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Right("1.jpg"), blizzardClient.getForeverSpellMedia("eu", 12282))
    }

    @Test
    fun `getForeverItemMedia fetches the icon from the forever static namespace`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Right("1.jpg"), blizzardClient.getForeverItemMedia("eu", 6125))
    }

    private val characterAppearance = WowAppearance(
        raceId = 5,
        customizations = listOf(WowCustomization(58, 913), WowCustomization(60, 948)),
        items = listOf(WowAppearanceItem(7352, "SHOULDER"), WowAppearanceItem(16886, "MAIN_HAND"))
    )

    @Test
    fun `getCharacterAppearance maps the race, the customizations and the items from the classic namespace`() =
        runBlocking {
            givenAValidToken()

            assertEquals(
                Either.Right(characterAppearance),
                blizzardClient.getCharacterAppearance(WowClassicMode.ERA, "eu", "realm", "name")
            )
        }

    @Test
    fun `getForeverAppearance maps the race, the customizations and the items from the forever namespace`() =
        runBlocking {
            givenAValidToken()

            assertEquals(Either.Right(characterAppearance), blizzardClient.getForeverAppearance("eu", "Siempre", "Tarde"))
        }

    @Test
    fun `getForeverAppearance returns not found when blizzard doesn't find the character`() = runBlocking {
        givenAValidToken()

        assertEquals(Either.Left(NotFound), blizzardClient.getForeverAppearance("eu", "unknown", "tarde"))
    }

    @Test
    fun `classic calls send the namespace of the mode and region without a namespace query parameter`() = runBlocking {
        givenAValidToken()
        val engine = MockEngine { respondError(HttpStatusCode.NotFound) }
        val recordingClient = BlizzardHttpClient(HttpClient(engine) {
            blizzardHttpClientConfig(RetryConfig(0, 0), blizzardAuthClient)
        })
        val mode = WowClassicMode.ANNIVERSARY

        recordingClient.getClassicProfile(mode, "us", "realm", "name")
        recordingClient.getCharacterMedia(mode, "us", "realm", "name")
        recordingClient.getCharacterEquipment(mode, "us", "realm", "name")
        recordingClient.getCharacterStats(mode, "us", "realm", "name")
        recordingClient.getCharacterSpecializations(mode, "us", "realm", "name")
        recordingClient.getCharacterAppearance(mode, "us", "realm", "name")
        recordingClient.getClassicGuildRoster(mode, "us", "realm", "guild")
        recordingClient.getItem(mode, "us", 18421)
        recordingClient.getItemMedia(mode, "us", 18421)

        assertEquals(
            List(7) { "profile-classicann-us" } + List(2) { "static-classicann-us" },
            engine.requestHistory.map { it.headers["Battlenet-Namespace"] }
        )
        assertTrue(engine.requestHistory.all { it.url.host == "us.api.blizzard.com" })
        assertTrue(engine.requestHistory.none { it.url.parameters.contains("namespace") })
    }

    private suspend fun givenAValidToken() {
        `when`(blizzardAuthClient.getAccessToken())
            .thenReturn(BlizzardMockHelper.getToken())
    }
}
