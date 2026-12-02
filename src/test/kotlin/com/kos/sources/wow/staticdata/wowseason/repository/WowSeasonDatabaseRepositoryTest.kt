package com.kos.sources.wow.staticdata.wowseason.repository

import com.kos.assertTrue
import com.kos.sources.wow.staticdata.wowexpansion.WowExpansion
import com.kos.sources.wow.staticdata.wowexpansion.repository.WowExpansionDatabaseRepository
import com.kos.sources.wow.staticdata.wowexpansion.repository.WowExpansionInMemoryRepository
import com.kos.sources.wow.staticdata.wowexpansion.repository.WowExpansionRepository
import com.kos.sources.wow.staticdata.wowexpansion.repository.WowExpansionState
import com.kos.sources.wow.staticdata.wowseason.WowSeason
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

abstract class WowSeasonDatabaseRepositoryTestCommon {
    abstract val repository: WowSeasonRepository
    abstract val wowExpansionRepository: WowExpansionRepository

    private val wowSeason = WowSeason(15, "TWW3", "tww-3", 10, "{}", true)

    @Test
    open fun `given an empty repository I can insert a wow season`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            assertTrue(repository.insert(wowSeason))
            assertEquals(WowSeasonsState(listOf(wowSeason)), repository.state())
        }
    }

    @Test
    open fun `inserting a season that already exists is not inserted and keeps the current one`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            repository.withState(WowSeasonsState(listOf(wowSeason)))

            assertFalse(repository.insert(wowSeason))
            assertEquals(WowSeasonsState(listOf(wowSeason)), repository.state())
        }
    }

    @Test
    open fun `inserting a duplicate flagged as current does not unmark the actual current season`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            val previousSeason = wowSeason.copy(isCurrentSeason = false)
            val currentSeason = wowSeason.copy(id = 16)
            repository.withState(WowSeasonsState(listOf(previousSeason, currentSeason)))

            assertFalse(repository.insert(previousSeason.copy(isCurrentSeason = true)))
            assertEquals(WowSeasonsState(listOf(previousSeason, currentSeason)), repository.state())
        }
    }

    @Test
    open fun `given a repository with a season I can insert a wow season`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            repository.withState(WowSeasonsState(listOf(wowSeason)))
            val newSeason = wowSeason.copy(id = 16)
            assertTrue(repository.insert(newSeason))
            assertEquals(
                WowSeasonsState(listOf(wowSeason.copy(isCurrentSeason = false), newSeason)),
                repository.state()
            )
        }
    }

    @Test
    open fun `given a repository with a season if I insert a wow season with no current, then the others don't get updated`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            repository.withState(WowSeasonsState(listOf(wowSeason)))
            val newSeason = wowSeason.copy(id = 16, isCurrentSeason = false)
            assertTrue(repository.insert(newSeason))
            assertEquals(
                WowSeasonsState(listOf(wowSeason, newSeason)),
                repository.state()
            )
        }
    }

    @Test
    open fun `given a repository with a current season i can retrieve it`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            repository.withState(WowSeasonsState(listOf(wowSeason)))
            val result = repository.getCurrentSeason()
            assertEquals(
                wowSeason,
                result
            )
        }
    }

    @Test
    open fun `given an empty repository, after 1000 inserts, only 1 current season remains`() {
        runBlocking {
            wowExpansionRepository.withState(WowExpansionState(listOf(WowExpansion(10, "TWW", true))))
            repeat(1000) { index ->
                repository.insert(
                    WowSeason(
                        id = index,
                        name = "Season $index",
                        slug = "season-$index",
                        expansionId = 10,
                        seasonData = "data-$index",
                        isCurrentSeason = Random.nextInt() % 2 == 0
                    )
                )
            }
            assertEquals(1, repository.state().wowSeasons.filter { it.isCurrentSeason }.size)
        }
    }
}

class WowSeasonInMemoryRepositoryTest : WowSeasonDatabaseRepositoryTestCommon() {
    override val repository = WowSeasonInMemoryRepository()
    override val wowExpansionRepository = WowExpansionInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WowSeasonDatabaseRepositoryTest : WowSeasonDatabaseRepositoryTestCommon() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = WowSeasonDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    override val wowExpansionRepository =
        WowExpansionDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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