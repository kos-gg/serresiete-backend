package com.kos.entities.groups

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.views.Game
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
    override val blizzardId: Long
) : BlizzardGuild {
    override fun realmOrNull(): String = realm
    override fun toRequest(): EntityRequest = WowEntityRequest(name, region, realm)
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

@Serializable
data class GuildExistsRequest(
    val name: String,
    val region: String,
    val realm: String? = null,
    val game: Game = Game.WOW
)

fun GuildExistsRequest.normalized(): GuildExistsRequest = copy(name = name.lowercase())

@Serializable
data class GuildExistsResponse(
    val guild: Group?,
    val viewId: String?
)
