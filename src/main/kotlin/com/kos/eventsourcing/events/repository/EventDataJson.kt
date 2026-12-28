package com.kos.eventsourcing.events.repository

import com.kos.entities.domain.entityRequestSerializersModule
import com.kos.eventsourcing.events.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic

internal val eventDataJson = Json {
    serializersModule = SerializersModule {
        polymorphic(EventData::class) {
            subclass(ViewToBeCreatedEvent::class, ViewToBeCreatedEvent.serializer())
            subclass(ViewToBePatchedEvent::class, ViewToBePatchedEvent.serializer())
            subclass(ViewToBeEditedEvent::class, ViewToBeEditedEvent.serializer())
            subclass(ViewCreatedEvent::class, ViewCreatedEvent.serializer())
            subclass(ViewEditedEvent::class, ViewEditedEvent.serializer())
            subclass(ViewPatchedEvent::class, ViewPatchedEvent.serializer())
            subclass(ViewToBeDeletedEvent::class, ViewToBeDeletedEvent.serializer())
            subclass(ViewDeletedEvent::class, ViewDeletedEvent.serializer())
            subclass(ViewOwnerToBeJoinedEvent::class, ViewOwnerToBeJoinedEvent.serializer())
            subclass(ViewOwnerJoinedEvent::class, ViewOwnerJoinedEvent.serializer())
            subclass(ViewOwnerToBeLeftEvent::class, ViewOwnerToBeLeftEvent.serializer())
            subclass(ViewOwnerLeftEvent::class, ViewOwnerLeftEvent.serializer())
            subclass(RequestToBeSynced::class, RequestToBeSynced.serializer())
            subclass(OperationFailedEvent::class, OperationFailedEvent.serializer())
            subclass(ViewSyncCompletedEvent::class, ViewSyncCompletedEvent.serializer())
            subclass(EntitySyncCompletedEvent::class, EntitySyncCompletedEvent.serializer())
            subclass(RegistrationApprovedEvent::class, RegistrationApprovedEvent.serializer())
            subclass(RegistrationLinkSentEvent::class, RegistrationLinkSentEvent.serializer())
            subclass(PasswordResetRequestedEvent::class, PasswordResetRequestedEvent.serializer())
            subclass(PasswordResetLinkSentEvent::class, PasswordResetLinkSentEvent.serializer())
        }

        include(entityRequestSerializersModule)
    }
    ignoreUnknownKeys = true
}
