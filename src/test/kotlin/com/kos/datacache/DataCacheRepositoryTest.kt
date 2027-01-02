package com.kos.datacache

import com.kos.datacache.TestHelper.outdatedDataCache
import com.kos.datacache.TestHelper.wowDataCache
import com.kos.datacache.TestHelper.wowClassicDataCache
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.datacache.repository.DataCacheRepository
import com.kos.views.Game
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals

abstract class DataCacheRepositoryTestCommon {

    abstract val repository: DataCacheRepository

    @Test
    open fun `given an empty repository i can insert data`() {
        runBlocking {
            assertEquals(listOf(), repository.state())
            assertEquals(true, repository.insert(listOf(wowDataCache)))
            assertEquals(listOf(wowDataCache), repository.state())
        }
    }

    @Test
    open fun `given a repository with a single cached data i can retrieve it`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(wowDataCache))
            assertEquals(listOf(wowDataCache), repositoryWithState.get(1))
        }
    }

    @Test
    open fun `given a repository with multiple cached data i can retrieve the only ones related to a certain character`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(wowDataCache, wowDataCache.copy(entityId = 2)))
            assertEquals(listOf(wowDataCache), repositoryWithState.get(1))
        }
    }

    @Test
    open fun `given a repository with several cached data i can retrieve the latest one of an entity for a game`() {
        runBlocking {
            val latest = wowDataCache.copy(inserted = wowDataCache.inserted.plusMinutes(30))
            val otherGame = wowDataCache.copy(inserted = wowDataCache.inserted.plusHours(1), game = Game.WOW_CLASSIC)
            val otherEntity = wowDataCache.copy(entityId = 2, inserted = wowDataCache.inserted.plusHours(1))
            val repositoryWithState = repository.withState(listOf(wowDataCache, latest, otherGame, otherEntity))

            assertEquals(latest, repositoryWithState.getLatest(1, Game.WOW))
            assertEquals(null, repositoryWithState.getLatest(3, Game.WOW))
        }
    }

    @Test
    open fun `given a repository with several cached data i can retrieve the latest one of each entity for a game`() {
        runBlocking {
            val latest = wowDataCache.copy(inserted = wowDataCache.inserted.plusMinutes(30))
            val otherGame = wowDataCache.copy(inserted = wowDataCache.inserted.plusHours(1), game = Game.WOW_CLASSIC)
            val second = wowDataCache.copy(entityId = 2)
            val notAsked = wowDataCache.copy(entityId = 3)
            val repositoryWithState =
                repository.withState(listOf(wowDataCache, latest, otherGame, second, notAsked))

            assertEquals(listOf(latest, second), repositoryWithState.getLatest(listOf(1, 2, 4), Game.WOW))
            assertEquals(listOf(), repositoryWithState.getLatest(listOf(), Game.WOW))
        }
    }

    @Test
    open fun `giver a repository with an expired record i can clear it`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(wowDataCache, outdatedDataCache))
            assertEquals(1, repositoryWithState.deleteExpiredRecord(24, null, false))
            assertEquals(listOf(wowDataCache), repositoryWithState.state())
        }
    }

    @Test
    open fun `giver a repository with an expired record i can clear records from a given game`() {
        runBlocking {
            val classicOutdatedDataCache = outdatedDataCache.copy(game = Game.WOW_CLASSIC)
            val repositoryWithState =
                repository.withState(listOf(wowDataCache, classicOutdatedDataCache, outdatedDataCache))
            assertEquals(1, repositoryWithState.deleteExpiredRecord(24, Game.WOW, false))
            assertEquals(listOf(wowDataCache, classicOutdatedDataCache), repositoryWithState.state())
        }
    }

    @Test
    open fun `given a repository with an expired record i can clear it unless it's the last record`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(outdatedDataCache))
            assertEquals(0, repositoryWithState.deleteExpiredRecord(24, null, true))
            assertEquals(listOf(outdatedDataCache), repositoryWithState.state())
        }
    }

    @Ignore
    @Test
    open fun `given a repository with expired records of an entity i can clear it unless it's the last record`() {
        runBlocking {
            val repositoryWithState = repository.withState(
                listOf(
                    outdatedDataCache,
                    outdatedDataCache
                )
            )
            assertEquals(1, repositoryWithState.deleteExpiredRecord(24, null, true))
            assertEquals(listOf(outdatedDataCache), repositoryWithState.state())
        }
    }

    @Test
    open fun `given a repository with cached data i can delete the records of an entity for a game`() {
        runBlocking {
            val older = wowDataCache.copy(inserted = wowDataCache.inserted.minusHours(1))
            val otherGame = wowClassicDataCache
            val otherEntity = wowDataCache.copy(entityId = 2)
            val repositoryWithState = repository.withState(listOf(wowDataCache, older, otherGame, otherEntity))

            assertEquals(2, repositoryWithState.deleteByEntity(1, Game.WOW))
            assertEquals(listOf(otherGame, otherEntity), repositoryWithState.state())
        }
    }

    @Test
    open fun `given a repository random`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(outdatedDataCache))
            assertEquals(1, repositoryWithState.clearRecords(null))
            assertEquals(listOf(), repositoryWithState.state())
        }
    }

    @Test
    open fun `given a repository random2`() {
        runBlocking {
            val repositoryWithState = repository.withState(listOf(outdatedDataCache, wowClassicDataCache))
            assertEquals(1, repositoryWithState.clearRecords(Game.WOW))
            assertEquals(listOf(wowClassicDataCache), repositoryWithState.state())
        }
    }

}

class DataCacheInMemoryRepositoryTest : DataCacheRepositoryTestCommon() {
    override val repository = DataCacheInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DataCacheDatabaseRepositoryTest : DataCacheRepositoryTestCommon() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = DataCacheDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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
