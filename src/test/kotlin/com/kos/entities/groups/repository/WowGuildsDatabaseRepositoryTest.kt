package com.kos.entities.groups.repository

import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.views.Game
import com.kos.views.repository.ViewsDatabaseRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WowGuildsDatabaseRepositoryTest {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    private val db = Database.connect(embeddedPostgres.postgresDatabase)
    private val viewsRepository = ViewsDatabaseRepository(db)
    private val repository = WowGuildsDatabaseRepository(db)

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    private suspend fun createView(owner: String, game: Game): String {
        val id = UUID.randomUUID().toString()
        viewsRepository.create(id, "view-$id", owner, listOf(), game, false, null)
        return id
    }

    @Test
    fun `redelivering the same guild insert for the same view succeeds as a no-op`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW)

            repository.insert(WowGuild("guild", "realm", "region", 1L), viewId, Game.WOW)
            repository.insert(WowGuild("guild", "realm", "region", 1L), viewId, Game.WOW)

            assertEquals(listOf(viewId), repository.getTracked(Game.WOW).map { it.second })
        }
    }

    @Test
    fun `inserting the same guild for a second view succeeds and both views are tracked`() {
        runBlocking {
            val viewA = createView("sanxei", Game.WOW)
            val viewB = createView("sanxei", Game.WOW)

            val first = repository.insert(WowGuild("guild", "realm", "region", 1L), viewA, Game.WOW)
            assertEquals(Unit, first)

            val second = repository.insert(WowGuild("guild", "realm", "region", 1L), viewB, Game.WOW)
            assertEquals(Unit, second)

            val trackedViewIds = repository.getTracked(Game.WOW).map { it.second }.toSet()
            assertEquals(setOf(viewA, viewB), trackedViewIds)
        }
    }

    @Test
    fun `deleting a view that tracks a guild cascades and removes the tracking row, but leaves other views' rows intact`() {
        runBlocking {
            val viewA = createView("sanxei", Game.WOW)
            val viewB = createView("sanxei", Game.WOW)
            repository.insert(WowGuild("guild", "realm", "region", 1L), viewA, Game.WOW)
            repository.insert(WowGuild("guild", "realm", "region", 1L), viewB, Game.WOW)

            viewsRepository.delete(viewA)

            val trackedViewIds = repository.getTracked(Game.WOW).map { it.second }.toSet()
            assertEquals(setOf(viewB), trackedViewIds)
        }
    }

    @Test
    fun `findTracked returns null when no guild matches`() {
        runBlocking {
            assertNull(repository.findTracked(WowEntityRequest("guild", "region", "realm"), Game.WOW))
        }
    }

    @Test
    fun `findTracked finds an already-tracked guild case-insensitively`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW)
            repository.insert(WowGuild("Method", "Twisting-Nether", "EU", 1L), viewId, Game.WOW)

            val found = repository.findTracked(WowEntityRequest("method", "eu", "twisting-nether"), Game.WOW)

            assertEquals("method" to viewId, found?.let { it.first.name to it.second })
        }
    }

    @Test
    fun `findTracked doesn't reuse a wow classic guild because its mode isn't stored`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW_CLASSIC)
            repository.insert(WowGuild("method", "twisting-nether", "eu", 1L), viewId, Game.WOW_CLASSIC)

            val request = WowEntityRequest("method", "eu", "twisting-nether", mode = WowClassicMode.ERA)

            assertNull(repository.findTracked(request, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `the same blizzard guild id can be tracked independently for wow and wow_classic`() {
        runBlocking {
            val wowView = createView("sanxei", Game.WOW)
            val wowClassicView = createView("sanxei", Game.WOW_CLASSIC)

            val wowInsert = repository.insert(WowGuild("guild", "realm", "region", 1L), wowView, Game.WOW)
            val wowClassicInsert = repository.insert(WowGuild("guild", "realm", "region", 1L), wowClassicView, Game.WOW_CLASSIC)

            assertEquals(Unit, wowInsert)
            assertEquals(Unit, wowClassicInsert)
        }
    }

    @Test
    fun `getGuilds only returns guilds tracked for the requested game`() {
        runBlocking {
            val wowView = createView("sanxei", Game.WOW)
            val wowClassicView = createView("sanxei", Game.WOW_CLASSIC)

            repository.insert(WowGuild("wow-guild", "realm", "region", 1L), wowView, Game.WOW)
            repository.insert(WowGuild("hc-guild", "realm", "region", 2L), wowClassicView, Game.WOW_CLASSIC)

            val wowGuilds = repository.getTracked(Game.WOW)

            assertEquals(1, wowGuilds.size)
            assertEquals("wow-guild", wowGuilds.single().first.name)
        }
    }

    @Test
    fun `a wow forever guild is stored without realm and found as a wow forever guild`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW_FOREVER)
            repository.insert(WowForeverGuild("TSALAB", "EU", 104078L), viewId, Game.WOW_FOREVER)

            assertEquals(
                WowForeverGuild("tsalab", "eu", 104078L) to viewId,
                repository.findTracked(WowForeverEntityRequest(name = "tsalab", region = "eu"), Game.WOW_FOREVER)
            )
            assertEquals(listOf(WowForeverGuild("tsalab", "eu", 104078L) to viewId), repository.getTracked(Game.WOW_FOREVER))
        }
    }

    @Test
    fun `wow guilds and wow forever guilds are listed separately`() {
        runBlocking {
            val retailView = createView("sanxei", Game.WOW)
            val foreverView = createView("sanxei", Game.WOW_FOREVER)
            repository.insert(WowGuild("method", "twisting-nether", "eu", 1L), retailView, Game.WOW)
            repository.insert(WowForeverGuild("tsalab", "eu", 2L), foreverView, Game.WOW_FOREVER)

            assertEquals(listOf(WowGuild("method", "twisting-nether", "eu", 1L) to retailView), repository.getTracked(Game.WOW))
            assertEquals(listOf(WowForeverGuild("tsalab", "eu", 2L) to foreverView), repository.getTracked(Game.WOW_FOREVER))
            assertNull(repository.findTracked(WowEntityRequest("tsalab", "eu", "twisting-nether"), Game.WOW_FOREVER))
        }
    }
}
