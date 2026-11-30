package com.kos.datacache.domain

import com.kos.common.OffsetDateTimeSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
data class WowMopStats(
    val health: Int,
    val resource: WowResource,
    val strength: Int,
    val agility: Int,
    val intellect: Int,
    val stamina: Int,
    val spirit: Int,
    val mastery: Double,
    val meleeCrit: Double,
    val meleeHaste: Double,
    val rangedCrit: Double,
    val rangedHaste: Double,
    val spellCrit: Double,
    val spellHaste: Double,
    val dodge: Double,
    val parry: Double,
    val block: Double,
    val armor: Int,
    val bonusArmor: Int,
    val attackPower: Int,
    val spellPower: Double,
    val spellPenetration: Double,
    val manaRegen: Double,
    val manaRegenCombat: Double,
    val mainHandStats: WowWeaponStats,
    val offHandStats: WowWeaponStats
)

@Serializable
data class WowMopTalent(val id: Long, val name: String)

@Serializable
data class WowMopGlyph(val id: Long, val name: String)

@Serializable
data class WowMopSpecialization(
    val name: String,
    val talents: List<WowMopTalent>,
    val glyphs: List<WowMopGlyph>
)

@Serializable
data class WowMopTalents(
    val activeSpecialization: String?,
    val specializations: List<WowMopSpecialization>
)

@Serializable
@SerialName("wow_classic_progression")
data class WowClassicProgressionData(
    val id: Long,
    val name: String,
    val level: Int,
    val averageItemLevel: Int,
    val equippedItemLevel: Int,
    val characterClass: String,
    val race: String,
    val gender: String,
    val realm: String,
    val region: String,
    val guild: String?,
    val experience: Int,
    override val items: List<WowItem>,
    val faction: String,
    val avatar: String?,
    val stats: WowMopStats,
    val talents: WowMopTalents,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastLogin: OffsetDateTime
) : WowClassicCharacterData
