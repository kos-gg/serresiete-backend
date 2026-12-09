package com.kos.clients.domain

import com.kos.common.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.*

data class BlizzardCredentials(val client: String, val secret: String)

@Serializable
data class TokenResponse(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("token_type")
    val tokenType: String,
    @SerialName("expires_in")
    val expiresIn: Long,
    val sub: String
)

object NameExtractorSerializer : SingleFieldSerializer<String>(
    extractValue = { it.requireString("name") },
    encodeValue = { builder, value -> builder.put("name", value) }
)

object EffectiveExtractorSerializer : SingleFieldSerializer<Int>(
    extractValue = { it.requireInt("effective") },
    encodeValue = { builder, value -> builder.put("effective", value) }
)

object ValueExtractorSerializer : SingleFieldSerializer<Double>(
    extractValue = { it.requireDouble("value") },
    encodeValue = { builder, value -> builder.put("value", value) }
)

object NestedDisplayableStringExtractorSerializer : SingleFieldSerializer<String>(
    extractValue = { it.requireNestedString("display", "display_string") },
    encodeValue = { builder, value ->
        builder.putJsonObject("display") {
            put("display_string", value)
        }
    }
)

object DisplayableStringExtractorSerializer : SingleFieldSerializer<String>(
    extractValue = { it.requireString("display_string") },
    encodeValue = { builder, value -> builder.put("display_string", value) }
)

object DescriptionStringExtractorSerializer : SingleFieldSerializer<String>(
    extractValue = { it.requireString("description") },
    encodeValue = { builder, value -> builder.put("description", value) }
)

object DescriptionListSerializer : ListFieldSerializer<String>(
    elementSerializer = DescriptionStringExtractorSerializer,
    extractElement = { it.requireString("description") }
)

object DisplayStringListSerializer : ListFieldSerializer<String>(
    elementSerializer = DisplayableStringExtractorSerializer,
    extractElement = { it.requireString("display_string") }
)

object NestedDisplayableStringListSerializer : ListFieldSerializer<String>(
    elementSerializer = NestedDisplayableStringExtractorSerializer,
    extractElement = { it.requireNestedString("display", "display_string") }
)

object WowPriceSerializer : KSerializer<WowPriceResponse> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("WowPrice") {
            element<String>("header")
            element<String>("gold")
            element<String>("silver")
            element<String>("copper")
        }

    override fun deserialize(decoder: Decoder): WowPriceResponse {
        require(decoder is JsonDecoder)
        val jsonObject = decoder.decodeJsonElement().jsonObject
        val display = jsonObject["display_strings"]!!.jsonObject
        return WowPriceResponse(
            header = display["header"]!!.jsonPrimitive.content,
            gold = display["gold"]!!.jsonPrimitive.content,
            silver = display["silver"]!!.jsonPrimitive.content,
            copper = display["copper"]!!.jsonPrimitive.content
        )
    }

    override fun serialize(encoder: Encoder, value: WowPriceResponse) {
        require(encoder is JsonEncoder)
        encoder.encodeJsonElement(
            buildJsonObject {
                put(
                    "display_strings",
                    buildJsonObject {
                        put("header", value.header)
                        put("gold", value.gold)
                        put("silver", value.silver)
                        put("copper", value.copper)
                    }
                )
            }
        )
    }
}

@Serializable
data class Realm(val name: String, val id: Long)

@Serializable
data class GetWowCharacterResponse(
    val id: Long,
    val name: String,
    val level: Int,
    @SerialName("is_ghost")
    val isDead: Boolean? = null,
    @SerialName("is_self_found")
    val isSelfFound: Boolean? = null,
    @SerialName("average_item_level")
    val averageItemLevel: Int,
    @SerialName("equipped_item_level")
    val equippedItemLevel: Int,
    @Serializable(with = NameExtractorSerializer::class)
    @SerialName("character_class")
    val characterClass: String,
    @Serializable(with = NameExtractorSerializer::class)
    val faction: String,
    @Serializable(with = NameExtractorSerializer::class)
    val race: String,
    @Serializable(with = NameExtractorSerializer::class)
    val gender: String,
    val realm: Realm,
    @Serializable(with = NameExtractorSerializer::class)
    val guild: String? = null,
    val experience: Int,
    @SerialName("last_login_timestamp")
    val lastLogin: Long
)

@Serializable
data class GetWowCharacterStatusResponse(
    val id: Long,
    @SerialName("is_valid")
    val isValid: Boolean
)

