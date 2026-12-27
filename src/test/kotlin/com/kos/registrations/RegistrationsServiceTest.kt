package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.InvalidEmail
import com.kos.common.error.TooManyRegistrations
import com.kos.common.hashSingleUseToken
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegistrationsServiceTest {
    private val repository = RegistrationsInMemoryRepository()
    private val service = RegistrationsService(repository)

    private fun registrations(amount: Int) =
        List(amount) { Registration("$it", "sanxei$it@kos.gg", OffsetDateTime.now()) }

    @Test
    fun `a registration can be requested with an email`() {
        runBlocking {
            assertEquals(Either.Right(Unit), service.request(RegistrationRequest("sanxei@kos.gg")))
            assertEquals(listOf("sanxei@kos.gg"), repository.state().map { it.email })
        }
    }

    @Test
    fun `requesting it again with the same email answers the same and keeps the first one`() {
        runBlocking {
            service.request(RegistrationRequest("sanxei@kos.gg"))
            val first = repository.state()

            assertEquals(Either.Right(Unit), service.request(RegistrationRequest("sanxei@kos.gg")))
            assertEquals(first, repository.state())
        }
    }

    @Test
    fun `an invalid email is rejected without storing it`() {
        runBlocking {
            assertEquals(Either.Left(InvalidEmail), service.request(RegistrationRequest("sanxei")))
            assertEquals(listOf(), repository.state())
        }
    }

    @Test
    fun `no more registrations are accepted once the limit is reached`() {
        runBlocking {
            repository.withState(registrations(RegistrationsService.MAX_REGISTRATIONS - 1))

            assertEquals(Either.Right(Unit), service.request(RegistrationRequest("last@kos.gg")))
            assertEquals(Either.Left(TooManyRegistrations), service.request(RegistrationRequest("eric@kos.gg")))
            assertEquals(RegistrationsService.MAX_REGISTRATIONS, repository.state().size)
        }
    }

    @Test
    fun `registrations are listed with when their link expires`() {
        runBlocking {
            val pending = registrations(1).first()
            val approved = Registration(
                "approved", "eric@kos.gg", pending.requestedAt.plusHours(1), RegistrationLink("hash", OffsetDateTime.MAX)
            )
            repository.withState(listOf(pending, approved))

            assertEquals(
                listOf(
                    RegistrationResponse(pending.id, pending.email, pending.requestedAt, null),
                    RegistrationResponse(approved.id, approved.email, approved.requestedAt, OffsetDateTime.MAX)
                ),
                service.getRegistrations()
            )
        }
    }

    @Test
    fun `approving registrations gives each one its own token and stores only its hash`() {
        runBlocking {
            repository.withState(registrations(3))

            val approvals = service.approve(setOf("0", "2", "ghost"))

            assertEquals(listOf("0", "2"), approvals.map { it.id })
            assertEquals(listOf("sanxei0@kos.gg", "sanxei2@kos.gg"), approvals.map { it.email })
            assertEquals(2, approvals.map { it.token }.toSet().size)
            assertEquals(
                listOf(hashSingleUseToken(approvals[0].token), null, hashSingleUseToken(approvals[1].token)),
                repository.state().map { it.link?.tokenHash }
            )
        }
    }

    @Test
    fun `the link of an approved registration lasts a week`() {
        runBlocking {
            repository.withState(registrations(1))
            val now = OffsetDateTime.now()

            val expiresAt = service.approve(setOf("0")).single().expiresAt

            assertTrue(expiresAt in now.plusDays(7)..now.plusDays(7).plusMinutes(1))
        }
    }

    @Test
    fun `approving a registration again replaces its token`() {
        runBlocking {
            repository.withState(registrations(1))

            service.approve(setOf("0"))
            val second = service.approve(setOf("0")).single()

            assertEquals(hashSingleUseToken(second.token), repository.state().single().link?.tokenHash)
        }
    }

    @Test
    fun `rejecting registrations deletes only them`() {
        runBlocking {
            repository.withState(registrations(3))

            service.reject(setOf("0", "2"))

            assertEquals(listOf("1"), repository.state().map { it.id })
        }
    }
}
