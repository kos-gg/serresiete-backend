package com.kos.views

import arrow.core.Either
import com.kos.common.OffsetDateTimeSerializer
import com.kos.common.error.InvalidGameType
import com.kos.datacache.domain.Data
import com.kos.entities.domain.*
import com.kos.entities.groups.Group
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
enum class Game {
    WOW {
        override fun toString(): String = "wow"
    },
    LOL {
        override fun toString(): String = "lol"
    },
    WOW_CLASSIC {
        override fun toString(): String = "wow_classic"
    },
    WOW_FOREVER {
        override fun toString(): String = "wow_forever"
    };

    companion object {
        fun fromString(value: String): Either<InvalidGameType, Game> = when (value) {
            "wow" -> Either.Right(WOW)
            "lol" -> Either.Right(LOL)
            "wow_classic" -> Either.Right(WOW_CLASSIC)
            "wow_forever" -> Either.Right(WOW_FOREVER)
            else -> Either.Left(InvalidGameType(value))
        }
    }
}

@Serializable
sealed interface ViewExtraArguments

@Serializable
@SerialName("wow")
data class WowExtraArguments(
    val isGuild: Boolean
) : ViewExtraArguments

@Serializable
@SerialName("wow_classic")
data class WowClassicExtraArguments(
    val mode: WowClassicMode,
    val isGuild: Boolean = false
) : ViewExtraArguments

val ViewExtraArguments?.isGuild: Boolean
    get() = when (this) {
        is WowExtraArguments -> isGuild
        is WowClassicExtraArguments -> isGuild
        null -> false
    }

val ViewExtraArguments?.classicMode: WowClassicMode?
    get() = (this as? WowClassicExtraArguments)?.mode

val ViewExtraArguments?.hasClassicMode: Boolean
    get() = this is WowClassicExtraArguments && mode.isClassic

fun List<WithAlias<EntityRequest>>.inModeOf(extraArguments: ViewExtraArguments?): List<WithAlias<EntityRequest>> =
    extraArguments.classicMode?.let { mode -> map { it.value.inClassicMode(mode).withAlias(it.alias) } } ?: this

@Serializable
data class GetViewsResponse(val metadata: ViewMetadata? = null, val records: List<SimpleView>)

@Serializable
data class ViewMetadata(val totalCount: Int?)

data class GetViewsQuery(
    val game: Game?,
    val featured: Boolean,
    val page: Int?,
    val limit: Int?,
    val includeMetadata: Boolean,
    val followed: Boolean = false
)

@Serializable
data class SimpleView(
    val id: String,
    val name: String,
    val owners: List<String>,
    val published: Boolean,
    val entitiesIds: List<Long>,
    val game: Game,
    val featured: Boolean,
    val extraArguments: ViewExtraArguments? = null,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastSyncedAt: OffsetDateTime? = null
)

@Serializable
data class View(
    val id: String,
    val name: String,
    val owners: List<String>,
    val published: Boolean,
    val entities: List<EntityWithAlias>,
    val game: Game,
    val featured: Boolean,
    val extraArguments: ViewExtraArguments? = null,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastSyncedAt: OffsetDateTime? = null
)

data class ViewInvitation(
    val viewId: String,
    val tokenHash: String,
    val createdBy: String,
    val expiresAt: OffsetDateTime
)

@Serializable
data class ViewInvitationResponse(
    val token: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val expiresAt: OffsetDateTime
)

@Serializable
data class AcceptInvitationRequest(val token: String)

//TODO: We need to decode/encode the entity request based on Game.
//TODO: Right now we are using the type discriminator and that's cringe as fuck.
@Serializable
data class ViewRequest(
    val name: String,
    val published: Boolean,
    val entities: List<WithAlias<EntityRequest>>,
    val game: Game,
    val featured: Boolean,
    val extraArguments: ViewExtraArguments? = null
)

@Serializable
data class ViewPatchRequest(
    val name: String? = null,
    val published: Boolean? = null,
    val entities: List<WithAlias<EntityRequest>>? = null,
    val game: Game,
    val featured: Boolean? = null
)

val ViewRequest.isGuild: Boolean
    get() = game != Game.LOL && extraArguments.isGuild

val View.isGuild: Boolean
    get() = game != Game.LOL && extraArguments.isGuild

val SimpleView.isGuild: Boolean
    get() = game != Game.LOL && extraArguments.isGuild

const val MAX_ALIAS_LENGTH = 48

fun WithAlias<*>.hasValidAlias(): Boolean = (alias?.length ?: 0) <= MAX_ALIAS_LENGTH

private fun WithAlias<EntityRequest>.normalized(): WithAlias<EntityRequest> =
    value.normalized().withAlias(alias?.trim()?.ifBlank { null })

fun ViewRequest.normalized(): ViewRequest = copy(entities = entities.map { it.normalized() })

fun ViewPatchRequest.normalized(): ViewPatchRequest = copy(entities = entities?.map { it.normalized() })

@Serializable
sealed interface ViewResult {
    val isSuccess: Boolean
}

@Serializable
data class ViewModified(
    val viewId: String,
    val name: String,
    val published: Boolean,
    val entities: List<Long>,
    val featured: Boolean
) :
    ViewResult {
    override val isSuccess: Boolean = true
}

@Serializable
data class ViewPatched(
    val viewId: String,
    val name: String?,
    val published: Boolean?,
    val entities: List<Long>?,
    val featured: Boolean?
) :
    ViewResult {
    override val isSuccess: Boolean = true
}

@Serializable
data class ViewData(
    val viewName: String,
    val group: Group?,
    val data: List<WithAlias<Data>>,
    val extraArguments: ViewExtraArguments? = null
)

@Serializable
data class ViewEntity(val entityId: Long, val viewId: String, val alias: String?)

typealias entityIdWithAlias = Pair<Long, String?>