@Serializable
data class GetWowForeverCharacterResponse(
    val id: Long,
    val name: String,
    val surname: String,
    val level: Int,
    @SerialName("average_item_level")
    val averageItemLevel: Int? = null,
    @SerialName("equipped_item_level")
    val equippedItemLevel: Int? = null,
    @Serializable(with = NameExtractorSerializer::class)
    @SerialName("character_class")
    val characterClass: String,
    @Serializable(with = NameExtractorSerializer::class)
    val faction: String,
    @Serializable(with = NameExtractorSerializer::class)
    val race: String,
    @Serializable(with = NameExtractorSerializer::class)
    val gender: String,
    @Serializable(with = NameExtractorSerializer::class)
    val guild: String? = null,
    val experience: Int,
    @Serializable(with = NameExtractorSerializer::class)
    val ruleset: String,
    @SerialName("last_login_timestamp")
    val lastLogin: Long
)

@Serializable
data class GetWowCharacterStatsResponse(
    val health: Int,
    val power: Int,
    @SerialName("power_type")
    @Serializable(with = NameExtractorSerializer::class)
    val powerType: String,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val strength: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val agility: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val intellect: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val stamina: Int,
    @Serializable(with = ValueExtractorSerializer::class)
    @SerialName("melee_crit")
    val meleeCrit: Double,
    @SerialName("attack_power")
    val attackPower: Int,
    @SerialName("main_hand_damage_min")
    val mainHandDamageMin: Double,
    @SerialName("main_hand_damage_max")
    val mainHandDamageMax: Double,
    @SerialName("main_hand_speed")
    val mainHandSpeed: Double,
    @SerialName("main_hand_dps")
    val mainHandDps: Double,
    @SerialName("off_hand_damage_min")
    val offHandDamageMin: Double,
    @SerialName("off_hand_damage_max")
    val offHandDamageMax: Double,
    @SerialName("off_hand_speed")
    val offHandSpeed: Double,
    @SerialName("off_hand_dps")
    val offHandDps: Double,
    @SerialName("spell_power")
    val spellPower: Double,
    @SerialName("spell_penetration")
    val spellPenetration: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    @SerialName("spell_crit")
    val spellCrit: Double,
    @SerialName("mana_regen")
    val manaRegen: Double,
    @SerialName("mana_regen_combat")
    val manaRegenCombat: Double,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val armor: Int,
    @Serializable(with = ValueExtractorSerializer::class)
    val dodge: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    val parry: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    val block: Double,
    @SerialName("ranged_crit")
    @Serializable(with = ValueExtractorSerializer::class)
    val rangedCrit: Double,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val spirit: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val defense: Int,
    @SerialName("fire_resistance")
    @Serializable(with = EffectiveExtractorSerializer::class)
    val fireResistance: Int,
    @SerialName("holy_resistance")
    @Serializable(with = EffectiveExtractorSerializer::class)
    val holyResistance: Int? = null,
    @SerialName("shadow_resistance")
    @Serializable(with = EffectiveExtractorSerializer::class)
    val shadowResistance: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    @SerialName("nature_resistance")
    val natureResistance: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    @SerialName("arcane_resistance")
    val arcaneResistance: Int,
    @Serializable(with = EffectiveExtractorSerializer::class)
    @SerialName("frost_resistance")
    val frostResistance: Int? = null
)

@Serializable
data class AssetKeyValue(val key: String, val value: String)

@Serializable
data class GetWowForeverPvpSummaryResponse(
    @SerialName("honorable_kills")
    val honorableKills: Int,
    @SerialName("pvp_rank")
    val pvpRank: Int
)

@Serializable
data class WowForeverProfessionRefResponse(val name: String, val id: Long)

@Serializable
data class WowForeverProfessionTierResponse(
    @SerialName("skill_points")
    val skillPoints: Int,
    @SerialName("max_skill_points")
    val maxSkillPoints: Int
)

@Serializable
data class WowForeverProfessionResponse(
    val profession: WowForeverProfessionRefResponse,
    val tiers: List<WowForeverProfessionTierResponse>
)

@Serializable
data class GetWowForeverProfessionsResponse(
    val primaries: List<WowForeverProfessionResponse> = emptyList(),
    val secondaries: List<WowForeverProfessionResponse> = emptyList()
)

@Serializable
data class GetWowMediaResponse(
    val assets: List<AssetKeyValue>
)

