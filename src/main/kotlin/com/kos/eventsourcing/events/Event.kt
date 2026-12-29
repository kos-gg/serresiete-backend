package com.kos.eventsourcing.events

import com.kos.common.OffsetDateTimeSerializer
import com.kos.entities.domain.EntityRequest
import com.kos.views.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.time.OffsetDateTime

enum class EventType {
    VIEW_TO_BE_CREATED {
        override fun toString(): String = "viewToBeCreated"
    },
    VIEW_TO_BE_EDITED {
        override fun toString(): String = "viewToBeEdited"
    },
    VIEW_TO_BE_PATCHED {
        override fun toString(): String = "viewToBePatched"
    },
    VIEW_CREATED {
        override fun toString(): String = "viewCreated"
    },
    VIEW_EDITED {
        override fun toString(): String = "viewEdited"
    },
    VIEW_PATCHED {
        override fun toString(): String = "viewPatched"
    },
    VIEW_TO_BE_DELETED {
        override fun toString(): String = "viewToBeDeleted"
    },
    VIEW_DELETED {
        override fun toString(): String = "viewDeleted"
    },
    VIEW_OWNER_TO_BE_JOINED {
        override fun toString(): String = "viewOwnerToBeJoined"
    },
    VIEW_OWNER_JOINED {
        override fun toString(): String = "viewOwnerJoined"
    },
    VIEW_OWNER_TO_BE_LEFT {
        override fun toString(): String = "viewOwnerToBeLeft"
    },
    VIEW_OWNER_LEFT {
        override fun toString(): String = "viewOwnerLeft"
    },
    REQUEST_TO_BE_SYNCED {
        override fun toString(): String = "requestToBeSynced"
    },
    OPERATION_FAILED {
        override fun toString(): String = "operationFailed"
    },
    VIEW_SYNC_COMPLETED {
        override fun toString(): String = "viewSyncCompleted"
    },
    ENTITY_SYNC_COMPLETED {
        override fun toString(): String = "entitySyncCompleted"
    },
    REGISTRATION_APPROVED {
        override fun toString(): String = "registrationApproved"
    },
    REGISTRATION_LINK_SENT {
        override fun toString(): String = "registrationLinkSent"
    },
    PASSWORD_RESET_REQUESTED {
        override fun toString(): String = "passwordResetRequested"
    },
    PASSWORD_RESET_LINK_SENT {
        override fun toString(): String = "passwordResetLinkSent"
    };

    companion object {
        fun fromString(string: String): EventType {
            return when (string) {
                "viewToBeCreated" -> VIEW_TO_BE_CREATED
                "viewToBeEdited" -> VIEW_TO_BE_EDITED
                "viewToBePatched" -> VIEW_TO_BE_PATCHED
                "viewCreated" -> VIEW_CREATED
                "viewEdited" -> VIEW_EDITED
                "viewPatched" -> VIEW_PATCHED
                "viewToBeDeleted" -> VIEW_TO_BE_DELETED
                "viewDeleted" -> VIEW_DELETED
                "viewOwnerToBeJoined" -> VIEW_OWNER_TO_BE_JOINED
                "viewOwnerJoined" -> VIEW_OWNER_JOINED
                "viewOwnerToBeLeft" -> VIEW_OWNER_TO_BE_LEFT
                "viewOwnerLeft" -> VIEW_OWNER_LEFT
                "requestToBeSynced" -> REQUEST_TO_BE_SYNCED
                "operationFailed" -> OPERATION_FAILED
                "viewSyncCompleted" -> VIEW_SYNC_COMPLETED
                "entitySyncCompleted" -> ENTITY_SYNC_COMPLETED
                "registrationApproved" -> REGISTRATION_APPROVED
                "registrationLinkSent" -> REGISTRATION_LINK_SENT
                "passwordResetRequested" -> PASSWORD_RESET_REQUESTED
                "passwordResetLinkSent" -> PASSWORD_RESET_LINK_SENT
                else -> throw IllegalArgumentException("error parsing EventType: $string")
            }
        }
    }
}

sealed interface EventData {
    val eventType: EventType
}

