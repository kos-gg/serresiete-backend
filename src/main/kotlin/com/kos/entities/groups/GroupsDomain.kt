package com.kos.entities.groups

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface Group {
    val name: String
    val externalId: String
    fun toRequest(): EntityRequest
    fun description(): String
}

@Serializable
sealed interface BlizzardGuild : Group {
    val region: String
    val blizzardId: Long
    fun realmOrNull(): String?

    override val externalId: String get() = blizzardId.toString()
    override fun description(): String = "$name (${listOfNotNull(region, realmOrNull()).joinToString("/")})"
}

@Serializable
@SerialName("wow")
data class WowGuild(
    override val name: String,
    val realm: String,
    override val region: String,
    override val blizzardId: Long,
    val mode: WowClassicMode = WowClassicMode.DEFAULT
) : BlizzardGuild {
    override fun realmOrNull(): String = realm
    override fun toRequest(): EntityRequest = WowEntityRequest(name, region, realm, mode = mode)
}

@Serializable
@SerialName("wow_forever")
data class WowForeverGuild(
    override val name: String,
    override val region: String,
    override val blizzardId: Long
) : BlizzardGuild {
    override fun realmOrNull(): String? = null
    override fun toRequest(): EntityRequest = WowForeverEntityRequest(name = name, region = region)
}

sealed interface GroupLookup {
    data class Tracked(val group: Group, val viewId: String) : GroupLookup
    data class Untracked(val group: Group) : GroupLookup
    data object Missing : GroupLookup
}