@Serializable(with = WowPriceSerializer::class)
data class WowPriceResponse(val header: String, val gold: String, val silver: String, val copper: String)

@Serializable
data class WowWeaponStatsResponse(
    @Serializable(with = DisplayableStringExtractorSerializer::class)
    val damage: String,
    @Serializable(with = DisplayableStringExtractorSerializer::class)
    val dps: String? = null,
    @SerialName("attack_speed")
    @Serializable(with = DisplayableStringExtractorSerializer::class)
    val attackSpeed: String? = null
)

@Serializable
data class WowPreviewItem(
    @Serializable(with = NameExtractorSerializer::class)
    val quality: String,
    @SerialName("item_subclass")
    @Serializable(with = NameExtractorSerializer::class)
    val itemSubclass: String,
    @SerialName("inventory_type")
    @Serializable(with = NameExtractorSerializer::class)
    val slot: String,
    @Serializable(with = NameExtractorSerializer::class)
    val binding: String? = null,
    @Serializable(with = NestedDisplayableStringExtractorSerializer::class)
    val armor: String? = null,
    @Serializable(with = NestedDisplayableStringListSerializer::class)
    val stats: List<String> = listOf(),
    @Serializable(with = DescriptionListSerializer::class)
    val spells: List<String> = listOf(),
    @SerialName("sell_price")
    val sellPrice: WowPriceResponse? = null,
    @Serializable(with = DisplayableStringExtractorSerializer::class)
    val durability: String? = null,
    val weapon: WowWeaponStatsResponse? = null
)

@Serializable
data class GetWowItemResponse(
    val id: Long,
    val name: String,
    val level: Int,
    @SerialName("required_level")
    val requiredLevel: Int,
    @SerialName("preview_item")
    val previewItem: WowPreviewItem
)

@Serializable
data class WowItemId(val id: Long)

@Serializable
data class WowItemSlot(val name: String)

@Serializable
data class WowItemQuality(val type: String)

@Serializable
data class WowEquippedItemResponse(
    val item: WowItemId,
    val slot: WowItemSlot,
    @Serializable(with = DisplayStringListSerializer::class)
    val enchantments: List<String> = listOf(),
    val quality: WowItemQuality,
    val name: String,
)

@Serializable
data class GetWowEquipmentResponse(
    @SerialName("equipped_items")
    val equippedItems: List<WowEquippedItemResponse>
)

@Serializable
data class WowItemLevelValue(val value: Int)

@Serializable
data class WowItemRequirements(val level: WowItemLevelValue? = null)

@Serializable
data class WowForeverItemSlot(val type: String, val name: String)

@Serializable
data class WowInventoryType(val type: String)

@Serializable
data class WowForeverEquippedItemResponse(
    val item: WowItemId,
    val slot: WowForeverItemSlot,
    @SerialName("inventory_type")
    val inventoryType: WowInventoryType,
    @Serializable(with = DisplayStringListSerializer::class)
    val enchantments: List<String> = listOf(),
    @Serializable(with = NameExtractorSerializer::class)
    val quality: String,
    val name: String,
    val level: WowItemLevelValue? = null,
    val requirements: WowItemRequirements? = null,
    @SerialName("item_subclass")
    @Serializable(with = NameExtractorSerializer::class)
    val itemSubclass: String,
    @Serializable(with = NameExtractorSerializer::class)
    val binding: String? = null,
    @Serializable(with = NestedDisplayableStringExtractorSerializer::class)
    val armor: String? = null,
    @Serializable(with = NestedDisplayableStringListSerializer::class)
    val stats: List<String> = listOf(),
    @Serializable(with = DescriptionListSerializer::class)
    val spells: List<String> = listOf(),
    @SerialName("sell_price")
    val sellPrice: WowPriceResponse? = null,
    @Serializable(with = DisplayableStringExtractorSerializer::class)
    val durability: String? = null,
    val weapon: WowWeaponStatsResponse? = null
)

@Serializable
data class GetWowForeverEquipmentResponse(
    @SerialName("equipped_items")
    val equippedItems: List<WowForeverEquippedItemResponse>
)

@Serializable
data class WowIdResponse(val id: Long)

@Serializable
data class WowAppearanceItemSlotResponse(val type: String)

@Serializable
data class WowAppearanceItemResponse(val id: Long, val slot: WowAppearanceItemSlotResponse)

@Serializable
data class WowCustomizationResponse(val option: WowIdResponse, val choice: WowIdResponse)

