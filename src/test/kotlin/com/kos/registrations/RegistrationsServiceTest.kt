package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.*
import com.kos.common.hashSingleUseToken
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.emails.Email
import com.kos.emails.EmailSender
import com.kos.emails.InMemoryEmailSender
import com.kos.emails.RecipientRejected
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.RegistrationApprovedEvent
import com.kos.eventsourcing.events.RegistrationLinkSentEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import com.kos.roles.Role
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import org.mindrot.jbcrypt.BCrypt
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegistrationsServiceTest {
    private val repository = RegistrationsInMemoryRepository()
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val userRolesRepository = UserRolesInMemoryRepository()
    private val eventStore = EventStoreInMemory()
    private val emailSender = InMemoryEmailSender()
    private val service = service(emailSender)

    private fun service(
        emailSender: EmailSender,
        registrationUrl: String? = "https://alcaland.test/registro"
    ) = RegistrationsService(
        repository,
        createCredentialsService(credentialsRepository, userRolesRepository),
        eventStore,
        emailSender,
        registrationUrl
    )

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
                service.get()
            )
        }
    }

    @Test
    fun `approving registrations saves an event for each one that exists, without its email or its token`() {
        runBlocking {
            repository.withState(registrations(3))

            val operations = service.approve(setOf("0", "2", "ghost"), "admin")

            val events = eventStore.getEvents(null).map { it.event }.toList()
            assertEquals(
                listOf("0", "2").zip(operations) { id, operation ->
                    Event("/registrations/$id", operation.id, RegistrationApprovedEvent(id), "admin")
                },
                events
            )
            assertEquals(2, operations.map { it.id }.toSet().size)
            assertEquals(listOf(), emailSender.sent)
        }
    }

    private fun tokenIn(email: Email) = email.body.substringAfter("https://alcaland.test/registro#token=").lines().first()

    @Test
    fun `sending a link emails it, stores only its hash and lasts a week`() {
        runBlocking {
            repository.withState(registrations(2))
            val now = OffsetDateTime.now()

            assertEquals(RegistrationLinkSentEvent("1"), service.sendLink(RegistrationApprovedEvent("1")))

            val email = emailSender.sent.single()
            val (untouched, sent) = repository.state()
            assertEquals("sanxei1@kos.gg", email.to)
            assertEquals(null, untouched.link)
            assertEquals(hashSingleUseToken(tokenIn(email)), sent.link?.tokenHash)
            assertTrue(sent.link!!.expiresAt in now.plusDays(7)..now.plusDays(7).plusMinutes(1))
        }
    }

    @Test
    fun `sending a link again replaces the previous one`() {
        runBlocking {
            repository.withState(registrations(1))

            repeat(2) { service.sendLink(RegistrationApprovedEvent("0")) }

            val (first, second) = emailSender.sent.map(::tokenIn)
            assertTrue(first != second)
            assertEquals(hashSingleUseToken(second), repository.state().single().link?.tokenHash)
        }
    }

    @Test
    fun `the link of a registration rejected meanwhile isn't sent`() {
        runBlocking {
            assertThrows<ExpectedFailure> { service.sendLink(RegistrationApprovedEvent("ghost")) }
            assertEquals(listOf(), emailSender.sent)
        }
    }

    @Test
    fun `a refused address is an expected failure, any other reaches the subscription, and both keep the previous link`() {
        runBlocking {
            val registration = registrations(1).single().copy(link = RegistrationLink("hash", OffsetDateTime.MAX))
            repository.withState(listOf(registration))

            assertThrows<ExpectedFailure> {
                service(InMemoryEmailSender { Either.Left(RecipientRejected) }).sendLink(RegistrationApprovedEvent("0"))
            }
            assertThrows<IllegalStateException> {
                service(InMemoryEmailSender { error("Gmail is down") }).sendLink(RegistrationApprovedEvent("0"))
            }
            assertEquals(listOf(registration), repository.state())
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

    private val approvedEmail = "sanxei0@kos.gg"

    private suspend fun approvedRegistrationToken(): String {
        repository.withState(registrations(1).map {
            it.copy(link = RegistrationLink(hashSingleUseToken("token"), OffsetDateTime.now().plusDays(1)))
        })
        return "token"
    }

    @Test
    fun `completing a registration creates a user account with its email and uses up the link`() {
        runBlocking {
            val token = approvedRegistrationToken()
            val request = RegistrationCompletionRequest(token, "sanxei", "new-password1")

            assertEquals(Either.Right(Unit), service.complete(request))

            val account = credentialsRepository.state().users.single()
            assertEquals("sanxei" to approvedEmail, account.userName to account.email)
            assertTrue(BCrypt.checkpw("new-password1", account.password))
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
                    service.complete(RegistrationCompletionRequest(it, "sanxei", "new-password1"))
                )
            }
            assertEquals(listOf(), credentialsRepository.state().users)
        }
    }

    @Test
    fun `a link still works after a taken or invalid user name or an invalid password`() {
        runBlocking {
            credentialsRepository.insertCredentials("eric", "hash")
            val request = RegistrationCompletionRequest(approvedRegistrationToken(), "sanxei", "new-password1")

            assertEquals(Either.Left(UserAlreadyExists("eric")), service.complete(request.copy(userName = "eric")))
            assertEquals(Either.Left(InvalidUserName), service.complete(request.copy(userName = "san:xei")))
            assertEquals(Either.Left(InvalidPassword), service.complete(request.copy(password = "short")))
            assertEquals(Either.Right(Unit), service.complete(request))
        }
    }

    @Test
    fun `a link can't create a second account if its email already has one`() {
        runBlocking {
            val token = approvedRegistrationToken()
            credentialsRepository.insertCredentials("sanxei", "hash", approvedEmail)

            assertEquals(
                Either.Left(EmailAlreadyRegistered),
                service.complete(RegistrationCompletionRequest(token, "other", "new-password1"))
            )
            assertEquals(listOf("sanxei"), credentialsRepository.state().users.map { it.userName })
        }
    }

    @Test
    fun `no link is sent without the page it opens, so it can be retried once it is set`() {
        runBlocking {
            repository.withState(registrations(1))

            assertThrows<IllegalStateException> {
                service(emailSender, registrationUrl = null).sendLink(RegistrationApprovedEvent("0"))
            }
            assertEquals(listOf(), emailSender.sent)
            assertEquals(null, repository.state().single().link)
        }
    }
}
