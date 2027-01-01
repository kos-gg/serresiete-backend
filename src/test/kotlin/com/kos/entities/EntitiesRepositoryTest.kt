package com.kos.entities

import com.kos.datacache.DataCache
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.datacache.repository.DataCacheRepository
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicLolEntityEnrichedRequest
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity2
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntitiesTestHelper.basicWowRequest
import com.kos.entities.EntitiesTestHelper.basicWowRequestWithBlizzardId
import com.kos.entities.EntitiesTestHelper.emptyEntitiesState
import com.kos.entities.domain.*
import com.kos.entities.repository.EntitiesDatabaseRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.Game
import com.kos.views.ViewEntity
import com.kos.views.ViewsTestHelper.basicSimpleLolView
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.repository.ViewsDatabaseRepository
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsRepository
import com.kos.views.repository.ViewsState
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.OffsetDateTime
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.jupiter.api.assertThrows

/**
 * Per-game persistence behavior (type validation, uniqueness, staleness budgeting, etc.) is covered by
 * WowEntityRepositoryTest / WowClassicEntityRepositoryTest / LolEntityRepositoryTest. This suite only exercises
 * that EntitiesRepository correctly dispatches each interface method to the right game, plus the cross-game
 * concerns (delete, state/withState, getViewsFromEntity) that live outside any single GameEntityRepository.
 */
abstract class EntitiesRepositoryTestCommon {

    abstract val repository: EntitiesRepository
    abstract val dataCacheRepository: DataCacheRepository
    abstract val viewsRepository: ViewsRepository

    @Test
    fun `given an empty repository i can insert wow characters`() {
        runBlocking {
            val expected = listOf(basicWowEntity)
            assertEquals(expected, repository.insert(listOf(basicWowRequestWithBlizzardId), Game.WOW))
        }
    }

    @Test
    fun `given an empty repository, I can't insert characters when game does not match`() {
        runBlocking {
            assertThrows<Exception> { repository.insert(listOf(basicLolEntityEnrichedRequest), Game.WOW) }
            assertThrows<Exception> { repository.insert(listOf(basicWowRequest), Game.LOL) }
            assertEquals(emptyEntitiesState, repository.state())
        }
    }

