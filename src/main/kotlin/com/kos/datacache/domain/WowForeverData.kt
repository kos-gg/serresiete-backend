package com.kos.datacache.domain

import com.kos.common.OffsetDateTimeSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
data class WowForeverTalent(
    val name: String,
    val spellId: Long,
    val rank: Int,
    val description: String,
    val icon: String?
)

@Serializable
data class WowForeverSpecialization(
    val name: String,
    val points: Int,
    val talents: List<WowForeverTalent>
)

@Serializable
data class WowForeverTalentGroup(
    val active: Boolean,
    val specializations: List<WowForeverSpecialization>
)

@Serializable
data class WowForeverPvp(
    val honorableKills: Int,
    val rank: Int
)

@Serializable
data class WowForeverProfession(
    val id: Long,
    val name: String,
    val skillPoints: Int,
    val maxSkillPoints: Int,
    val icon: String? = null
)

@Serializable
data class WowForeverProfessions(
    val primaries: List<WowForeverProfession>,
    val secondaries: List<WowForeverProfession>
)

@Serializable
@SerialName("wow_forever")
data class WowForeverData(
    val id: Long,
    val name: String,
    val surname: String,
    val region: String,
    val level: Int,
    val averageItemLevel: Int,
    val equippedItemLevel: Int,
    val characterClass: String,
    val race: String,
    val gender: String,
    val faction: String,
    val guild: String?,
    val experience: Int,
    val ruleset: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastLogin: OffsetDateTime,
    val items: List<WowItem>? = null,
    val talentGroups: List<WowForeverTalentGroup>? = null,
    val stats: WowStats? = null,
    val avatar: String? = null,
    val pvp: WowForeverPvp? = null,
    val professions: WowForeverProfessions? = null,
    val appearance: WowAppearance? = null
) : Data {
    fun orElse(cached: WowForeverData?): WowForeverData = copy(
        items = items ?: cached?.items,
        talentGroups = talentGroups ?: cached?.talentGroups,
        stats = stats ?: cached?.stats,
        avatar = avatar ?: cached?.avatar,
        pvp = pvp ?: cached?.pvp,
        professions = professions ?: cached?.professions,
        appearance = appearance ?: cached?.appearance
    )
}
