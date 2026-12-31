package com.kos.datacache

import com.kos.datacache.domain.Data
import com.kos.views.Game
import java.time.OffsetDateTime

data class CachedData(val data: Data, val isTooOld: Boolean, val lastSyncedAt: OffsetDateTime)

data class DataCache(val entityId: Long, val data: String, val inserted: OffsetDateTime, val game: Game) {

    //TODO: Change this depending of source (game)
    fun isTooOld(): Boolean = inserted.plusMinutes(15).isBefore(OffsetDateTime.now())
}