@Serializable
data class GetWowCharacterAppearanceResponse(
    @SerialName("playable_race")
    val playableRace: WowIdResponse,
    val items: List<WowAppearanceItemResponse> = emptyList(),
    val customizations: List<WowCustomizationResponse> = emptyList()
)

@Serializable
data class WowForeverSpellResponse(val id: Long)

@Serializable
data class WowForeverSpellTooltipResponse(
    val spell: WowForeverSpellResponse,
    val description: String
)

@Serializable
data class WowForeverTalentResponse(
    @Serializable(with = NameExtractorSerializer::class)
    val talent: String,
    @SerialName("spell_tooltip")
    val spellTooltip: WowForeverSpellTooltipResponse,
    @SerialName("talent_rank")
    val talentRank: Int
)

@Serializable
data class WowForeverSpecializationResponse(
    @SerialName("specialization_name")
    val specializationName: String,
    @SerialName("spent_points")
    val spentPoints: Int,
    val talents: List<WowForeverTalentResponse> = listOf()
)

@Serializable
data class WowForeverSpecializationGroupResponse(
    @SerialName("is_active")
    val isActive: Boolean,
    val specializations: List<WowForeverSpecializationResponse> = listOf()
)

@Serializable
data class GetWowForeverSpecializationsResponse(
    @SerialName("specialization_groups")
    val specializationGroups: List<WowForeverSpecializationGroupResponse>
)

@Serializable
data class GetWowSpecializationsResponse(
    @SerialName("specialization_groups")
    val specializationGroups: List<SpecializationGroup>
)

@Serializable
data class SpecializationGroup(
    val specializations: List<Specialization>? = null,
    @SerialName("is_active")
    val isActive: Boolean
)

@Serializable
data class Specialization(
    @SerialName("specialization_name")
    val specializationName: String,
    @SerialName("spent_points")
    val spentPoints: Int,
    val talents: List<Talent>
)

@Serializable
data class Talent(
    val talent: TalentInfo,
    @SerialName("talent_rank")
    val talentRank: Int
)

@Serializable
data class TalentInfo(
    val id: Int
)

@Serializable
data class WowRosterMemberRealmResponse(
    val slug: String
)

@Serializable
data class WowCharacterResponse(
    val name: String,
    val level: Int,
    val id: Long? = null,
    val realm: WowRosterMemberRealmResponse? = null
)

@Serializable
data class WowMemberResponse(
    val character: WowCharacterResponse
)

@Serializable
data class WowGuildResponse(
    val id: Long
)

@Serializable
data class GetWowRosterResponse(
    val members: List<WowMemberResponse>,
    val guild: WowGuildResponse
)

@Serializable
data class WowForeverRosterCharacterResponse(
    val id: Long,
    val name: String,
    val surname: String,
    val level: Int
)

@Serializable
data class WowForeverMemberResponse(
    val character: WowForeverRosterCharacterResponse
)

@Serializable
data class GetWowForeverRosterResponse(
    val members: List<WowForeverMemberResponse>,
    val guild: WowGuildResponse
)

@Serializable
data class MythicRatingResponse(
    val rating: Double
)

@Serializable
data class KeystoneRunRealmResponse(val slug: String)

@Serializable
data class KeystoneRunCharacterResponse(
    val name: String,
    val realm: KeystoneRunRealmResponse
)

@Serializable
data class KeystoneRunSpecializationResponse(val id: Int, val name: String)

@Serializable
data class KeystoneRunRaceResponse(val name: String)

@Serializable
data class KeystoneRunMemberResponse(
    val character: KeystoneRunCharacterResponse,
    val specialization: KeystoneRunSpecializationResponse,
    val race: KeystoneRunRaceResponse,
    @SerialName("equipped_item_level")
    val equippedItemLevel: Int
)

@Serializable
data class KeystoneRunDungeonResponse(val id: Int)

@Serializable
data class KeystoneBestRunResponse(
    @SerialName("keystone_level")
    val keystoneLevel: Int,
    val dungeon: KeystoneRunDungeonResponse,
    @SerialName("is_completed_within_time")
    val isCompletedWithinTime: Boolean,
    val members: List<KeystoneRunMemberResponse>
)

@Serializable
data class GetWowMythicKeystoneSeasonResponse(
    @SerialName("mythic_rating")
    val mythicRating: MythicRatingResponse? = null,
    @SerialName("best_runs")
    val bestRuns: List<KeystoneBestRunResponse> = emptyList()
)