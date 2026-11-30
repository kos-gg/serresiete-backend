package com.kos.sources.wowclassic

import com.kos.common.WithLogger
import com.kos.datacache.domain.Data
import com.kos.datacache.domain.WowClassicCharacterData
import com.kos.datacache.domain.WowClassicData
import com.kos.datacache.repository.DataCacheRepository
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class WowClassicCachedData(
    private val dataCacheRepository: DataCacheRepository
) : WithLogger("WowClassicCachedData") {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun newest(entityId: Long): WowClassicCharacterData? =
        dataCacheRepository.get(entityId)
            .maxByOrNull { it.inserted }
            ?.let {
                try {
                    json.decodeFromString<Data>(it.data) as? WowClassicCharacterData
                } catch (e: SerializationException) {
                    logger.warn(
                        "Couldn't deserialize entity $entityId while trying to obtain newest cached record.\n${e.message}"
                    )
                    null
                }
            }

    suspend fun isDead(entityId: Long): Boolean = (newest(entityId) as? WowClassicData)?.isDead == true
}
