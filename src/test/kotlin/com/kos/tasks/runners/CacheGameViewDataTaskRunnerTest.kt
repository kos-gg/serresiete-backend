package com.kos.tasks.runners

import arrow.core.Either
import com.kos.clients.NetworkError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.riot.RiotClient
import com.kos.credentials.CredentialsService
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.datacache.TestHelper.wowClassicDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesService
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.EntityResolverProvider
import com.kos.entities.ThirdPartyCallFailed
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.entities.sync.EntitySynchronizer
import com.kos.entities.sync.EntitySynchronizerProvider
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.leases.LeasesInMemoryRepository
import com.kos.leases.LeasesRepository
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.lol.LolEntitySynchronizer
import com.kos.sources.wowclassic.WowClassicEntitySynchronizer
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.tasks.TaskFailed
import com.kos.views.Game
import com.kos.views.SimpleView
import com.kos.views.ViewsService
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Duration
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CacheGameViewDataTaskRunnerTest {

    private val viewsRepo = ViewsInMemoryRepository()
    private val riotClient = mock(RiotClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val wowItemsDatabaseRepository = mock(WowItemsDatabaseRepository::class.java)
    private val dataCacheRepo = DataCacheInMemoryRepository()
    private val entitiesRepo = EntitiesInMemoryRepository()
    private val entitiesService = EntitiesService(
        entitiesRepo,
        EntityResolverProvider(
            wowResolver = mock(),
            wowClassicResolver = mock(),
            lolResolver = LolEntityResolver(entitiesRepo, riotClient),
            wowForeverResolver = mock()
        ),
        mock(),
        mock()
    )
    private val entitySynchronizerProvider = EntitySynchronizerProvider(
        wowSynchronizer = mock(),
        wowClassicSynchronizer = WowClassicEntitySynchronizer(
            dataCacheRepo,
            blizzardClient,
            wowItemsDatabaseRepository
        ),
        lolSynchronizer = LolEntitySynchronizer(dataCacheRepo, riotClient),
        wowForeverSynchronizer = mock()
    )
    private val viewsService = ViewsService(
        viewsRepo,
        entitiesService,
        mock(),
        mock(),
        CredentialsService(CredentialsInMemoryRepository()),
        EventStoreInMemory()
    )
    private val cooldownSeconds = 300L
    private val runner = CacheGameViewDataTaskRunner(
        viewsService, entitiesService, entitySynchronizerProvider, LeasesInMemoryRepository(), cooldownSeconds
    )

    private val lolView = SimpleView("test-view", "Test View", listOf("sanxei"), false, emptyList(), Game.LOL, false)
    private val wowClassicView =
        SimpleView(
            "wohc-view",
            "WowClassic View",
            listOf("sanxei"),
            false,
            listOf(basicWowClassicEntity.id),
            Game.WOW_CLASSIC,
            false
        )

    @Test
    fun `view entities are synced and task is recorded as successful`() = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))

        val result = runner.run(mapOf("viewId" to lolView.id, "client" to "sanxei"))

        assertNotNull(result.getOrNull()?.retryAfter)
    }

    @Test
    fun `task fails when viewId argument is missing`() = runBlocking {

        val result = runner.run(null)

        assertEquals(Either.Left(TaskFailed("viewId argument is required")), result)
    }

    @Test
    fun `task fails when view does not exist`() = runBlocking {

        val result = runner.run(mapOf("viewId" to "non-existent", "client" to "sanxei"))

        assertEquals(Either.Left(TaskFailed("view non-existent not found")), result)
    }

    @Test
    fun `task fails without syncing when the client does not own the view`(): Unit = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))

        val result = runner.run(mapOf("viewId" to lolView.id, "client" to "olduser"))

        assertEquals(Either.Left(TaskFailed("olduser does not own view ${lolView.id}")), result)
        assertNull(viewsRepo.get(lolView.id)?.lastSyncedAt)
    }

    @Test
    fun `any view is synced when there is no client to check`() = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))

        val result = runner.run(mapOf("viewId" to lolView.id))

        assertTrue(result.isRight())
    }

    @Test
    fun `task warns with retryAfter when view synced recently`(): Unit = runBlocking {
        val recentlySynced = lolView.copy(lastSyncedAt = OffsetDateTime.now().minusSeconds(10))
        viewsRepo.withState(ViewsState(listOf(recentlySynced), emptyList()))

        val result = runner.run(mapOf("viewId" to recentlySynced.id, "client" to "sanxei"))

        assertNotNull(result.leftOrNull()?.retryAfter)
        assertEquals(true, result.leftOrNull()?.isWarning)
    }

    @Test
    fun `a failed sync has to wait too`(): Unit = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))
        val failure = ThirdPartyCallFailed(1, NetworkError("riot is down"))
        val synchronizer = mock(EntitySynchronizer::class.java)
        whenever(synchronizer.synchronize(emptyList())).thenReturn(listOf(failure))
        val failingRunner = CacheGameViewDataTaskRunner(
            viewsService,
            entitiesService,
            EntitySynchronizerProvider(mock(), mock(), lolSynchronizer = synchronizer, mock()),
            LeasesInMemoryRepository(),
            cooldownSeconds
        )

        val failed = failingRunner.run(mapOf("viewId" to lolView.id, "client" to "sanxei"))
        val retried = failingRunner.run(mapOf("viewId" to lolView.id, "client" to "sanxei"))

        assertEquals(Either.Left(TaskFailed(failure.error(), isWarning = true)), failed)
        assertNotNull(retried.leftOrNull()?.retryAfter)
        assertEquals(true, retried.leftOrNull()?.isWarning)
        verify(synchronizer).synchronize(emptyList())
    }

    @Test
    fun `only one of the simultaneous syncs of a view is let through`(): Unit = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val synchronizer = mock(EntitySynchronizer::class.java)
        whenever(synchronizer.synchronize(emptyList())).doSuspendableAnswer {
            started.complete(Unit)
            finish.await()
            emptyList()
        }
        val slowRunner = CacheGameViewDataTaskRunner(
            viewsService,
            entitiesService,
            EntitySynchronizerProvider(mock(), mock(), lolSynchronizer = synchronizer, mock()),
            LeasesInMemoryRepository(),
            cooldownSeconds
        )

        val first = async { slowRunner.run(mapOf("viewId" to lolView.id, "client" to "sanxei")) }
        started.await()
        val second = slowRunner.run(mapOf("viewId" to lolView.id, "client" to "sanxei"))
        finish.complete(Unit)

        assertEquals(true, second.leftOrNull()?.isWarning)
        assertTrue(first.await().isRight())
    }

    @Test
    fun `a sync that finished just before taking the lease starts the cooldown too`(): Unit = runBlocking {
        viewsRepo.withState(ViewsState(listOf(lolView), emptyList()))
        val leasesAfterAnotherSync = object : LeasesRepository by LeasesInMemoryRepository() {
            override suspend fun tryAcquireOrRenew(name: String, holder: String, ttl: Duration): Boolean {
                viewsRepo.updateLastSyncedAt(lolView.id, OffsetDateTime.now())
                return true
            }
        }
        val lateRunner = CacheGameViewDataTaskRunner(
            viewsService, entitiesService, entitySynchronizerProvider, leasesAfterAnotherSync, cooldownSeconds
        )

        val result = lateRunner.run(mapOf("viewId" to lolView.id))

        assertEquals("view ${lolView.id} was synced recently", result.leftOrNull()?.detail)
    }

    @Test
    fun `dead wow classic entities are non-fatal and task is recorded as successful`() = runBlocking {
        entitiesRepo.withState(EntitiesState(listOf(), listOf(basicWowClassicEntity), listOf()))
        dataCacheRepo.withState(
            listOf(
                wowClassicDataCache.copy(
                    data = wowClassicDataCache.data.replace(
                        """"isDead": false""",
                        """"isDead": true"""
                    )
                )
            )
        )
        viewsRepo.withState(ViewsState(listOf(wowClassicView), emptyList()))

        val result = runner.run(mapOf("viewId" to wowClassicView.id, "client" to "sanxei"))

        assertTrue(result.isRight())
    }
}