    @Test
    fun `given a repository with a wow character, i can update it`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))
            val updatedName = "camilo"
            val updatedRegion = "eu"
            val updatedRealm = "stitches"
            val request = WowEntityRequest(updatedName, updatedRegion, updatedRealm)
            val update = repository.update(1, request, Game.WOW)
            assertEquals(1, update)
            val updated = repository.state().wowEntities.first()
            assertEquals(updatedName, updated.name)
            assertEquals(updatedRegion, updated.region)
            assertEquals(updatedRealm, updated.realm)
        }
    }

    @Test
    fun `given a repository with characters of multiple types, I can retrieve them one by one`() {
        runBlocking {
            val wowClassicEntity = basicWowClassicEntity.copy(id = 2)
            val lolEntity = basicLolEntity.copy(id = 3)
            repository.withState(
                EntitiesState(
                    listOf(basicWowEntity),
                    listOf(wowClassicEntity),
                    listOf(lolEntity)
                )
            )
            assertEquals(basicWowEntity, repository.get(basicWowEntity.id, Game.WOW))
            assertEquals(wowClassicEntity, repository.get(wowClassicEntity.id, Game.WOW_CLASSIC))
            assertEquals(lolEntity, repository.get(lolEntity.id, Game.LOL))
        }
    }

    @Test
    fun `given a repository of characters i can retrieve a character by a character or insert request`() {
        runBlocking {
            val wowClassicEntity = basicWowClassicEntity.copy(id = 2)
            val lolEntity = basicLolEntity.copy(id = 3)
            repository.withState(
                EntitiesState(
                    listOf(basicWowEntity),
                    listOf(wowClassicEntity),
                    listOf(lolEntity)
                )
            )

            val wowCharacterRequest: InsertEntityRequest =
                WowEntityRequest(basicWowEntity.name, basicWowEntity.region, basicWowEntity.realm)
            assertEquals(basicWowEntity, repository.get(wowCharacterRequest, Game.WOW))
            val wowClassicRequest: InsertEntityRequest =
                WowEntityRequest(wowClassicEntity.name, wowClassicEntity.region, wowClassicEntity.realm, mode = wowClassicEntity.mode)
            assertEquals(wowClassicEntity, repository.get(wowClassicRequest, Game.WOW_CLASSIC))

            assertEquals(lolEntity, repository.get(LolEntityRequest("GTP ZeroMVPs", "WOW"), Game.LOL))
        }
    }

    @Test
    fun `given a repository with characters of multiple types, I can retrieve all of them`() {
        runBlocking {
            val classicEntity = basicWowClassicEntity.copy(id = 3)
            val lolEntity = basicLolEntity.copy(id = 4)
            val repo = repository.withState(
                EntitiesState(
                    listOf(basicWowEntity, basicWowEntity2),
                    listOf(classicEntity),
                    listOf(lolEntity)
                )
            )
            assertEquals(listOf(basicWowEntity, basicWowEntity2), repo.get(Game.WOW))
            assertEquals(listOf(classicEntity), repo.get(Game.WOW_CLASSIC))
            assertEquals(listOf(lolEntity), repo.get(Game.LOL))
        }
    }

    @Test
    fun `getEntitiesOlderThan dispatches to the requested game`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))
            val res = repository.getEntitiesOlderThan(Game.WOW, 30, Int.MAX_VALUE)
            assertEquals(listOf(basicWowEntity), res)
        }
    }

    @Test
    fun `given a repository with a character, I can delete it`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))
            repository.delete(basicWowEntity.id)
            assertEquals(listOf(), repository.state().wowEntities)
        }
    }

    @Test
    fun `given a repository with character present in views, I can retrieve those views`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))
            val viewWithEntities = basicSimpleWowView.copy(entitiesIds = listOf(basicWowEntity.id))
            viewsRepository.withState(
                ViewsState(
                    listOf(viewWithEntities),
                    viewWithEntities.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") })
            )
            val views = repository.getViewsFromEntity(basicWowEntity.id, Game.WOW)
            assertEquals(listOf(basicSimpleWowView.id), views)
        }
    }

    private val neverCachedWowEntity = WowEntity(3, "zeta", "eu", "zuljin", 3)
    private val oldestCache = OffsetDateTime.parse("2026-11-29T10:00:00Z")
    private val middleCache = OffsetDateTime.parse("2026-11-29T11:00:00Z")
    private val newestCache = OffsetDateTime.parse("2026-11-29T12:00:00Z")

    private suspend fun withTrackedWowEntities() {
        repository.withState(EntitiesState(listOf(basicWowEntity, basicWowEntity2, neverCachedWowEntity), listOf(), listOf()))
        dataCacheRepository.withState(
            listOf(
                DataCache(basicWowEntity.id, "{}", oldestCache, Game.WOW),
                DataCache(basicWowEntity.id, "{}", newestCache, Game.WOW),
                DataCache(basicWowEntity2.id, "{}", middleCache, Game.WOW),
                DataCache(neverCachedWowEntity.id, "{}", oldestCache, Game.WOW_CLASSIC),
            )
        )
        val wowView1 = basicSimpleWowView.copy(id = "1", entitiesIds = listOf(basicWowEntity.id, basicWowEntity2.id))
        val wowView2 = basicSimpleWowView.copy(id = "2", entitiesIds = listOf(basicWowEntity.id))
        val lolView = basicSimpleLolView.copy(id = "3", entitiesIds = listOf(basicWowEntity.id))
        val views = listOf(wowView1, wowView2, lolView)
        viewsRepository.withState(
            ViewsState(views, views.flatMap { view -> view.entitiesIds.map { ViewEntity(it, view.id, null) } })
        )
    }

    private fun trackedQuery(name: String? = null, page: Int? = null, limit: Int? = null, includeMetadata: Boolean = false) =
        GetTrackedEntitiesQuery(Game.WOW, name, page, limit, includeMetadata)

    @Test
    fun `tracked entities are sorted never cached first and then by oldest latest cache, with their views count`() {
        runBlocking {
            withTrackedWowEntities()
            val expected = GetTrackedEntitiesResponse(
                null,
                listOf(
                    TrackedEntity(neverCachedWowEntity, null, 0),
                    TrackedEntity(basicWowEntity2, middleCache, 1),
                    TrackedEntity(basicWowEntity, newestCache, 2),
                )
            )
            assertEquals(expected, repository.getTracked(trackedQuery()))
        }
    }

    @Test
    fun `tracked entities with the same latest cache are sorted by id`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity, basicWowEntity2), listOf(), listOf()))
            dataCacheRepository.withState(
                listOf(
                    DataCache(basicWowEntity2.id, "{}", oldestCache, Game.WOW),
                    DataCache(basicWowEntity.id, "{}", oldestCache, Game.WOW),
                )
            )
            assertEquals(
                listOf(basicWowEntity, basicWowEntity2),
                repository.getTracked(trackedQuery()).records.map { it.entity }
            )
        }
    }

    @Test
    fun `tracked entities can be filtered by a case insensitive part of their name`() {
        runBlocking {
            withTrackedWowEntities()
            val expected = GetTrackedEntitiesResponse(
                TrackedEntitiesMetadata(1),
                listOf(TrackedEntity(basicWowEntity, newestCache, 2))
            )
            assertEquals(expected, repository.getTracked(trackedQuery(name = "KARo", includeMetadata = true)))
        }
    }

    @Test
    fun `tracked entities are paginated after sorting and the metadata counts every filtered entity`() {
        runBlocking {
            withTrackedWowEntities()
            val expected = GetTrackedEntitiesResponse(
                TrackedEntitiesMetadata(3),
                listOf(TrackedEntity(basicWowEntity, newestCache, 2))
            )
            assertEquals(expected, repository.getTracked(trackedQuery(page = 2, limit = 2, includeMetadata = true)))
            assertEquals(
                listOf(neverCachedWowEntity, basicWowEntity2),
                repository.getTracked(trackedQuery(limit = 2)).records.map { it.entity }
            )
        }
    }

    @Test
    fun `tracked entities of a game without entities is empty`() {
        runBlocking {
            withTrackedWowEntities()
            assertEquals(
                GetTrackedEntitiesResponse(TrackedEntitiesMetadata(0), listOf()),
                repository.getTracked(GetTrackedEntitiesQuery(Game.LOL, null, null, null, true))
            )
        }
    }

    @Test
    fun `searching wow characters finds the names that start with the text, shortest first`() {
        runBlocking {
            val characters = listOf("bolvar", "boa", "bo", "abo", "boz").mapIndexed { index, name ->
                basicWowEntity.copy(id = index + 1L, name = name, blizzardId = index + 1L)
            }
            repository.withState(EntitiesState(characters, listOf(), listOf(basicLolEntity.copy(id = 6, name = "bo"))))

            assertEquals(listOf("bo", "boa", "boz", "bolvar"), repository.searchWow("BO", 10).map { it.name })
            assertEquals(listOf("bo", "boa"), repository.searchWow("bo", 2).map { it.name })
        }
    }

    @Test
    fun `searching wow characters takes the wildcards literally`() {
        runBlocking {
            repository.withState(EntitiesState(listOf(basicWowEntity), listOf(), listOf()))

            assertEquals(listOf(), repository.searchWow("%a", 10))
            assertEquals(listOf(), repository.searchWow("_a", 10))
        }
    }

    @Test
    fun `searching wow forever characters matches the start of the name and of the surname, shortest first`() {
        runBlocking {
            val characters = listOf(
                "bolvar" to "tarde", "bo" to "tardenoche", "bo" to "tarde", "bo" to "noche", "abo" to "tarde"
            ).mapIndexed { index, (name, surname) ->
                WowForeverEntity(index + 1L, name, surname, "eu", index + 1L)
            }
            repository.withState(EntitiesState(listOf(), listOf(), listOf(), characters))

            suspend fun search(name: String, surname: String, limit: Int = 10) =
                repository.searchWowForever(name, surname, limit).map { "${it.name} ${it.surname}" }

            assertEquals(listOf("bo noche", "bo tarde", "bo tardenoche", "bolvar tarde"), search("BO", ""))
            assertEquals(listOf("bo tarde", "bo tardenoche", "bolvar tarde"), search("bo", "TA"))
            assertEquals(listOf("bo noche"), search("bo", "", 1))
            assertEquals(listOf(), search("bo", "%a"))
        }
    }
}

class EntitiesInMemoryRepositoryTest : EntitiesRepositoryTestCommon() {
    override val dataCacheRepository = DataCacheInMemoryRepository()
    override val viewsRepository = ViewsInMemoryRepository()
    override val repository = EntitiesInMemoryRepository(dataCacheRepository, viewsRepository)

    @BeforeEach
    fun beforeEach() {
        repository.clear()
        dataCacheRepository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EntitiesDatabaseRepositoryTest : EntitiesRepositoryTestCommon() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = EntitiesDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    override val dataCacheRepository = DataCacheDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    override val viewsRepository = ViewsDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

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
