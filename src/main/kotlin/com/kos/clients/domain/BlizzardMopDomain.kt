package com.kos.clients.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GetMopCharacterStatsResponse(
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
    @Serializable(with = EffectiveExtractorSerializer::class)
    val spirit: Int,
    @Serializable(with = ValueExtractorSerializer::class)
    val mastery: Double,
    @SerialName("melee_crit")
    @Serializable(with = ValueExtractorSerializer::class)
    val meleeCrit: Double,
    @SerialName("melee_haste")
    @Serializable(with = ValueExtractorSerializer::class)
    val meleeHaste: Double,
    @SerialName("ranged_crit")
    @Serializable(with = ValueExtractorSerializer::class)
    val rangedCrit: Double,
    @SerialName("ranged_haste")
    @Serializable(with = ValueExtractorSerializer::class)
    val rangedHaste: Double,
    @SerialName("spell_crit")
    @Serializable(with = ValueExtractorSerializer::class)
    val spellCrit: Double,
    @SerialName("spell_haste")
    @Serializable(with = ValueExtractorSerializer::class)
    val spellHaste: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    val dodge: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    val parry: Double,
    @Serializable(with = ValueExtractorSerializer::class)
    val block: Double,
    @Serializable(with = EffectiveExtractorSerializer::class)
    val armor: Int,
    @SerialName("bonus_armor")
    val bonusArmor: Int,
    @SerialName("attack_power")
    val attackPower: Int,
    @SerialName("spell_power")
    val spellPower: Double,
    @SerialName("spell_penetration")
    val spellPenetration: Double,
    @SerialName("mana_regen")
    val manaRegen: Double,
    @SerialName("mana_regen_combat")
    val manaRegenCombat: Double,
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
    val offHandDps: Double
)

@Serializable
data class MopReferenceResponse(val id: Long, val name: String)

@Serializable
data class MopTalentResponse(val talent: MopReferenceResponse)

@Serializable
data class MopSpecializationResponse(
    val specialization: MopReferenceResponse,
    val talents: List<MopTalentResponse> = emptyList()
)

@Serializable
data class MopSpecializationGroupResponse(
    @SerialName("is_active")
    val isActive: Boolean,
    val glyphs: List<MopReferenceResponse> = emptyList()
)

@Serializable
data class GetMopSpecializationsResponse(
    val specializations: List<MopSpecializationResponse> = emptyList(),
    @SerialName("active_specialization")
    val activeSpecialization: MopReferenceResponse? = null,
    @SerialName("specialization_groups")
    val specializationGroups: List<MopSpecializationGroupResponse> = emptyList()
)

@Serializable
data class MopEnchantmentResponse(
    @SerialName("display_string")
    val displayString: String? = null
)

@Serializable
data class MopEquippedItemResponse(
    val item: WowItemId,
    val slot: WowItemSlot,
    val enchantments: List<MopEnchantmentResponse> = emptyList()
)

@Serializable
data class GetMopEquipmentResponse(
    @SerialName("equipped_items")
    val equippedItems: List<MopEquippedItemResponse>
)
