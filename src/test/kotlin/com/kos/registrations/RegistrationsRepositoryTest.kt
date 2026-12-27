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
