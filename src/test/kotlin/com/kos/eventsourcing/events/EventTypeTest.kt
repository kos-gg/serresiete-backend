package com.kos.eventsourcing.events

import kotlin.test.Test
import kotlin.test.assertEquals

class EventTypeTest {

    @Test
    fun `every event type is read back from its name`() {
        EventType.entries.forEach { assertEquals(it, EventType.fromString(it.toString())) }
    }

    @Test
    fun `view owner event types are named like the rest of the view events`() {
        assertEquals(
            listOf("viewOwnerToBeJoined", "viewOwnerJoined", "viewOwnerToBeLeft", "viewOwnerLeft"),
            listOf(
                EventType.VIEW_OWNER_TO_BE_JOINED,
                EventType.VIEW_OWNER_JOINED,
                EventType.VIEW_OWNER_TO_BE_LEFT,
                EventType.VIEW_OWNER_LEFT
            ).map { it.toString() }
        )
    }
}
