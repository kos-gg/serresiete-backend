package com.kos.credentials

import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.credentials.repository.PasswordResetsInMemoryRepository
import com.kos.eventsourcing.events.PasswordResetRequestedEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PasswordResetServiceTest {
    private val repository = PasswordResetsInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val eventStore = EventStoreInMemory()
    private val service = PasswordResetService(repository, credentialsRepository, eventStore)

    private val sanxei = Credentials("sanxei", "hash", "sanxei@kos.gg")

    private suspend fun withUsers(vararg users: Credentials) =
        credentialsRepository.withState(CredentialsRepositoryState(users.toList()))

    private suspend fun request(email: String = "sanxei@kos.gg") =
        service.request(PasswordResetRequest(email), "service")

    private suspend fun events() = eventStore.getEvents(null).toList().map { it.event }

    @Test
    fun `asking for a password reset stores it and saves an event with only its id`() {
        runBlocking {
            withUsers(sanxei)

            request()

            val reset = repository.state().single()
            val event = events().single()
            assertEquals("sanxei", reset.userName)
            assertEquals(null, reset.link)
            assertEquals(PasswordResetRequestedEvent(reset.id), event.eventData)
            assertEquals("/password-resets/${reset.id}" to "service", event.aggregateRoot to event.owner)
        }
    }

    @Test
    fun `nothing happens with an unknown email or an account without password`() {
        runBlocking {
            withUsers(sanxei.copy(password = null))

            request()
            request("eric@kos.gg")
            request("")

            assertEquals(listOf(), repository.state())
            assertEquals(listOf(), events())
        }
    }

    @Test
    fun `asking again does nothing until 15 minutes later`() {
        runBlocking {
            withUsers(sanxei, Credentials("eric", "hash", "eric@kos.gg"))
            val now = OffsetDateTime.now()
            val recent = PasswordReset("recent", "sanxei", now.minusMinutes(14))
            val old = PasswordReset("old", "eric", now.minusMinutes(16))
            repository.withState(listOf(recent, old))

            request("sanxei@kos.gg")
            assertEquals(listOf(recent, old), repository.state())
            assertEquals(listOf(), events())

            request("eric@kos.gg")
            val renewed = repository.state().single { it.userName == "eric" }
            assertNotEquals("old", renewed.id)
            assertEquals(listOf(PasswordResetRequestedEvent(renewed.id)), events().map { it.eventData })
        }
    }
}
