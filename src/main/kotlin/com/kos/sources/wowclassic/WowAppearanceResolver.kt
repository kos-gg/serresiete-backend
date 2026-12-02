package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.wowhead.WowheadClient
import com.kos.clients.wowhead.WowheadItemDisplay
import com.kos.common.DynamicCache
import com.kos.common.WithLogger
import com.kos.datacache.domain.WowAppearance
import com.kos.datacache.domain.WowAppearanceItem

private val slotsWithoutModel = setOf("NECK", "FINGER_1", "FINGER_2", "TRINKET_1", "TRINKET_2")

class WowAppearanceResolver(private val wowheadClient: WowheadClient) : WithLogger("WowAppearanceResolver") {

    suspend fun resolve(
        appearance: WowCharacterAppearance,
        wowheadEnvironment: String,
        cachedAppearance: WowAppearance?,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): WowAppearance {
        val cachedItems = cachedAppearance?.items.orEmpty().associateBy { it.itemId }
        return WowAppearance(
            appearance.raceId,
            appearance.customizations,
            appearance.items.filterNot { it.slot in slotsWithoutModel }.mapNotNull { item ->
                cachedItems[item.itemId]?.copy(slot = item.slot)
                    ?: fetchItemDisplay(wowheadEnvironment, item.itemId, itemDisplayCache)
                        ?.let { WowAppearanceItem(item.itemId, item.slot, it.displayId, it.inventoryType) }
            }
        )
    }

    private suspend fun fetchItemDisplay(
        wowheadEnvironment: String,
        itemId: Long,
        itemDisplayCache: DynamicCache<Either<ClientError, WowheadItemDisplay>>
    ): WowheadItemDisplay? =
        itemDisplayCache.get("$wowheadEnvironment:$itemId") {
            wowheadClient.getItemDisplay(wowheadEnvironment, itemId)
        }
            .onLeft { logger.warn("Leaving $wowheadEnvironment item $itemId out of the appearance: $it") }
            .onRight {
                if (it.displayId == 0L)
                    logger.warn("Leaving $wowheadEnvironment item $itemId out of the appearance, it has no display")
            }
            .getOrNull()
            ?.takeIf { it.displayId > 0 }
}
