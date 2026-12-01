package com.kos.operations

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.NotFound
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.eventsourcing.events.OperationEvent

class OperationsController(private val operationsService: OperationsService) {

    suspend fun getOperationStatus(
        client: String?,
        operationId: String,
        activities: Set<Activity>
    ): Either<ControllerError, OperationStatus> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                val canSeeAny = activities.contains(Activities.getAnyOperationStatus)
                if (!canSeeAny && !activities.contains(Activities.getOperationStatus))
                    return Either.Left(NotEnoughPermissions(client))
                val owner = if (canSeeAny) null else client
                when (val status = operationsService.getOperationStatus(operationId, owner)) {
                    null -> Either.Left(NotFound(operationId))
                    else -> Either.Right(status)
                }
            }
        }
    }

    suspend fun getOperations(
        client: String?,
        activities: Set<Activity>,
        query: GetOperationsQuery
    ): Either<ControllerError, GetOperationsResponse> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getOperations)) Either.Right(operationsService.getOperations(query))
                else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun getOperationEvents(
        client: String?,
        operationId: String,
        activities: Set<Activity>
    ): Either<ControllerError, List<OperationEvent>> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (!activities.contains(Activities.getOperations)) return Either.Left(NotEnoughPermissions(client))
                val events = operationsService.getOperationEvents(operationId)
                if (events.isEmpty()) Either.Left(NotFound(operationId)) else Either.Right(events)
            }
        }
    }
}
