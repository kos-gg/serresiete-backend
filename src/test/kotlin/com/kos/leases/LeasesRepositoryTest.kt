package com.kos.leases

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.sql.Connection
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

abstract class LeasesRepositoryTest {
    abstract val repository: LeasesRepository

    private val ttl = Duration.ofMinutes(5)
    private val expired = Duration.ofSeconds(-1)

    @Test
    fun `a free lease can be acquired`() = runBlocking {
        assertTrue(repository.tryAcquireOrRenew("lease", "a", ttl))
    }

    @Test
    fun `a lease held by someone else cannot be acquired`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", ttl)
        assertFalse(repository.tryAcquireOrRenew("lease", "b", ttl))
    }

    @Test
    fun `its holder can renew a lease`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", ttl)
        assertTrue(repository.tryAcquireOrRenew("lease", "a", ttl))
    }

    @Test
    fun `an expired lease can be taken by someone else`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", expired)
        assertTrue(repository.tryAcquireOrRenew("lease", "b", ttl))
        assertFalse(repository.tryAcquireOrRenew("lease", "a", ttl))
    }

    @Test
    fun `a released lease can be acquired by someone else`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", ttl)
        repository.release("lease", "a")
        assertTrue(repository.tryAcquireOrRenew("lease", "b", ttl))
    }

    @Test
    fun `only its holder can release a lease`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", ttl)
        repository.release("lease", "b")
        assertFalse(repository.tryAcquireOrRenew("lease", "b", ttl))
    }

    @Test
    fun `leases with different names are independent`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", ttl)
        assertTrue(repository.tryAcquireOrRenew("other-lease", "b", ttl))
    }
}

class LeasesInMemoryRepositoryTest : LeasesRepositoryTest() {
    override val repository = LeasesInMemoryRepository()
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LeasesDatabaseRepositoryTest : LeasesRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    // Like production, whose pool defaults to REPEATABLE READ.
    override val repository = LeasesDatabaseRepository(
        Database.connect(
            embeddedPostgres.postgresDatabase,
            databaseConfig = DatabaseConfig { defaultIsolationLevel = Connection.TRANSACTION_REPEATABLE_READ }
        )
    )

    @Test
    fun `its holder renewing while someone else tries to take it never fails`() = runBlocking {
        repository.tryAcquireOrRenew("lease", "a", Duration.ofMinutes(5))

        val attempts = (1..20).map { i ->
            async(Dispatchers.IO) { repository.tryAcquireOrRenew("lease", if (i % 2 == 0) "a" else "b", Duration.ofMinutes(5)) }
        }.awaitAll()

        assertEquals(List(10) { true }, attempts.filterIndexed { i, _ -> i % 2 == 1 })
        assertEquals(List(10) { false }, attempts.filterIndexed { i, _ -> i % 2 == 0 })
    }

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
