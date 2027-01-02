package com.kos.datacache

import com.kos.common.WithLogger
import com.kos.datacache.domain.Data
import com.kos.datacache.domain.LolData
import com.kos.datacache.domain.WowData
import com.kos.datacache.domain.WowForeverData
import com.kos.datacache.domain.WowClassicData
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.domain.WithAlias
import com.kos.entities.domain.withAlias
import com.kos.views.Game
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic

data class DataCacheService(
    private val dataCacheRepository: DataCacheRepository
) : WithLogger("DataCacheService") {

    private val ttl: Long = 24
    private val json = Json {
        serializersModule = SerializersModule {
            polymorphic(Data::class) {
                subclass(WowData::class, WowData.serializer())
                subclass(LolData::class, LolData.serializer())
                subclass(WowClassicData::class, WowClassicData.serializer())
                subclass(WowForeverData::class, WowForeverData.serializer())
            }
        }
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    suspend fun get(entityId: Long): List<DataCache> = dataCacheRepository.get(entityId)
    suspend fun getData(entitiesIds: List<WithAlias<Long>>, oldFirst: Boolean): List<WithAlias<Data>> {
        val comparator: (List<DataCache>) -> DataCache? = if (oldFirst) {
            { it.minByOrNull { dc -> dc.inserted } }
        } else {
            { it.maxByOrNull { dc -> dc.inserted } }
        }

        return entitiesIds.mapNotNull { id ->
            comparator(get(id.value))?.let { dataCache -> parseData(dataCache).withAlias(id.alias) }
        }
    }

    suspend fun clearExpired(game: Game?, keepLastRecord: Boolean): Int =
        dataCacheRepository.deleteExpiredRecord(ttl, game, keepLastRecord)

    suspend fun clearCache(game: Game?): Int =
        dataCacheRepository.clearRecords(game)

    suspend fun deleteByEntity(entityId: Long, game: Game): Int =
        dataCacheRepository.deleteByEntity(entityId, game)

    suspend fun getLatest(entityId: Long): CachedData? =
        get(entityId).maxByOrNull { it.inserted }?.let { CachedData(parseData(it), it.isTooOld(), it.inserted) }

    // Reads only the fields of T from the latest data of each entity. Entities without data, or with data that can't be
    // read, are left out.
    suspend fun <T : Any> getLatestAs(
        entityIds: List<Long>,
        game: Game,
        deserializer: DeserializationStrategy<T>
    ): Map<Long, T> =
        dataCacheRepository.getLatest(entityIds, game).mapNotNull { dataCache ->
            try {
                dataCache.entityId to json.decodeFromString(deserializer, dataCache.data)
            } catch (e: SerializationException) {
                logger.warn("Couldn't read the saved data of entity ${dataCache.entityId}: ${e.message}")
                null
            }
        }.toMap()

    private fun parseData(dataCache: DataCache): Data = json.decodeFromString<Data>(dataCache.data)
}