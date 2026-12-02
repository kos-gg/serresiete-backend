package com.kos.sources.wowclassic

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import arrow.core.raise.recover
import arrow.fx.coroutines.parMapUnordered
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.wowhead.WowheadClient
import com.kos.clients.wowhead.WowheadItemDisplay
import com.kos.common.DynamicCache
import com.kos.common.WithLogger
import com.kos.datacache.DataCache
import com.kos.datacache.domain.*
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.PartialFailure
import com.kos.entities.ThirdPartyCallFailed
import com.kos.entities.domain.Entity
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.classicMode
import com.kos.entities.sync.EntitySynchronizer
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.views.Game
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import java.time.Duration
import java.time.OffsetDateTime
import com.kos.entities.domain.WowCharacter

class WowClassicEntitySynchronizer(
    private val dataCacheRepository: DataCacheRepository,
    private val blizzardClient: BlizzardClient,
    private val wowItemsDatabaseRepository: WowItemsDatabaseRepository,
    wowheadClient: WowheadClient,
    private val concurrency: Int = 10,
) : EntitySynchronizer, WithLogger("WowClassicEntitySynchronizer") {

    override val game: Game = Game.WOW_CLASSIC
    private val cachedData = WowClassicCachedData(dataCacheRepository)
    private val appearanceResolver = WowAppearanceResolver(wowheadClient)
    override val json: Json = Json {
        serializersModule = SerializersModule {
            polymorphic(Data::class) {
                subclass(WowClassicData::class, WowClassicData.serializer())
            }
        }
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    override suspend fun synchronize(entities: List<Entity>): List<PartialFailure> =
        coroutineScope {
            val wowEntities = entities.filterIsInstance<WowEntity>()

            val dataChannel = Channel<DataCache>()
            val errorChannel = Channel<PartialFailure>()
            val errors = mutableListOf<PartialFailure>()
            val itemDisplayCache = DynamicCache<Either<ClientError, WowheadItemDisplay>>()

            val errorsCollector = launch {
                errorChannel.consumeAsFlow()
                    .collect {
                        errors.add(it)
                    }
            }

            val dataCollector = launch {
                dataChannel.consumeAsFlow()
                    .buffer(50)
                    .collect {
                        dataCacheRepository.insert(listOf(it))
                        logger.info("Cached entity ${it.entityId}")
                    }
            }

            val start = OffsetDateTime.now()
            val cached = wowEntities
                .asFlow()
                .parMapUnordered(concurrency) { entity ->
                    synchronizeWowClassicEntity(entity, itemDisplayCache).mapLeft { ThirdPartyCallFailed(entity.id, it) }
                }
                .fold(0) { cached, result ->
                    result.fold(
                        ifLeft = {
                            errorChannel.send(it)
                            cached
                        },
                        ifRight = { data ->
                            data?.let {
                                dataChannel.send(it)
                                cached + 1
                            } ?: cached
                        }
                    )
                }

            errorChannel.close()
            dataChannel.close()

            errorsCollector.join()
            dataCollector.join()

            logger.info(
                "Finished caching Wow HC entities: $cached cached, " +
                        "${wowEntities.size - cached - errors.size} skipped (dead, or gone without data to mark as dead), " +
                        "${errors.size} failed in ${Duration.between(start, OffsetDateTime.now()).toSeconds()}s"
            )

            errors
        }

    private suspend fun synchronizeWowClassicEntity(
        entity: WowEntity,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): Either<ClientError, DataCache?> {
        val newestCachedData = cachedData.newest(entity.id)
        return when (entity.classicMode) {
            WowClassicMode.ERA_HARDCORE -> synchronizeHardcoreCharacter(entity, newestCachedData, itemDisplayCache)
            else -> either {
                val character = getProfile(entity).bind()
                fetchClassicData(entity, character, newestCachedData, itemDisplayCache).bind().toDataCache(entity)
            }
        }
    }

    private suspend fun getProfile(entity: WowEntity): Either<ClientError, WowCharacter> =
        blizzardClient.getClassicProfile(entity.classicMode, entity.region, entity.realm, entity.name)

    private suspend fun synchronizeHardcoreCharacter(
        entity: WowEntity,
        newestCachedData: WowClassicData?,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): Either<ClientError, DataCache?> =
        if (newestCachedData?.isDead == true) Either.Right(null)
        else either {
            val classicData = when (val lookup = lookUpHardcoreCharacter(entity).bind()) {
                is HardcoreCharacterLookup.Found ->
                    fetchClassicData(entity, lookup.character, newestCachedData, itemDisplayCache).bind()
                HardcoreCharacterLookup.Gone -> markAsDead(entity, newestCachedData)
            }
            classicData?.toDataCache(entity)
        }

    private suspend fun lookUpHardcoreCharacter(entity: WowEntity): Either<ClientError, HardcoreCharacterLookup> =
        either {
            val status = blizzardClient
                .getClassicCharacterStatus(entity.classicMode, entity.region, entity.realm, entity.name)
                .getOrElse { if (it is NotFound) null else raise(it) }

            if (status != null && (status.id != entity.blizzardId || !status.isValid)) HardcoreCharacterLookup.Gone
            else {
                val character = getProfile(entity)
                    .getOrElse { if (it is NotFound) null else raise(it) }

                when {
                    status != null && character != null -> HardcoreCharacterLookup.Found(character)
                    status == null && character == null -> HardcoreCharacterLookup.Gone
                    else -> raise(NotFound)
                }
            }
        }

    private fun markAsDead(entity: WowEntity, newestCachedData: WowClassicData?): WowClassicData? =
        newestCachedData?.copy(isDead = true) ?: run {
            logger.warn(
                "Character ${entity.name} (${entity.region}/${entity.realm}, id ${entity.id}) is gone from Blizzard " +
                    "but has no cached data to mark as dead, leaving it untouched"
            )
            null
        }

    private suspend fun fetchClassicData(
        entity: WowEntity,
        character: WowCharacter,
        newestCachedData: WowClassicData?,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): Either<ClientError, WowClassicData> = either {
        val avatar = blizzardClient.getCharacterMedia(
            entity.classicMode,
            entity.region,
            entity.realm,
            entity.name
        ).bind()

        val equippedItems = blizzardClient.getCharacterEquipment(
            entity.classicMode,
            entity.region,
            entity.realm,
            entity.name
        ).bind()

        val stats = blizzardClient.getCharacterStats(
            entity.classicMode,
            entity.region,
            entity.realm,
            entity.name
        ).bind()

        val specializations = blizzardClient.getCharacterSpecializations(
            entity.classicMode,
            entity.region,
            entity.realm,
            entity.name
        ).bind()

        character.toWowClassicData(
            entity.region,
            avatar,
            fetchItems(entity, equippedItems, newestCachedData).bind(),
            stats,
            WowTalents(specializations),
            fetchAppearance(entity, newestCachedData, itemDisplayCache)
        )
    }

    private suspend fun fetchAppearance(
        entity: WowEntity,
        newestCachedData: WowClassicData?,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): WowAppearance? =
        blizzardClient.getCharacterAppearance(entity.classicMode, entity.region, entity.realm, entity.name)
            .onLeft { logger.warn("Couldn't fetch appearance of wow classic entity ${entity.id}, keeping the cached one: $it") }
            .map {
                appearanceResolver.resolve(
                    it,
                    entity.classicMode.wowheadEnvironment,
                    newestCachedData?.appearance,
                    itemDisplayCache
                )
            }
            .getOrElse { newestCachedData?.appearance }

    private val WowClassicMode.wowheadEnvironment: String
        get() = if (this == WowClassicMode.ANNIVERSARY) "tbc" else "classic"

    private suspend fun fetchItems(
        entity: WowEntity,
        equippedItems: List<WowEquippedItemRef>,
        newestCachedData: WowClassicData?
    ): Either<ClientError, List<WowItem>> = either {
        val existentItemsAndItemsToRequest =
            getExistentItemsAndItemsToRequest(newestCachedData, equippedItems)

        //TODO: BRING BACK RETRY WHEN IT PERFORMS BETTER.
        val newItemsWithIcons =
            getNewItemsWithIcons(existentItemsAndItemsToRequest, entity).bindAll()

        existentItemsAndItemsToRequest.first + newItemsWithIcons
    }

    private fun Data.toDataCache(entity: WowEntity): DataCache =
        DataCache(entity.id, json.encodeToString<Data>(this), OffsetDateTime.now(), Game.WOW_CLASSIC)

    private suspend fun getNewItemsWithIcons(
        existentItemsAndItemsToRequest: Pair<List<WowItem>, List<WowEquippedItemRef>>,
        wowEntity: WowEntity
    ): List<Either<ClientError, WowItem>> =
        existentItemsAndItemsToRequest.second.map { equippedItem ->
            either {
                val item = recover({
                    blizzardClient.getItem(wowEntity.classicMode, wowEntity.region, equippedItem.itemId).bind()
                }) { blizzardError ->
                    wowItemsDatabaseRepository.getItem(equippedItem.itemId) ?: raise(blizzardError)
                }

                val icon = blizzardClient.getItemMedia(wowEntity.classicMode, wowEntity.region, equippedItem.itemId)
                    .getOrElse { wowItemsDatabaseRepository.getItemMedia(equippedItem.itemId) }

                item.toWowItem(equippedItem, icon)
            }
        }

    private fun getExistentItemsAndItemsToRequest(
        newestDataCacheEntry: WowClassicData?,
        equippedItems: List<WowEquippedItemRef>
    ): Pair<List<WowItem>, List<WowEquippedItemRef>> {
        val cachedItems = newestDataCacheEntry?.items.orEmpty().associateBy { it.id }
        return equippedItems.mapNotNull { cachedItems[it.itemId] } to equippedItems.filter { it.itemId !in cachedItems }
    }
}
