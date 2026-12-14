package com.kos.entities.groups.repository

import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.views.Game
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

abstract class GroupsRepositoryTest {
    abstract val repository: GroupsRepository

    abstract suspend fun createView(owner: String, game: Game): String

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
    fun `inserting a guild already tracked by another view of the same game keeps the first view tracking it`() {
        runBlocking {
            val viewA = createView("sanxei", Game.WOW)
            val viewB = createView("another-user", Game.WOW)

            repository.insert(WowGuild("guild", "realm", "region", 1L), viewA, Game.WOW)
            repository.insert(WowGuild("guild", "realm", "region", 1L), viewB, Game.WOW)

            assertEquals(listOf(viewA), repository.getTracked(Game.WOW).map { it.second })
        }
    }

    @Test
    fun `trackingViewId finds the view tracking a guild by its blizzard id and game`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW)
            repository.insert(WowGuild("old-name", "realm", "region", 1L), viewId, Game.WOW)

            assertEquals(viewId, repository.trackingViewId(WowGuild("new-name", "realm", "region", 1L), Game.WOW))
            assertNull(repository.trackingViewId(WowGuild("old-name", "realm", "region", 1L), Game.WOW_CLASSIC))
            assertNull(repository.trackingViewId(WowGuild("old-name", "realm", "region", 2L), Game.WOW))
        }
    }

    @Test
    fun `getGroup returns the guild a view tracks`() {
        runBlocking {
            val classicView = createView("sanxei", Game.WOW_CLASSIC)
            val foreverView = createView("sanxei", Game.WOW_FOREVER)
            val viewWithoutGuild = createView("sanxei", Game.WOW)
            val classicGuild = WowGuild("method", "nightslayer", "eu", 1L, WowClassicMode.ERA)
            val foreverGuild = WowForeverGuild("tsalab", "eu", 2L)
            repository.insert(classicGuild, classicView, Game.WOW_CLASSIC)
            repository.insert(foreverGuild, foreverView, Game.WOW_FOREVER)

            assertEquals(classicGuild, repository.getGroup(classicView))
            assertEquals(foreverGuild, repository.getGroup(foreverView))
            assertNull(repository.getGroup(viewWithoutGuild))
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
    @Test
    fun `findTracked doesn't match a guild of another realm`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW)
            repository.insert(WowGuild("method", "twisting-nether", "eu", 1L), viewId, Game.WOW)

            assertNull(repository.findTracked(WowEntityRequest("method", "eu", "draenor"), Game.WOW))
        }
    }

    @Test
    fun `findTracked finds a wow classic guild only in the mode it is tracked in`() {
        runBlocking {
            val viewId = createView("sanxei", Game.WOW_CLASSIC)
            val guild = WowGuild("sanxei guild", "nightslayer", "eu", 1L, WowClassicMode.ANNIVERSARY)
            repository.insert(guild, viewId, Game.WOW_CLASSIC)

            assertEquals(
                guild to viewId,
                repository.findTracked(
                    WowEntityRequest("sanxei guild", "eu", "nightslayer", mode = WowClassicMode.ANNIVERSARY),
                    Game.WOW_CLASSIC
                )
            )
            assertNull(
                repository.findTracked(
                    WowEntityRequest("sanxei guild", "eu", "nightslayer", mode = WowClassicMode.ERA),
                    Game.WOW_CLASSIC
                )
            )
        }
    }

    @Test
    fun `the same blizzard guild id can be tracked independently in each wow classic mode`() {
        runBlocking {
            val anniversaryView = createView("sanxei", Game.WOW_CLASSIC)
            val eraView = createView("sanxei", Game.WOW_CLASSIC)
            val anniversaryGuild = WowGuild("sanxei guild", "nightslayer", "eu", 1L, WowClassicMode.ANNIVERSARY)
            val eraGuild = anniversaryGuild.copy(mode = WowClassicMode.ERA)

            repository.insert(anniversaryGuild, anniversaryView, Game.WOW_CLASSIC)
            repository.insert(eraGuild, eraView, Game.WOW_CLASSIC)

            assertEquals(
                setOf(anniversaryGuild to anniversaryView, eraGuild to eraView),
                repository.getTracked(Game.WOW_CLASSIC).toSet()
            )
            assertEquals(eraView, repository.trackingViewId(eraGuild, Game.WOW_CLASSIC))
            assertNull(
                repository.trackingViewId(anniversaryGuild.copy(mode = WowClassicMode.ERA_HARDCORE), Game.WOW_CLASSIC)
            )
        }
    }

    @Test
    fun `findTracked never matches a lol request`() {
        runBlocking {
            assertNull(repository.findTracked(LolEntityRequest("method", "EUW"), Game.LOL))
        }
    }

    @Test
    fun `state returns every tracked guild with its view and game`() {
        runBlocking {
            val retailView = createView("sanxei", Game.WOW)
            val foreverView = createView("sanxei", Game.WOW_FOREVER)
            val state = GroupsState(
                listOf(
                    Triple(WowGuild("method", "twisting-nether", "eu", 1L), retailView, Game.WOW),
                    Triple(WowForeverGuild("tsalab", "eu", 2L), foreverView, Game.WOW_FOREVER)
                )
            )

            repository.withState(state)

            assertEquals(state.groups.toSet(), repository.state().groups.toSet())
        }
    }
}
