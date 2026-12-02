package com.kos.clients.wowhead

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.fetchFromApi
import com.kos.clients.json
import com.kos.common.WithLogger
import io.ktor.client.*
import io.ktor.client.request.*
import kotlinx.serialization.Serializable

@Serializable
data class WowheadTooltipResponse(val tooltip: String)

private val itemLevelInTooltip = Regex("<!--ilvl-->(\\d+)")

class WowheadHttpClient(private val client: HttpClient) : WowheadClient, WithLogger("wowheadClient") {

    override suspend fun getForeverItemLevel(id: Long): Either<ClientError, Int> {
        logger.debug("getForeverItemLevel for $id")
        return fetchFromApi(parseResponse = { body ->
            val tooltip = json.decodeFromString<WowheadTooltipResponse>(body).tooltip
            itemLevelInTooltip.find(tooltip)?.groupValues?.get(1)?.toInt()
                ?: throw IllegalStateException("Item level not found in wowhead tooltip of item $id")
        }) {
            client.get("https://nether.wowhead.com/forever/tooltip/item/$id")
        }
    }
}
