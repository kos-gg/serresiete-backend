package com.kos.clients.wowhead

import arrow.core.Either
import com.kos.clients.ClientError

interface WowheadClient {
    suspend fun getForeverItemLevel(id: Long): Either<ClientError, Int>
}
