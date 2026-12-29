package com.kos.passwordresets

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.hashSingleUseToken
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.emails.InMemoryEmailSender
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.passwordresets.repository.PasswordResetsInMemoryRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class PasswordResetsControllerTest {
    private val repository = PasswordResetsInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val controller = PasswordResetsController(
        PasswordResetService(
            repository,
            createCredentialsService(credentialsRepository, passwordResetsRepository = repository),
            EventStoreInMemory(),
            InMemoryEmailSender(),
            "https://alcaland.test/reset"
        )
    )

    @Test
    fun `a password reset can be requested only with the required activity`() {
        runBlocking {
            credentialsRepository.insertCredentials("sanxei", "hash", "sanxei@kos.gg")
            val request = PasswordResetRequest("sanxei@kos.gg")
            val activities = setOf(Activities.requestPasswordReset)

            assertEquals(Either.Left(NotAuthorized), controller.request(null, activities, request))
            assertEquals(Either.Left(NotEnoughPermissions("service")), controller.request("service", setOf(), request))
            assertEquals(listOf(), repository.state())
            assertEquals(Either.Right(Unit), controller.request("service", activities, request))
            assertEquals(1, repository.state().size)
        }
    }

    @Test
    fun `a password reset can be completed only with the required activity`() {
        runBlocking {
            credentialsRepository.insertCredentials("sanxei", "hash", "sanxei@kos.gg")
            val link = PasswordResetLink(hashSingleUseToken("token"), OffsetDateTime.now().plusHours(1))
            repository.withState(listOf(PasswordReset("1", "sanxei", OffsetDateTime.now(), link)))
            val request = PasswordResetCompletionRequest("token", "new-password1")
            val activities = setOf(Activities.completePasswordReset)

            assertEquals(Either.Left(NotAuthorized), controller.complete(null, activities, request))
            assertEquals(
                Either.Left(NotEnoughPermissions("service")),
                controller.complete("service", setOf(Activities.requestPasswordReset), request)
            )
            assertEquals(1, repository.state().size)
            assertEquals(Either.Right(Unit), controller.complete("service", activities, request))
            assertEquals(listOf(), repository.state())
        }
    }
}
