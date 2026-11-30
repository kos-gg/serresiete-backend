package com.kos.leases

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.sql.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

abstract class LeasesRepositoryTest {
    abstract val repository: LeasesRepository

    private val ttl = Duration.ofMinutes(5)
    private val expired = Duration.ofSeconds(-1)

    @Test
    fun `a free lease can be acquired`() = runBlocking {
        assertTrue(repository.tryAcquire("lease", "a", ttl))
    }

    @Test
    fun `a lease held by someone else cannot be acquired`() = runBlocking {
        repository.tryAcquire("lease", "a", ttl)
        assertFalse(repository.tryAcquire("lease", "b", ttl))
    }

    @Test
    fun `its holder can renew a lease`() = runBlocking {
        repository.tryAcquire("lease", "a", ttl)
        assertTrue(repository.tryAcquire("lease", "a", ttl))
    }

    @Test
    fun `an expired lease can be taken by someone else`() = runBlocking {
        repository.tryAcquire("lease", "a", expired)
        assertTrue(repository.tryAcquire("lease", "b", ttl))
        assertFalse(repository.tryAcquire("lease", "a", ttl))
    }

    @Test
    fun `a released lease can be acquired by someone else`() = runBlocking {
        repository.tryAcquire("lease", "a", ttl)
        repository.release("lease", "a")
        assertTrue(repository.tryAcquire("lease", "b", ttl))
    }

    @Test
    fun `only its holder can release a lease`() = runBlocking {
        repository.tryAcquire("lease", "a", ttl)
        repository.release("lease", "b")
        assertFalse(repository.tryAcquire("lease", "b", ttl))
    }

    @Test
    fun `leases with different names are independent`() = runBlocking {
        repository.tryAcquire("lease", "a", ttl)
        assertTrue(repository.tryAcquire("other-lease", "b", ttl))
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

    override val repository = LeasesDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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
