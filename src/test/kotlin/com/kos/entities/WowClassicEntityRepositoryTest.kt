package com.kos.entities

import com.kos.common.WithState
import com.kos.datacache.DataCache
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntityEnrichedRequest
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicRequest
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.GameEntityRepository
import com.kos.entities.repository.WowClassicEntityDatabaseRepository
import com.kos.entities.repository.WowClassicEntityInMemoryRepository
import com.kos.views.Game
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
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.jupiter.api.assertThrows

abstract class WowClassicEntityRepositoryTestCommon<T> where T : GameEntityRepository, T : WithState<List<WowEntity>, T> {

    abstract val repository: T
    abstract val dataCacheRepository: DataCacheRepository

    @Test
    fun `given an empty repository i can insert wow classic characters`() {
        runBlocking {
            val expected = listOf(basicWowClassicEntity)
            assertEquals(expected, repository.insert(listOf(basicWowClassicRequest.copy(blizzardId = basicWowClassicEntity.blizzardId))))
        }
    }

    @Test
    fun `inserting a wow classic character with the same blizzardId as an existing one fails`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            assertThrows<Exception> {
                repository.insert(
                    listOf(
                        WowEntityRequest(
                            basicWowClassicEntity.name,
                            basicWowClassicEntity.region,
                            basicWowClassicEntity.realm,
                            basicWowClassicEntity.blizzardId,
                            mode = basicWowClassicEntity.mode
                        )
                    )
                )
            }
        }
    }

    @Test
    fun `inserting a request of the wrong type fails`() {
        runBlocking {
            assertThrows<Exception> { repository.insert(listOf(basicLolEntityEnrichedRequest)) }
            assertEquals(listOf(), repository.state())
        }
    }

    @Test
    fun `a wow classic character Blizzard hasn't resolved can't be inserted`() {
        assertFailsWith<IllegalArgumentException> {
            runBlocking { repository.insert(listOf(basicWowClassicRequest.copy(blizzardId = null))) }
        }
    }

    @Test
    fun `given a repository with a wow classic character, i can update it`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            val updatedName = "camilo"
            val updatedRegion = "eu"
            val updatedRealm = "stitches"
            val request = WowEntityRequest(updatedName, updatedRegion, updatedRealm)
            val update = repository.update(1, request)
            assertEquals(1, update)
            val updated = repository.state().first()
            assertEquals(updatedName, updated.name)
            assertEquals(updatedRegion, updated.region)
            assertEquals(updatedRealm, updated.realm)
        }
    }

    @Test
    fun `updating a request of the wrong type fails`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            assertThrows<Exception> { repository.update(1, basicLolEntityEnrichedRequest) }
        }
    }

    @Test
    fun `given a repository of wow classic characters, i can retrieve one by id`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            assertEquals(basicWowClassicEntity, repository.get(basicWowClassicEntity.id))
            assertEquals(null, repository.get(9999))
        }
    }

    @Test
    fun `given a repository of wow classic characters, i can retrieve one by a character request`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            val request: EntityRequest = WowEntityRequest(
                basicWowClassicEntity.name,
                basicWowClassicEntity.region,
                basicWowClassicEntity.realm,
                mode = basicWowClassicEntity.mode
            )
            assertEquals(basicWowClassicEntity, repository.get(request))
        }
    }

    @Test
    fun `given a repository of wow classic characters, i can retrieve one by an insert request`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            val request: InsertEntityRequest = WowEntityRequest(
                basicWowClassicEntity.name,
                basicWowClassicEntity.region,
                basicWowClassicEntity.realm,
                mode = basicWowClassicEntity.mode
            )
            assertEquals(basicWowClassicEntity, repository.get(request))
        }
    }

    @Test
    fun `the same character in another mode is a different entity`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            val inAnotherMode = basicWowClassicRequest.copy(mode = WowClassicMode.ERA)

            assertEquals(null, repository.get(inAnotherMode as EntityRequest))
            assertEquals(null, repository.get(inAnotherMode.copy(blizzardId = basicWowClassicEntity.blizzardId) as InsertEntityRequest))

            val inserted = repository.insert(listOf(inAnotherMode.copy(blizzardId = basicWowClassicEntity.blizzardId)))
            assertEquals(listOf(WowClassicMode.ERA), inserted.map { (it as WowEntity).mode })
            assertEquals(2, repository.getAll().size)
        }
    }

    @Test
    fun `an entity keeps its mode when updated`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            repository.update(basicWowClassicEntity.id, basicWowClassicRequest.copy(name = "camilo"))
            assertEquals(WowClassicMode.ERA_HARDCORE, repository.state().single().mode)
        }
    }

    @Test
    fun `given a repository of wow classic characters, i can retrieve all of them`() {
        runBlocking {
            repository.withState(listOf(basicWowClassicEntity))
            assertEquals(listOf(basicWowClassicEntity), repository.getAll())
        }
    }

    @Test
    fun `get characters to sync should filter WOW_CLASSIC characters by staleness just like other games`() {
        runBlocking {
            val wowClassicEntities = (1..3).map {
                WowEntity(it.toLong(), it.toString(), it.toString(), it.toString(), it.toLong(), WowClassicMode.ERA)
            }
            repository.withState(wowClassicEntities)

            dataCacheRepository.withState(
                listOf(
                    DataCache(1, "", OffsetDateTime.now(), Game.WOW_CLASSIC),
                    DataCache(2, "", OffsetDateTime.now().minusMinutes(31), Game.WOW_CLASSIC)
                )
            )
            val res = repository.getOlderThan(30, Int.MAX_VALUE)

            assertEquals(setOf<Long>(2, 3), res.map { it.id }.toSet())
        }
    }

    @Test
    fun `searching wow classic characters finds the names that start with the text, shortest first`() {
        runBlocking {
            val characters = listOf("bolvar", "boa", "bo", "abo", "boz").mapIndexed { index, name ->
                basicWowClassicEntity.copy(id = index + 1L, name = name, blizzardId = index + 1L)
            }
            repository.withState(characters)

            assertEquals(listOf("bo", "boa", "boz", "bolvar"), repository.search("BO", 10).map { it.name })
            assertEquals(listOf("bo", "boa"), repository.search("bo", 2).map { it.name })
        }
    }
}

class WowClassicEntityInMemoryRepositoryTest : WowClassicEntityRepositoryTestCommon<WowClassicEntityInMemoryRepository>() {
    override val dataCacheRepository = DataCacheInMemoryRepository()
    override val repository: WowClassicEntityInMemoryRepository by lazy {
        WowClassicEntityInMemoryRepository(dataCacheRepository) {
            val ids = repository.state().map { it.id }
            if (ids.isEmpty()) 1L else ids.max() + 1
        }
    }

    @BeforeEach
    fun beforeEach() {
        dataCacheRepository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WowClassicEntityDatabaseRepositoryTest : WowClassicEntityRepositoryTestCommon<WowClassicEntityDatabaseRepository>() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = WowClassicEntityDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    override val dataCacheRepository = DataCacheDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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
