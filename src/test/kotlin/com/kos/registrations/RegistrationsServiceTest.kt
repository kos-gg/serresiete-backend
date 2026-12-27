package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.*
import com.kos.common.hashSingleUseToken
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import com.kos.roles.Role
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mindrot.jbcrypt.BCrypt
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegistrationsServiceTest {
    private val repository = RegistrationsInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val userRolesRepository = UserRolesInMemoryRepository()
    private val service =
        RegistrationsService(repository, createCredentialsService(credentialsRepository, userRolesRepository))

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

    @Test
    fun `requesting a registration with the email of an account answers the same without storing it`() {
        runBlocking {
            credentialsRepository.insertCredentials("sanxei", "hash", "sanxei@kos.gg")

            assertEquals(Either.Right(Unit), service.request(RegistrationRequest("sanxei@kos.gg")))
            assertEquals(listOf(), repository.state())
        }
    }

    private suspend fun approvedRegistration(): RegistrationApprovalResponse {
        repository.withState(registrations(1))
        return service.approve(setOf("0")).single()
    }

    @Test
    fun `completing a registration creates a user account with its email and uses up the link`() {
        runBlocking {
            val approval = approvedRegistration()
            val request = RegistrationCompletionRequest(approval.token, "sanxei", "password1")

            assertEquals(Either.Right(Unit), service.complete(request))

            val account = credentialsRepository.state().users.single()
            assertEquals("sanxei" to approval.email, account.userName to account.email)
            assertTrue(BCrypt.checkpw("password1", account.password))
            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles("sanxei"))
            assertEquals(listOf(), repository.state())
            assertEquals(Either.Left(RegistrationLinkNotValid), service.complete(request.copy(userName = "other")))
        }
    }

    @Test
    fun `a registration can't be completed with an unknown or expired link`() {
        runBlocking {
            val expired = RegistrationLink(hashSingleUseToken("expired"), OffsetDateTime.now().minusSeconds(1))
            repository.withState(registrations(1).map { it.copy(link = expired) })

            listOf("expired", "unknown", "").forEach {
                assertEquals(
                    Either.Left(RegistrationLinkNotValid),
                    service.complete(RegistrationCompletionRequest(it, "sanxei", "password1"))
                )
            }
            assertEquals(listOf(), credentialsRepository.state().users)
        }
    }

    @Test
    fun `a link still works after a taken or invalid user name or an invalid password`() {
        runBlocking {
            credentialsRepository.insertCredentials("eric", "hash")
            val request = RegistrationCompletionRequest(approvedRegistration().token, "sanxei", "password1")

            assertEquals(Either.Left(UserAlreadyExists("eric")), service.complete(request.copy(userName = "eric")))
            assertEquals(Either.Left(InvalidUserName), service.complete(request.copy(userName = "san:xei")))
            assertEquals(Either.Left(InvalidPassword), service.complete(request.copy(password = "short")))
            assertEquals(Either.Right(Unit), service.complete(request))
        }
    }

    @Test
    fun `a link can't create a second account if its email already has one`() {
        runBlocking {
            val approval = approvedRegistration()
            credentialsRepository.insertCredentials("sanxei", "hash", approval.email)

            assertEquals(
                Either.Left(EmailAlreadyRegistered),
                service.complete(RegistrationCompletionRequest(approval.token, "other", "password1"))
            )
            assertEquals(listOf("sanxei"), credentialsRepository.state().users.map { it.userName })
        }
    }
}