sealed interface ViewSyncTriggerEvent : EventData {
    val id: String
    val entities: List<Long>?
    val game: Game
    val unchecked: List<EntityRequest>
}

@Serializable
data class ViewToBeCreatedEvent(
    val id: String,
    val name: String,
    val published: Boolean,
    val entities: List<EntityRequest>,
    val game: Game,
    val owner: String,
    val featured: Boolean,
    val extraArguments: ViewExtraArguments?
) : EventData {
    override val eventType: EventType = EventType.VIEW_TO_BE_CREATED
}

@Serializable
data class ViewToBeEditedEvent(
    val id: String,
    val name: String,
    val published: Boolean,
    val entities: List<EntityRequest>,
    val game: Game,
    val featured: Boolean
) : EventData {
    override val eventType: EventType = EventType.VIEW_TO_BE_EDITED
}

@Serializable
data class ViewToBePatchedEvent(
    val id: String,
    val name: String?,
    val published: Boolean?,
    val entities: List<EntityRequest>?,
    val game: Game,
    val featured: Boolean?
) : EventData {
    override val eventType: EventType = EventType.VIEW_TO_BE_PATCHED
}

@Serializable
@SerialName("com.kos.eventsourcing.events.ViewCreatedEventEvent")
data class ViewCreatedEvent(
    override val id: String,
    val name: String,
    val owner: String,
    override val entities: List<Long>,
    val published: Boolean,
    override val game: Game,
    val featured: Boolean,
    val extraArguments: ViewExtraArguments?,
    override val unchecked: List<EntityRequest> = emptyList()
) : ViewSyncTriggerEvent {
    override val eventType: EventType = EventType.VIEW_CREATED

    companion object {
        fun fromSimpleView(simpleView: SimpleView, unchecked: List<EntityRequest>) = ViewCreatedEvent(
            simpleView.id,
            simpleView.name,
            simpleView.owners.single(),
            simpleView.entitiesIds,
            simpleView.published,
            simpleView.game,
            simpleView.featured,
            simpleView.extraArguments,
            unchecked
        )
    }
}

@Serializable
@SerialName("com.kos.eventsourcing.events.ViewEditedEventEvent")
data class ViewEditedEvent(
    override val id: String,
    val name: String,
    override val entities: List<Long>,
    val published: Boolean,
    override val game: Game,
    val featured: Boolean,
    override val unchecked: List<EntityRequest> = emptyList()
) : ViewSyncTriggerEvent {
    override val eventType: EventType = EventType.VIEW_EDITED

    companion object {
        fun fromViewModified(id: String, game: Game, viewModified: ViewModified, unchecked: List<EntityRequest>) =
            ViewEditedEvent(
                id,
                viewModified.name,
                viewModified.entities,
                viewModified.published,
                game,
                viewModified.featured,
                unchecked
            )
    }
}

@Serializable
@SerialName("com.kos.eventsourcing.events.ViewPatchedEventEvent")
data class ViewPatchedEvent(
    override val id: String,
    val name: String?,
    override val entities: List<Long>?,
    val published: Boolean?,
    override val game: Game,
    val featured: Boolean?,
    override val unchecked: List<EntityRequest> = emptyList()
) : ViewSyncTriggerEvent {
    override val eventType: EventType = EventType.VIEW_PATCHED

    companion object {
        fun fromViewPatched(id: String, game: Game, viewPatched: ViewPatched, unchecked: List<EntityRequest>) =
            ViewPatchedEvent(
                id,
                viewPatched.name,
                viewPatched.entities,
                viewPatched.published,
                game,
                viewPatched.featured,
                unchecked
            )
    }
}

@Serializable
data class ViewToBeDeletedEvent(
    val id: String,
    val name: String,
    val owners: List<String> = emptyList(),
    val entities: List<Long>,
    val published: Boolean,
    val game: Game,
    val featured: Boolean
) : EventData {
    override val eventType: EventType = EventType.VIEW_TO_BE_DELETED
}

