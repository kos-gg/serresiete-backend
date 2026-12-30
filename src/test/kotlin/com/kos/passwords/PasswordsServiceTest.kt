package com.kos.passwords

import arrow.core.Either
import com.kos.auth.Authorization
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.error.InvalidPassword
import com.kos.common.error.PasswordResetLinkNotValid
import com.kos.common.error.WrongPassword
import com.kos.common.hashSingleUseToken
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.passwords.repository.PasswordResetsInMemoryRepository
import com.kos.emails.Email
import com.kos.emails.EmailSender
import com.kos.emails.InMemoryEmailSender
import com.kos.emails.RecipientRejected
import com.kos.eventsourcing.events.PasswordResetLinkSentEvent
import com.kos.eventsourcing.events.PasswordResetRequestedEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.roles.Role
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import org.mindrot.jbcrypt.BCrypt
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PasswordsServiceTest {
    private val repository = PasswordResetsInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val userRolesRepository = UserRolesInMemoryRepository()
    private val authRepository = AuthInMemoryRepository()
    private val eventStore = EventStoreInMemory()
    private val emailSender = InMemoryEmailSender()
    private val service = service(emailSender)

    private fun service(
        emailSender: EmailSender,
        passwordResetUrl: String? = "https://alcaland.test/reset"
    ) = PasswordsService(
        repository,
        createCredentialsService(
            credentialsRepository, userRolesRepository, authRepository, passwordResetsRepository = repository
        ),
        eventStore,
        emailSender,
        passwordResetUrl
    )

    private val sanxei = Credentials("sanxei", "hash", "sanxei@kos.gg")

    private suspend fun withUsers(vararg users: Credentials) =
        credentialsRepository.withState(CredentialsRepositoryState(users.toList()))

    private suspend fun request(email: String = "sanxei@kos.gg") =
        service.requestReset(PasswordResetRequest(email), "service")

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

    private val requested = PasswordResetRequestedEvent("1")
    private val oldLink = PasswordResetLink("old-hash", OffsetDateTime.now().plusMinutes(30))

    private suspend fun withRequest(requestedAt: OffsetDateTime = OffsetDateTime.now()): PasswordReset {
        withUsers(sanxei)
        val reset = PasswordReset("1", "sanxei", requestedAt, oldLink)
        repository.withState(listOf(reset))
        return reset
    }

    private fun tokenIn(email: Email) = email.body.substringAfter("https://alcaland.test/reset#token=").lines().first()

    @Test
    fun `sending a link emails it with the user name, stores only its hash and lasts an hour`() {
        runBlocking {
            withRequest()
            val now = OffsetDateTime.now()

            assertEquals(PasswordResetLinkSentEvent("1"), service.sendResetLink(requested))

            val email = emailSender.sent.single()
            val link = repository.state().single().link!!
            assertEquals("sanxei@kos.gg", email.to)
            assertTrue("Hi sanxei," in email.body)
            assertEquals(hashSingleUseToken(tokenIn(email)), link.tokenHash)
            assertTrue(link.expiresAt in now.plusHours(1)..now.plusHours(1).plusMinutes(1))
        }
    }

    @Test
    fun `a request replaced by a newer one, or whose user was deleted, sends nothing`() {
        runBlocking {
            assertThrows<ExpectedFailure> { service.sendResetLink(requested) }
            assertEquals(listOf(), emailSender.sent)
        }
    }

    @Test
    fun `a request that waited more than an hour sends nothing, even if emails can't be sent yet`() {
        runBlocking {
            val reset = withRequest(OffsetDateTime.now().minusMinutes(61))

            assertThrows<ExpectedFailure> { service.sendResetLink(requested) }
            assertThrows<ExpectedFailure> { service(emailSender, passwordResetUrl = null).sendResetLink(requested) }
            assertEquals(listOf(), emailSender.sent)
            assertEquals(listOf(reset), repository.state())
        }
    }

    @Test
    fun `a refused address is an expected failure, any other reaches the subscription, and both keep the previous link`() {
        runBlocking {
            val reset = withRequest()

            assertThrows<ExpectedFailure> {
                service(InMemoryEmailSender { Either.Left(RecipientRejected) }).sendResetLink(requested)
            }
            assertThrows<IllegalStateException> {
                service(InMemoryEmailSender { error("Gmail is down") }).sendResetLink(requested)
            }
            assertThrows<IllegalStateException> { service(emailSender, passwordResetUrl = null).sendResetLink(requested) }
            assertEquals(listOf(), emailSender.sent)
            assertEquals(listOf(reset), repository.state())
        }
    }

    private suspend fun withLink(expiresAt: OffsetDateTime = OffsetDateTime.now().plusMinutes(1)) {
        withUsers(sanxei)
        val link = PasswordResetLink(hashSingleUseToken("token"), expiresAt)
        repository.withState(listOf(PasswordReset("1", "sanxei", OffsetDateTime.now(), link)))
    }

    private val completion = PasswordResetCompletionRequest("token", "new-password1")

    @Test
    fun `completing a password reset changes only the password, closes the sessions and uses up the link`() {
        runBlocking {
            withLink()
            userRolesRepository.withState(mapOf("sanxei" to listOf(Role.ADMIN)))
            authRepository.withState(listOf(Authorization("sanxei", "refresh", OffsetDateTime.now(), null, false)))

            assertEquals(Either.Right(Unit), service.completeReset(completion))

            val account = credentialsRepository.state().users.single()
            assertTrue(BCrypt.checkpw("new-password1", account.password))
            assertEquals("sanxei" to "sanxei@kos.gg", account.userName to account.email)
            assertEquals(listOf(Role.ADMIN), userRolesRepository.getUserRoles("sanxei"))
            assertEquals(listOf(), authRepository.state())
            assertEquals(Either.Left(PasswordResetLinkNotValid), service.completeReset(completion))
        }
    }

    @Test
    fun `a password can't be reset with an unknown or expired link`() {
        runBlocking {
            withLink(expiresAt = OffsetDateTime.now().minusSeconds(1))

            listOf("token", "unknown", "").forEach {
                assertEquals(Either.Left(PasswordResetLinkNotValid), service.completeReset(completion.copy(token = it)))
            }
            assertEquals(listOf(sanxei), credentialsRepository.state().users)
        }
    }

    @Test
    fun `a link still works after a password that breaks the rules`() {
        runBlocking {
            withLink()

            assertEquals(Either.Left(InvalidPassword), service.completeReset(completion.copy(password = "short")))
            assertEquals(Either.Right(Unit), service.completeReset(completion))
        }
    }

    private suspend fun withPassword(password: String): Credentials {
        val account = sanxei.copy(password = BCrypt.hashpw(password, BCrypt.gensalt(4)))
        withUsers(account)
        authRepository.insertToken("sanxei", "refresh-token", isAccess = false)
        return account
    }

    @Test
    fun `whoever knows their password can change it, which closes their sessions`() {
        runBlocking {
            withPassword("password1")

            assertEquals(
                Either.Right(Unit),
                service.changePassword("sanxei", PasswordChangeRequest("password1", "new-password1"))
            )

            assertTrue(BCrypt.checkpw("new-password1", credentialsRepository.state().users.single().password))
            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `a password isn't changed with a wrong current one or an invalid new one`() {
        runBlocking {
            val account = withPassword("password1")

            assertEquals(
                Either.Left(WrongPassword),
                service.changePassword("sanxei", PasswordChangeRequest("wrong", "new-password1"))
            )
            assertEquals(
                Either.Left(InvalidPassword),
                service.changePassword("sanxei", PasswordChangeRequest("password1", "short"))
            )

            assertEquals(listOf(account), credentialsRepository.state().users)
            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }
}
