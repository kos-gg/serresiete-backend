package com.kos.sources.wowforever.itemlevels

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

abstract class WowForeverItemLevelRepositoryTestCommon {

    abstract val repository: WowForeverItemLevelRepository

    private val boots = WowForeverItemLevel(6350, 20)
    private val belt = WowForeverItemLevel(2857, 28)

    @Test
    fun `given an empty repository i can insert item levels`() {
        runBlocking {
            repository.insert(listOf(boots, belt))
            assertEquals(listOf(belt, boots), repository.state())
        }
    }

    @Test
    fun `getLevels returns only the requested ids that are stored`() {
        runBlocking {
            repository.withState(listOf(boots, belt))
            assertEquals(mapOf(boots.id to 20), repository.getLevels(setOf(boots.id, 999)))
        }
    }

    @Test
    fun `getLevels of an empty set returns an empty map`() {
        runBlocking {
            repository.withState(listOf(boots))
            assertEquals(mapOf(), repository.getLevels(setOf()))
        }
    }

    @Test
    fun `inserting an already stored item level keeps the first one`() {
        runBlocking {
            repository.withState(listOf(boots))
            repository.insert(listOf(boots.copy(level = 99), belt))
            assertEquals(listOf(belt, boots), repository.state())
        }
    }
}

class WowForeverItemLevelInMemoryRepositoryTest : WowForeverItemLevelRepositoryTestCommon() {
    override val repository = WowForeverItemLevelInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WowForeverItemLevelDatabaseRepositoryTest : WowForeverItemLevelRepositoryTestCommon() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = WowForeverItemLevelDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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
