package com.kos.registrations

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class RegistrationsControllerTest {
    private val repository = RegistrationsInMemoryRepository()
    private val controller = RegistrationsController(RegistrationsService(repository))
    private val request = RegistrationRequest("sanxei@kos.gg")

    @Test
    fun `a registration can be requested with the required activity`() {
        runBlocking {
            val result = controller.request("service", setOf(Activities.requestRegistration), request)

            assertEquals(Either.Right(Unit), result)
            assertEquals(1, repository.state().size)
        }
    }

    @Test
    fun `nothing can be requested without authentication or the required activity`() {
        runBlocking {
            assertEquals(
                Either.Left(NotAuthorized),
                controller.request(null, setOf(Activities.requestRegistration), request)
            )
            assertEquals(Either.Left(NotEnoughPermissions("service")), controller.request("service", setOf(), request))
            assertEquals(listOf(), repository.state())
        }
    }
}
