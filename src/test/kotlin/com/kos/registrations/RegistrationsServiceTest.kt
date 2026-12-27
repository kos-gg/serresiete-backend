package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.InvalidEmail
import com.kos.common.error.TooManyRegistrations
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
