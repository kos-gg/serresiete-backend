package com.kos.credentials

import com.kos.common.whileAnotherDatabaseIsTheDefault
import com.kos.credentials.CredentialsTestHelper.basicCredentialsInitialState
import com.kos.credentials.CredentialsTestHelper.encryptedCredentials
import com.kos.credentials.CredentialsTestHelper.user
import com.kos.credentials.repository.CredentialsDatabaseRepository
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

abstract class CredentialsRepositoryTest {

    abstract val repository: CredentialsRepository

    @Test
    open fun `given a repository with credentials i can retrieve all of them`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            assertEquals(repositoryWithState.getCredentials(), listOf(encryptedCredentials))
        }
    }

    @Test
    open fun `given a repository with credentials i can retrieve them`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            assertEquals(repositoryWithState.getCredentials(user), encryptedCredentials)
        }
    }

    @Test
    open fun `given an empty repository i can insert credentials`() {
        runBlocking {
            assertTrue(repository.state().users.isEmpty())
            repository.insertCredentials(encryptedCredentials.userName, encryptedCredentials.password)
            assertTrue(repository.state().users.size == 1)
            assertTrue(repository.state().users.all { it.userName == user && it.password == encryptedCredentials.password })
        }
    }

    @Test
    open fun `given a repository with credentials i can not insert a credential with existing username`() {
        runBlocking {
            repository.withState(basicCredentialsInitialState)
            assertFalse(repository.insertCredentials(encryptedCredentials.userName, encryptedCredentials.password))
        }
    }

    @Test
    open fun `an email can only have one account, unlike the lack of it`() {
        runBlocking {
            assertTrue(repository.insertCredentials("sanxei", "hash", "sanxei@kos.gg"))
            assertFalse(repository.insertCredentials("eric", "hash", "sanxei@kos.gg"))
            assertTrue(repository.insertCredentials("eric", "hash"))
            assertTrue(repository.insertCredentials("kakoshi", "hash"))

            assertEquals("sanxei", repository.getCredentialsByEmail("sanxei@kos.gg")?.userName)
            assertNull(repository.getCredentialsByEmail("eric@kos.gg"))
        }
    }

    @Test
    open fun `editing credentials keeps their email`() {
        runBlocking {
            repository.insertCredentials("sanxei", "hash", "sanxei@kos.gg")
            repository.editCredentials("sanxei", "new-hash")

            assertEquals(Credentials("sanxei", "new-hash", "sanxei@kos.gg"), repository.getCredentials("sanxei"))
        }
    }

    @Test
    open fun `given an empty repository i can insert credentials without password`() {
        runBlocking {
            assertTrue(repository.insertCredentials("bot", null))
            assertEquals(listOf(Credentials("bot", null)), repository.state().users)
        }
    }

    @Test
    open fun `given a repository with credentials i can remove their password`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            repositoryWithState.editCredentials(user, null)
            assertEquals(listOf(Credentials(user, null)), repositoryWithState.state().users)
        }
    }

    @Test
    open fun `given a repository with credentials i can edit them`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            repositoryWithState.editCredentials(user, "newPassword")
            assertTrue(repositoryWithState.state().users.contains(Credentials(user, "newPassword")))
        }
    }

    @Test
    open fun `given a repository with credentials i can delete them`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            repositoryWithState.deleteCredentials(user)

            assertEquals(listOf(), repositoryWithState.state().users)
        }
    }

    @Test
    open fun `given a repository with a credential i cant insert it again`() {
        runBlocking {
            repository.withState(basicCredentialsInitialState)
            assertFalse(repository.insertCredentials(CredentialsTestHelper.user, CredentialsTestHelper.password))
        }
    }

}

class CredentialsInMemoryRepositoryTest : CredentialsRepositoryTest() {
    override val repository = CredentialsInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CredentialsDatabaseRepositoryTest : CredentialsRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository: CredentialsRepository =
        CredentialsDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    @Test
    fun `editing uses the repository's database and not the default one`() {
        runBlocking {
            val repositoryWithState = repository.withState(basicCredentialsInitialState)
            whileAnotherDatabaseIsTheDefault {
                repositoryWithState.editCredentials(user, "newPassword")
            }
            assertTrue(repositoryWithState.state().users.contains(Credentials(user, "newPassword")))
        }
    }
}
