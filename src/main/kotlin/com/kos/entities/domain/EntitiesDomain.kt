package com.kos.entities.domain

import com.kos.common.OffsetDateTimeSerializer
import com.kos.datacache.domain.Data
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupLookup
import com.kos.eventsourcing.events.Operation
import com.kos.views.Game
import kotlinx.serialization.*
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.*
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import java.time.OffsetDateTime

@Serializable(with = WithAliasSerializer::class)
data class WithAlias<T>(
    val value: T,
    val alias: String?
)

@Serializable
sealed interface Entity {
    val id: Long
    val name: String
    fun toRequest(): EntityRequest
}

@Polymorphic
@Serializable
sealed interface EntityRequest {
    val name: String
    val alias: String?
    fun same(other: Entity): Boolean
    fun toResponse(): EntityResponse
}

val entityRequestSerializersModule = SerializersModule {
    polymorphic(EntityRequest::class) {
        subclass(WowEntityRequest::class, WowEntityRequest.serializer())
        subclass(WowForeverEntityRequest::class, WowForeverEntityRequest.serializer())
        subclass(LolEntityRequest::class, LolEntityRequest.serializer())
    }
}

fun EntityRequest.belongsTo(game: Game): Boolean = when (game) {
    Game.WOW, Game.WOW_CLASSIC -> this is WowEntityRequest
    Game.LOL -> this is LolEntityRequest
    Game.WOW_FOREVER -> this is WowForeverEntityRequest
}

private val blizzardRegions = setOf("eu", "us", "kr", "tw")

fun isBlizzardRegion(region: String): Boolean = region.lowercase() in blizzardRegions

fun EntityRequest.hasValidRegion(): Boolean = when (this) {
    is WowEntityRequest -> isBlizzardRegion(region)
    is WowForeverEntityRequest -> isBlizzardRegion(region)
    is LolEntityRequest -> true
}

fun EntityRequest.missesSurname(): Boolean = this is WowForeverEntityRequest && surname.isBlank()

fun EntityRequest.missesMode(game: Game): Boolean =
    game == Game.WOW_CLASSIC && this is WowEntityRequest && !mode.isClassic

fun EntityRequest.hasSurname(): Boolean = this is WowForeverEntityRequest && surname.isNotBlank()

const val MAX_ALIAS_LENGTH = 48

fun EntityRequest.hasValidAlias(): Boolean = (alias?.length ?: 0) <= MAX_ALIAS_LENGTH

private fun String?.trimmedOrNull(): String? = this?.trim()?.ifBlank { null }

fun EntityRequest.normalized(): EntityRequest = when (this) {
    is WowEntityRequest -> copy(name = name.lowercase(), alias = alias.trimmedOrNull())
    is WowForeverEntityRequest ->
        copy(name = name.lowercase(), surname = surname.lowercase(), alias = alias.trimmedOrNull())

    is LolEntityRequest -> copy(alias = alias.trimmedOrNull())
}

@Serializable(with = EntityResponseSerializer::class)
sealed interface EntityResponse {
    val name: String
}

sealed interface InsertEntityRequest {
    val name: String
    fun toEntity(id: Long): Entity
    fun same(other: Entity): Boolean
    fun toRequest(): EntityRequest
}

typealias EntityWithAlias = WithAlias<Entity>

fun <T> T.withAlias(alias: String?): WithAlias<T> = WithAlias(this, alias)

@Serializable
data class EntityDataResponse(val data: Data?, val operation: Operation?)

@Serializable
data class EntitiesExistRequest(
    val entities: List<EntityRequest>,
    val game: Game
)

fun EntitiesExistRequest.normalized(): EntitiesExistRequest = copy(entities = entities.map { it.normalized() })

@Serializable
data class EntitiesExistResponse(
    val exist: List<EntityResponse>,
    val nonExisting: List<EntityResponse>,
    val unchecked: List<EntityResponse>
)

@Deprecated("POST /api/entities/exists/guild is replaced by POST /api/entities/groups/exists", ReplaceWith("GroupExistsRequest"))
@Serializable
data class GuildExistsRequest(
    val name: String,
    val region: String,
    val realm: String? = null,
    val game: Game = Game.WOW,
    val mode: WowClassicMode? = null
)

@Deprecated("POST /api/entities/exists/guild is replaced by POST /api/entities/groups/exists")
fun GuildExistsRequest.normalized(): GuildExistsRequest = copy(name = name.lowercase())

@Deprecated("POST /api/entities/exists/guild is replaced by POST /api/entities/groups/exists", ReplaceWith("GroupExistsResponse"))
@Serializable
data class GuildExistsResponse(
    val guild: Group?,
    val viewId: String?
)

@Deprecated("POST /api/entities/exists/guild is replaced by POST /api/entities/groups/exists", ReplaceWith("toGroupExistsResponse()"))
fun GroupLookup.toGuildExistsResponse(): GuildExistsResponse = when (this) {
    is GroupLookup.Tracked -> GuildExistsResponse(group, viewId)
    is GroupLookup.Untracked -> GuildExistsResponse(group, null)
    GroupLookup.Missing -> GuildExistsResponse(null, null)
}

