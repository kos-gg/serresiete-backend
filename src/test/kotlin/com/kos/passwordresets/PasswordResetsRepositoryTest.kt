package com.kos.passwordresets

import com.kos.credentials.repository.CredentialsDatabaseRepository
import com.kos.passwordresets.repository.PasswordResetsDatabaseRepository
import com.kos.passwordresets.repository.PasswordResetsInMemoryRepository
import com.kos.passwordresets.repository.PasswordResetsRepository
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

abstract class PasswordResetsRepositoryTest {

    abstract val repository: PasswordResetsRepository

    protected val reset = PasswordReset("1", "sanxei", OffsetDateTime.parse("2026-12-28T10:00:00Z"))
    private val link = PasswordResetLink("hash", reset.requestedAt.plusHours(1))

    @Test
    fun `the first password reset of each user is stored`() {
        runBlocking {
            val other = reset.copy(id = "2", userName = "eric")

            assertTrue(repository.insertOrRenew(reset, reset.requestedAt))
            assertTrue(repository.insertOrRenew(other, reset.requestedAt))

            assertEquals(setOf(reset, other), repository.state().toSet())
        }
    }

    @Test
    fun `a password reset is only renewed if the previous one is old enough, keeping its link meanwhile`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(reset.copy(link = link)))
            val newer = reset.copy(id = "2", requestedAt = reset.requestedAt.plusMinutes(15))

            assertFalse(repositoryWithState.insertOrRenew(newer, reset.requestedAt))
            assertEquals(listOf(reset.copy(link = link)), repositoryWithState.state())

            assertTrue(repositoryWithState.insertOrRenew(newer, reset.requestedAt.plusSeconds(1)))
            assertEquals(listOf(newer.copy(link = link)), repositoryWithState.state())
            assertNull(repositoryWithState.get(reset.id))
        }
    }

    @Test
    fun `a link is set only to its password reset`() {
        runBlocking {
            val other = reset.copy(id = "2", userName = "eric")
            val repositoryWithState = repository.withState(listOf(reset, other))

            repositoryWithState.setLink("1", link)
            repositoryWithState.setLink("ghost", link.copy(tokenHash = "other"))

            assertEquals(reset.copy(link = link), repositoryWithState.get("1"))
            assertEquals(other, repositoryWithState.get("2"))
        }
    }

    @Test
    fun `a password reset is found by its link until it expires`() {
        runBlocking {
            val sent = reset.copy(link = link)
            val repositoryWithState = repository.withState(listOf(sent, reset.copy(id = "2", userName = "eric")))

            assertEquals(sent, repositoryWithState.getByLink("hash", link.expiresAt.minusSeconds(1)))
            assertNull(repositoryWithState.getByLink("hash", link.expiresAt))
            assertNull(repositoryWithState.getByLink("other", reset.requestedAt))
        }
    }

    @Test
    fun `deleting a user's password reset keeps the others`() {
        runBlocking {
            val other = reset.copy(id = "2", userName = "eric")
            val repositoryWithState = repository.withState(listOf(reset, other))

            repositoryWithState.deleteFromUser("sanxei")
            repositoryWithState.deleteFromUser("ghost")

            assertEquals(listOf(other), repositoryWithState.state())
        }
    }
}

class PasswordResetsInMemoryRepositoryTest : PasswordResetsRepositoryTest() {
    override val repository = PasswordResetsInMemoryRepository()
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PasswordResetsDatabaseRepositoryTest : PasswordResetsRepositoryTest() {

    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    private val db = Database.connect(embeddedPostgres.postgresDatabase)
    private val credentialsRepository = CredentialsDatabaseRepository(db)
    override val repository: PasswordResetsRepository = PasswordResetsDatabaseRepository(db)

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
        runBlocking { listOf("sanxei", "eric").forEach { credentialsRepository.insertCredentials(it, "hash") } }
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    @Test
    fun `deleting a user deletes its password reset, so it can't open the account of whoever takes the name`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(reset))

            credentialsRepository.deleteCredentials("sanxei")

            assertEquals(listOf(), repositoryWithState.state())
        }
    }
}
