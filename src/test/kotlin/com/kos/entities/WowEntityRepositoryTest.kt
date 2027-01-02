package com.kos.entities

import com.kos.datacache.DataCache
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntityEnrichedRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequestWithBlizzardId
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity2
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequest2WithBlizzardId
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.common.WithState
import com.kos.entities.repository.GameEntityRepository
import com.kos.entities.repository.WowEntityDatabaseRepository
import com.kos.entities.repository.WowEntityInMemoryRepository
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
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.jupiter.api.assertThrows

abstract class WowEntityRepositoryTestCommon<T> where T : GameEntityRepository, T : WithState<List<WowEntity>, T> {

    abstract val repository: T
    abstract val dataCacheRepository: DataCacheRepository

    @Test
    fun `given an empty repository i can insert wow characters`() {
        runBlocking {
            val expected = listOf(basicWowEntity)
            assertEquals(expected, repository.insert(listOf(basicWowRequestWithBlizzardId)))
        }
    }

    @Test
    fun `given an empty repository inserting a wow character that already exists fails`() {
        runBlocking {
            val character = WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm, basicWowEntity.blizzardId)

            assertThrows<Exception> { repository.insert(listOf(character, character)) }
        }
    }

    @Test
    fun `given a repository that includes a wow character, adding the same one fails`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity, basicWowEntity2))
            assertThrows<Exception> { repository.insert(listOf(basicWowRequestWithBlizzardId)) }
            assertEquals(listOf(basicWowEntity, basicWowEntity2), repository.state())
        }
    }

    @Test
    fun `inserting a wow character without blizzard id fails`() {
        runBlocking {
            assertThrows<Exception> { repository.insert(listOf(basicWowRequest)) }
            assertEquals(listOf(), repository.state())
        }
    }

    @Test
    fun `given a repository with wow characters, I can insert more`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity))
            val inserted = repository.insert(listOf(basicWowRequest2WithBlizzardId))
            assertEquals(listOf<Long>(2), inserted.map { it.id })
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
    fun `given an empty repository i can insert a wow character with a blizzardId`() {
        runBlocking {
            val expected = listOf(basicWowEntity.copy(blizzardId = basicWowRequestWithBlizzardId.blizzardId!!))
            assertEquals(expected, repository.insert(listOf(basicWowRequestWithBlizzardId)))
        }
    }

    @Test
    fun `given a repository with a wow character, i can update it`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity))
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
            repository.withState(listOf(basicWowEntity))
            assertThrows<Exception> { repository.update(1, basicLolEntityEnrichedRequest) }
        }
    }

    @Test
    fun `given a repository of wow characters, i can retrieve one by id`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity, basicWowEntity2))
            assertEquals(basicWowEntity, repository.get(basicWowEntity.id))
            assertEquals(null, repository.get(9999))
        }
    }

    @Test
    fun `given a repository of wow characters, i can retrieve one by a character request`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity))
            val request: EntityRequest =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm)
            assertEquals(basicWowEntity, repository.get(request))
        }
    }

    @Test
    fun `given a repository of wow characters, i can retrieve one by an insert request`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity))
            val request: InsertEntityRequest =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm)
            assertEquals(basicWowEntity, repository.get(request))
        }
    }

    @Test
    fun `a wow character with the blizzard id of one in another region is a different character`() {
        runBlocking {
            val american = basicWowEntity2.copy(region = "us", blizzardId = basicWowEntity.blizzardId)
            repository.withState(listOf(basicWowEntity, american))

            assertEquals(basicWowEntity, repository.get(basicWowRequestWithBlizzardId as InsertEntityRequest))
            assertEquals(american, repository.get(basicWowRequestWithBlizzardId.copy(region = "us") as InsertEntityRequest))
        }
    }

    @Test
    fun `given a repository of wow characters, i can retrieve all of them`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity, basicWowEntity2))
            assertEquals(listOf(basicWowEntity, basicWowEntity2), repository.getAll())
        }
    }

    @Test
    fun `get characters to sync should filter WOW characters by staleness`() {
        runBlocking {
            val wowEntities = (1..3).map { WowEntity(it.toLong(), it.toString(), it.toString(), it.toString(), it.toLong()) }
            repository.withState(wowEntities)

            dataCacheRepository.withState(
                listOf(
                    DataCache(1, "", OffsetDateTime.now(), Game.WOW),
                    DataCache(2, "", OffsetDateTime.now().minusMinutes(31), Game.WOW)
                )
            )
            val res = repository.getOlderThan(30, Int.MAX_VALUE)

            assertEquals(setOf<Long>(2, 3), res.map { it.id }.toSet())
        }
    }

    @Test
    fun `searching wow characters finds the names that start with the text, shortest first`() {
        runBlocking {
            val characters = listOf("bolvar", "boa", "bo", "abo", "boz").mapIndexed { index, name ->
                basicWowEntity.copy(id = index + 1L, name = name, blizzardId = index + 1L)
            }
            repository.withState(characters)

            assertEquals(listOf("bo", "boa", "boz", "bolvar"), repository.search("BO", 10).map { it.name })
            assertEquals(listOf("bo", "boa"), repository.search("bo", 2).map { it.name })
        }
    }

    @Test
    fun `searching wow characters takes the wildcards literally`() {
        runBlocking {
            repository.withState(listOf(basicWowEntity))

            assertEquals(listOf(), repository.search("%a", 10))
            assertEquals(listOf(), repository.search("_a", 10))
        }
    }
}

class WowEntityInMemoryRepositoryTest : WowEntityRepositoryTestCommon<WowEntityInMemoryRepository>() {
    override val dataCacheRepository = DataCacheInMemoryRepository()
    override val repository: WowEntityInMemoryRepository by lazy {
        WowEntityInMemoryRepository(dataCacheRepository) {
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
class WowEntityDatabaseRepositoryTest : WowEntityRepositoryTestCommon<WowEntityDatabaseRepository>() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = WowEntityDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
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
