package com.kos.clients.wowhead

import arrow.core.Either
import com.kos.clients.ClientError

data class WowheadItemDisplay(val displayId: Long, val inventoryType: Int)

interface WowheadClient {
    suspend fun getForeverItemLevel(id: Long): Either<ClientError, Int>
    suspend fun getItemDisplay(environment: String, id: Long): Either<ClientError, WowheadItemDisplay>
}
