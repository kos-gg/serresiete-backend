package com.kos.registrations

import com.kos.registrations.repository.RegistrationsDatabaseRepository
import com.kos.registrations.repository.RegistrationsInMemoryRepository
import com.kos.registrations.repository.RegistrationsRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

abstract class RegistrationsRepositoryTest {

    abstract val repository: RegistrationsRepository

    private val registration = Registration("1", "sanxei@kos.gg", OffsetDateTime.parse("2026-12-27T10:00:00Z"))

    @Test
    fun `registrations are stored and counted`() {
        runBlocking {
            repository.insertIfNew(registration)
            repository.insertIfNew(registration.copy(id = "2", email = "eric@kos.gg"))

            assertEquals(listOf("sanxei@kos.gg", "eric@kos.gg"), repository.state().map { it.email })
            assertEquals(2, repository.count())
        }
    }

    @Test
    fun `an email is stored only once`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(registration))

            repositoryWithState.insertIfNew(registration.copy(id = "2"))

            assertEquals(listOf("1"), repositoryWithState.state().map { it.id })
        }
    }

    @Test
    fun `registrations are listed from the oldest to the newest`() {
        runBlocking {
            val older = registration.copy(id = "2", email = "eric@kos.gg", requestedAt = registration.requestedAt.minusDays(1))
            val repositoryWithState = repository.withState(listOf(registration, older))

            assertEquals(listOf("2", "1"), repositoryWithState.getAll().map { it.id })
        }
    }

    @Test
    fun `links are set to the registrations that still exist, replacing the previous ones`() {
        runBlocking {
            val link = RegistrationLink("hash", registration.requestedAt.plusDays(7))
            val newLink = RegistrationLink("new-hash", registration.requestedAt.plusDays(8))
            val other = registration.copy(id = "2", email = "eric@kos.gg", link = RegistrationLink("other", link.expiresAt))
            val repositoryWithState = repository.withState(listOf(registration, other))

            assertEquals(
                listOf(registration.copy(link = link)),
                repositoryWithState.setLinks(mapOf("1" to link, "ghost" to newLink))
            )
            repositoryWithState.setLinks(mapOf("1" to newLink))

            assertEquals(
                setOf(registration.copy(link = newLink), other),
                repositoryWithState.state().toSet()
            )
        }
    }

    @Test
    fun `a registration is found by its link until it expires`() {
        runBlocking {
            val expiresAt = registration.requestedAt.plusDays(7)
            val approved = registration.copy(link = RegistrationLink("hash", expiresAt))
            val repositoryWithState = repository.withState(listOf(approved, registration.copy("2", "eric@kos.gg")))

            assertEquals(approved, repositoryWithState.getByLink("hash", expiresAt.minusSeconds(1)))
            assertNull(repositoryWithState.getByLink("hash", expiresAt))
            assertNull(repositoryWithState.getByLink("other", registration.requestedAt))
        }
    }

    @Test
    fun `several registrations can be deleted at once`() {
        runBlocking {
            val repositoryWithState = repository.withState(
                listOf("1", "2", "3").map { registration.copy(id = it, email = "sanxei$it@kos.gg") }
            )

            repositoryWithState.delete(setOf("1", "3", "ghost"))

            assertEquals(listOf("2"), repositoryWithState.state().map { it.id })
        }
    }
}

class RegistrationsInMemoryRepositoryTest : RegistrationsRepositoryTest() {
    override val repository = RegistrationsInMemoryRepository()
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RegistrationsDatabaseRepositoryTest : RegistrationsRepositoryTest() {

    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository: RegistrationsRepository =
        RegistrationsDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }
}