@Serializable
data class ViewDeletedEvent(
    val id: String,
    val name: String,
    val owners: List<String> = emptyList(),
    val entities: List<Long>,
    val published: Boolean,
    val game: Game,
    val featured: Boolean
) : EventData {
    override val eventType: EventType = EventType.VIEW_DELETED
}

@Serializable
data class ViewOwnerToBeJoinedEvent(
    val id: String,
    val owner: String,
    val invitedBy: String? = null
) : EventData {
    override val eventType: EventType = EventType.VIEW_OWNER_TO_BE_JOINED
}

@Serializable
data class ViewOwnerJoinedEvent(
    val id: String,
    val owner: String,
    val invitedBy: String? = null
) : EventData {
    override val eventType: EventType = EventType.VIEW_OWNER_JOINED
}

@Serializable
data class ViewOwnerToBeLeftEvent(
    val id: String,
    val owner: String
) : EventData {
    override val eventType: EventType = EventType.VIEW_OWNER_TO_BE_LEFT
}

@Serializable
data class ViewOwnerLeftEvent(
    val id: String,
    val owner: String
) : EventData {
    override val eventType: EventType = EventType.VIEW_OWNER_LEFT
}

@Serializable
data class RequestToBeSynced(
    val request: EntityRequest,
    val game: Game
) : EventData {
    override val eventType: EventType = EventType.REQUEST_TO_BE_SYNCED
}

@Serializable
data class EventError(
    val eventType: EventType,
    val version: Long,
    val payload: EventData,
    val stackTrace: String,
    val message: String? = null
)

@Serializable
data class OperationFailedEvent(
    val operationId: String,
    val error: EventError? = null
) : EventData {
    override val eventType: EventType = EventType.OPERATION_FAILED
}

@Serializable
data class ViewSyncCompletedEvent(
    val viewId: String
) : EventData {
    override val eventType: EventType = EventType.VIEW_SYNC_COMPLETED
}

@Serializable
data class EntitySyncCompletedEvent(
    val request: EntityRequest,
    val game: Game
) : EventData {
    override val eventType: EventType = EventType.ENTITY_SYNC_COMPLETED
}

@Serializable
data class RegistrationApprovedEvent(
    val registrationId: String
) : EventData {
    override val eventType: EventType = EventType.REGISTRATION_APPROVED
}

@Serializable
data class RegistrationLinkSentEvent(
    val registrationId: String
) : EventData {
    override val eventType: EventType = EventType.REGISTRATION_LINK_SENT
}

@Serializable
data class PasswordResetRequestedEvent(
    val passwordResetId: String
) : EventData {
    override val eventType: EventType = EventType.PASSWORD_RESET_REQUESTED
}

@Serializable
data class PasswordResetLinkSentEvent(
    val passwordResetId: String
) : EventData {
    override val eventType: EventType = EventType.PASSWORD_RESET_LINK_SENT
}

// aggregateRoot is what the event is about, e.g. /views/{id} or /entity/{id}.
@Serializable
data class Event(
    val aggregateRoot: String,
    val operationId: String,
    val eventData: EventData,
    val owner: String,
    val causedBy: Long? = null
)

@Serializable
data class Operation(
    val id: String,
    val type: EventType,
    val resourceId: String? = null
)

data class EventWithVersion(val version: Long, val event: Event)

data class GetOperationsQuery(
    val owner: String?,
    val aggregateRootPrefix: String?,
    val operationId: String?,
    val page: Int?,
    val limit: Int?,
    val includeMetadata: Boolean
)

data class OperationSummary(
    val id: String,
    val owner: String,
    val aggregateRoot: String,
    val type: EventType,
    val eventTypes: Set<EventType>,
    val startedAt: OffsetDateTime,
    val lastEventAt: OffsetDateTime,
    val eventCount: Int
)

@Serializable
data class OperationEvent(
    val version: Long,
    val eventType: String,
    val causedBy: Long?,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val timestamp: OffsetDateTime,
    val data: JsonElement
)

@Serializable
data class EventSummary(
    val version: Long,
    val operationId: String,
    val aggregateRoot: String,
    val eventType: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val timestamp: OffsetDateTime
)