@Serializable
data class GroupExistsRequest(
    val name: String,
    val region: String,
    val realm: String? = null,
    val game: Game,
    val mode: WowClassicMode? = null
)

fun GroupExistsRequest.normalized(): GroupExistsRequest = copy(name = name.lowercase())

@Serializable
data class GroupExistsResponse(
    val group: Group?,
    val viewId: String?
)

fun GroupLookup.toGroupExistsResponse(): GroupExistsResponse = when (this) {
    is GroupLookup.Tracked -> GroupExistsResponse(group, viewId)
    is GroupLookup.Untracked -> GroupExistsResponse(group, null)
    GroupLookup.Missing -> GroupExistsResponse(null, null)
}

@Serializable
data class SyncedEntityResponse(
    val data: Data,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastSyncedAt: OffsetDateTime
)

@Serializable
data class SyncEntityRequest(
    val entity: EntityRequest,
    val game: Game
)

fun SyncEntityRequest.normalized(): SyncEntityRequest = copy(entity = entity.normalized())

const val MIN_SEARCH_LENGTH = 2
const val MAX_SEARCH_RESULTS = 10

@Serializable
data class SearchEntitiesResponse(val records: List<SearchedEntity>)

@Serializable
sealed interface SearchedEntity

@Serializable
@SerialName("wow")
data class SearchedWowEntity(
    val name: String,
    val region: String,
    val realm: String,
    val summary: WowSummary?
) : SearchedEntity

@Serializable
@SerialName("wow_forever")
data class SearchedWowForeverEntity(
    val name: String,
    val surname: String,
    val region: String,
    val summary: WowForeverSummary?
) : SearchedEntity

// Read from the saved WowData, so the names of the fields must match.
@Serializable
data class WowSummary(val `class`: String, val score: Double)

// Read from the saved WowForeverData, so the names of the fields must match.
@Serializable
data class WowForeverSummary(val characterClass: String, val level: Int, val ruleset: String)

data class GetTrackedEntitiesQuery(
    val game: Game,
    val name: String?,
    val page: Int?,
    val limit: Int?,
    val includeMetadata: Boolean
)

@Serializable
data class TrackedEntity(
    val entity: Entity,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val lastCachedAt: OffsetDateTime? = null,
    val views: Int
)

@Serializable
data class TrackedEntitiesMetadata(val totalCount: Int)

@Serializable
data class GetTrackedEntitiesResponse(
    val metadata: TrackedEntitiesMetadata? = null,
    val records: List<TrackedEntity>
)

data class ResolvedEntities(
    val entities: List<Pair<InsertEntityRequest, String?>>,
    val existing: List<Pair<Entity, String?>>,
    val unchecked: List<EntityRequest> = emptyList(),
)

class WithAliasSerializer<T>(private val valueSerializer: KSerializer<T>) : KSerializer<WithAlias<T>> {
    override val descriptor: SerialDescriptor = valueSerializer.descriptor

    override fun serialize(encoder: Encoder, value: WithAlias<T>) {
        val jsonEncoder = encoder as JsonEncoder
        val jsonObject = JsonObject(
            buildMap {
                putAll(jsonEncoder.json.encodeToJsonElement(valueSerializer, value.value).jsonObject)
                put("alias", JsonPrimitive(value.alias))
            }
        )
        jsonEncoder.encodeJsonElement(jsonObject)
    }

    override fun deserialize(decoder: Decoder): WithAlias<T> {
        val jsonDecoder = decoder as JsonDecoder
        val jsonObject = jsonDecoder.decodeJsonElement().jsonObject

        val alias = jsonObject["alias"]?.jsonPrimitive?.contentOrNull
        val entityJson = JsonObject(jsonObject - "alias")

        val value = jsonDecoder.json.decodeFromJsonElement(valueSerializer, entityJson)

        return WithAlias(value, alias)
    }
}

object EntityResponseSerializer : KSerializer<EntityResponse> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("EntityResponse")

    override fun serialize(encoder: Encoder, value: EntityResponse) {
        when (value) {
            is WowEntityResponse -> encoder.encodeSerializableValue(WowEntityResponse.serializer(), value)
            is LolEntityResponse -> encoder.encodeSerializableValue(LolEntityResponse.serializer(), value)
            is WowForeverEntityResponse -> encoder.encodeSerializableValue(WowForeverEntityResponse.serializer(), value)
        }
    }

    override fun deserialize(decoder: Decoder): EntityResponse {
        val jsonDecoder = decoder as JsonDecoder
        val jsonObject = jsonDecoder.decodeJsonElement().jsonObject

        return when {
            "surname" in jsonObject -> jsonDecoder.json.decodeFromJsonElement(
                WowForeverEntityResponse.serializer(),
                jsonObject
            )

            "region" in jsonObject -> jsonDecoder.json.decodeFromJsonElement(WowEntityResponse.serializer(), jsonObject)
            "tag" in jsonObject -> jsonDecoder.json.decodeFromJsonElement(LolEntityResponse.serializer(), jsonObject)
            else -> throw SerializationException("Cannot determine EntityResponse subtype from $jsonObject")
        }
    }
}
