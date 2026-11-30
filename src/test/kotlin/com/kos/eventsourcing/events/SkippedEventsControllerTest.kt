package com.kos.eventsourcing.events

import com.kos.activities.Activities
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.eventsourcing.events.repository.EventStore
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class SkippedEventsControllerTest {

    private val eventStore = mock(EventStore::class.java)
    private val controller = SkippedEventsController(eventStore)

    @Test
    fun `i can get the skipped events with the activity`() {
        runBlocking {
            val skipped = SkippedEvent(1, "op", "/entity/3", "owner", "requestToBeSynced", "{}", "boom", OffsetDateTime.now())
            whenever(eventStore.getSkippedEvents()).thenReturn(listOf(skipped))

            assertEquals(listOf(skipped), controller.getSkippedEvents("owner", setOf(Activities.getSkippedEvents)).getOrNull())
        }
    }

    @Test
    fun `i cannot get the skipped events without the activity`() {
        runBlocking {
            assertEquals(NotEnoughPermissions("owner"), controller.getSkippedEvents("owner", setOf()).leftOrNull())
        }
    }

    @Test
    fun `i cannot get the skipped events without being authenticated`() {
        runBlocking {
            assertEquals(NotAuthorized, controller.getSkippedEvents(null, setOf(Activities.getSkippedEvents)).leftOrNull())
        }
    }
}
