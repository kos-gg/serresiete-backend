package com.kos.entities

import com.kos.clients.ClientError
import com.kos.entities.groups.Group

sealed class PartialFailure {
    abstract fun error(): String
}

data class ThirdPartyCallFailed(
    val entityId: Long,
    val cause: ClientError
) : PartialFailure() {
    override fun error(): String = "Entity $entityId: $cause"
}

data class GroupUpdateFailed(
    val group: Group,
    val cause: Throwable
) : PartialFailure() {
    override fun error(): String =
        "Couldn't update group ${group.description()}: ${cause.stackTraceToString()}"
}
