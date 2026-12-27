package com.kos.registrations

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class RegistrationsControllerTest {
    private val repository = RegistrationsInMemoryRepository()
    private val controller = RegistrationsController(
        RegistrationsService(repository, createCredentialsService(CredentialsInMemoryRepository()))
    )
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

    @Test
    fun `an admin can list, approve and reject registrations`() {
        runBlocking {
            repository.withState(listOf(Registration("1", "sanxei@kos.gg", OffsetDateTime.now())))
            val ids = RegistrationsReviewRequest(setOf("1"))
            val manage = setOf(Activities.manageRegistrations)

            val listed = controller.getRegistrations("admin", setOf(Activities.getRegistrations)).getOrNull()
            assertEquals(listOf("1"), listed?.map { it.id })
            assertEquals(listOf("1"), controller.approve("admin", manage, ids).getOrNull()?.map { it.id })
            assertEquals(Either.Right(Unit), controller.reject("admin", manage, ids))
            assertEquals(listOf(), repository.state())
        }
    }

    @Test
    fun `registrations can't be listed, approved or rejected without authentication or the required activity`() {
        runBlocking {
            val registration = Registration("1", "sanxei@kos.gg", OffsetDateTime.now())
            repository.withState(listOf(registration))
            val ids = RegistrationsReviewRequest(setOf("1"))
            suspend fun attempts(client: String?, activities: Set<Activity>) = listOf(
                controller.getRegistrations(client, activities),
                controller.approve(client, activities, ids),
                controller.reject(client, activities, ids)
            )

            assertEquals(
                List(3) { Either.Left(NotAuthorized) },
                attempts(null, setOf(Activities.getRegistrations, Activities.manageRegistrations))
            )
            assertEquals(
                List(3) { Either.Left(NotEnoughPermissions("service")) },
                attempts("service", setOf(Activities.requestRegistration))
            )
            assertEquals(listOf(registration), repository.state())
        }
    }

    @Test
    fun `a registration can be completed only with the required activity`() {
        runBlocking {
            repository.withState(listOf(Registration("1", "sanxei@kos.gg", OffsetDateTime.now())))
            val token = controller.approve(
                "admin", setOf(Activities.manageRegistrations), RegistrationsReviewRequest(setOf("1"))
            ).getOrNull()?.single()?.token.orEmpty()
            val completion = RegistrationCompletionRequest(token, "sanxei", "password1")
            val complete = setOf(Activities.completeRegistration)

            assertEquals(Either.Left(NotAuthorized), controller.complete(null, complete, completion))
            assertEquals(
                Either.Left(NotEnoughPermissions("service")),
                controller.complete("service", setOf(Activities.requestRegistration), completion)
            )
            assertEquals(1, repository.state().size)
            assertEquals(Either.Right(Unit), controller.complete("service", complete, completion))
            assertEquals(listOf(), repository.state())
        }
    }
}
