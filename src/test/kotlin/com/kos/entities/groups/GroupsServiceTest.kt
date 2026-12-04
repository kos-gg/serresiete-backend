package com.kos.entities.groups

import kotlin.test.assertSame
import kotlin.test.assertFailsWith
import com.kos.entities.domain.WowForeverEntityRequest
import arrow.core.Either
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toGuildRoster
import com.kos.clients.domain.GetWowRosterResponse
import com.kos.clients.domain.WowGuildResponse
import com.kos.common.error.ThirdPartyUnavailable
import com.kos.entities.domain.*
import com.kos.entities.groups.GuildExistsResponse
import com.kos.entities.groups.GroupUpdater
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository
import com.kos.sources.wowforever.WowForeverGuildResolver
import com.kos.views.Game
import com.kos.views.repository.ViewsInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.*
import org.mockito.kotlin.verifyNoInteractions
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class GroupsServiceTest {
    private val blizzardClient = mock(BlizzardClient::class.java)

    @Test
    fun `exists returns the guild payload when the guild exists`() {
        runBlocking {
            `when`(blizzardClient.getRetailGuildRoster("eu", "twisting-nether", "Method")).thenReturn(
                Either.Right(
                    GetWowRosterResponse(listOf(), WowGuildResponse(999)).toGuildRoster()
                )
            )

            val groupsService = createService()

            val result = groupsService.exists(WowEntityRequest("Method", "eu", "twisting-nether"), Game.WOW)

            result.onLeft { fail() }.onRight { res ->
                assertEquals(WowGuild("method", "twisting-nether", "eu", 999), res.guild)
            }
        }
    }

    @Test
    fun `exists returns a tracked guild without asking blizzard`() {
        runBlocking {
            val groupsService = createService()
            groupsService.insert(WowGuild("method", "twisting-nether", "eu", 999), "view-1", Game.WOW)

            val result = groupsService.exists(WowEntityRequest("Method", "eu", "twisting-nether"), Game.WOW)

            result.onLeft { fail() }.onRight { res ->
                assertEquals(WowGuild("method", "twisting-nether", "eu", 999), res.guild)
            }
            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `exists returns a null guild when it doesn't exist`() {
        runBlocking {
            `when`(blizzardClient.getRetailGuildRoster("eu", "twisting-nether", "Method"))
                .thenReturn(Either.Left(NotFound))

            val groupsService = createService()

            val result = groupsService.exists(WowEntityRequest("Method", "eu", "twisting-nether"), Game.WOW)

            result.onLeft { fail() }.onRight { res ->
                assertEquals(null, res.guild)
            }
        }
    }

    @Test
    fun `exists reports the third party as unavailable when blizzard can't be reached`() {
        runBlocking {
            `when`(blizzardClient.getRetailGuildRoster("eu", "twisting-nether", "Method"))
                .thenReturn(Either.Left(TimeoutError("Request timeout has expired")))

            val groupsService = createService()

            val result = groupsService.exists(WowEntityRequest("Method", "eu", "twisting-nether"), Game.WOW)

            assertEquals(Either.Left(ThirdPartyUnavailable), result)
        }
    }

    @Test
    fun `exists checks a wow forever guild in the forever roster`() {
        runBlocking {
            `when`(blizzardClient.getForeverGuildRoster("eu", "tsalab"))
                .thenReturn(Either.Right(WowForeverGuildRoster(104078, listOf())))

            val groupsService = createService()

            val result = groupsService.exists(WowForeverEntityRequest(name = "tsalab", region = "eu"), Game.WOW_FOREVER)

            assertEquals(Either.Right(GuildExistsResponse(WowForeverGuild("tsalab", "eu", 104078))), result)
        }
    }

    @Test
    fun `exists returns a tracked wow forever guild without asking blizzard`() {
        runBlocking {
            val groupsService = createService()
            groupsService.insert(WowForeverGuild("tsalab", "eu", 104078), "view-1", Game.WOW_FOREVER)

            val result = groupsService.exists(WowForeverEntityRequest(name = "tsalab", region = "eu"), Game.WOW_FOREVER)

            assertEquals(Either.Right(GuildExistsResponse(WowForeverGuild("tsalab", "eu", 104078))), result)
            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `exists doesn't confuse a tracked retail guild with a wow forever guild of the same name`() {
        runBlocking {
            `when`(blizzardClient.getForeverGuildRoster("eu", "method")).thenReturn(Either.Left(NotFound))
            val groupsService = createService()
            groupsService.insert(WowGuild("method", "twisting-nether", "eu", 999), "view-1", Game.WOW)

            val result = groupsService.exists(WowForeverEntityRequest(name = "method", region = "eu"), Game.WOW_FOREVER)

            assertEquals(Either.Right(GuildExistsResponse(null)), result)
        }
    }

    @Test
    fun `update only updates the groups tracked for the game`() {
        runBlocking {
            `when`(blizzardClient.getForeverGuildRoster("eu", "tsalab"))
                .thenReturn(Either.Right(WowForeverGuildRoster(104078, listOf())))
            val groupsService = createService()
            groupsService.insert(WowGuild("method", "twisting-nether", "eu", 999), "view-1", Game.WOW)
            groupsService.insert(WowForeverGuild("tsalab", "eu", 104078), "view-2", Game.WOW_FOREVER)

            assertEquals(listOf(), groupsService.update(Game.WOW_FOREVER))
            verify(blizzardClient).getForeverGuildRoster("eu", "tsalab")
            verifyNoMoreInteractions(blizzardClient)
        }
    }

    @Test
    fun `resolve uses the resolver of the group's game`() {
        runBlocking {
            val wowResolver = mock(GroupResolver::class.java)
            val classicResolver = mock(GroupResolver::class.java)
            val request = WowEntityRequest("method", "eu", "twisting-nether")
            val resolved = ResolvedGroup(WowGuild("method", "twisting-nether", "eu", 999), listOf(), listOf<Pair<WowEntityRequest, Entity>>())
            `when`(classicResolver.resolve(request)).thenReturn(resolved)
            val groupsService = GroupsService(
                WowGuildsInMemoryRepository(),
                mapOf(Game.WOW to GroupSource(wowResolver, mock()), Game.WOW_CLASSIC to GroupSource(classicResolver, mock()))
            )

            assertSame(resolved, groupsService.resolve(request, Game.WOW_CLASSIC))
            verifyNoInteractions(wowResolver)
        }
    }

    @Test
    fun `lol has no groups`() {
        runBlocking {
            val groupsService = createService()

            assertFailsWith<IllegalStateException> { groupsService.update(Game.LOL) }
        }
    }

    private fun createService(): GroupsService {
        val entitiesRepository = EntitiesInMemoryRepository()
        val viewsRepository = ViewsInMemoryRepository()
        val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, WowSeasonInMemoryRepository())
        val wowForeverGuildResolver = WowForeverGuildResolver(entitiesRepository, blizzardClient)

        return GroupsService(
            WowGuildsInMemoryRepository(),
            mapOf(
                Game.WOW to GroupSource(
                    wowGuildResolver,
                    GroupUpdater(wowGuildResolver, entitiesRepository, viewsRepository),
                    wowGuildResolver
                ),
                Game.WOW_FOREVER to GroupSource(
                    wowForeverGuildResolver,
                    GroupUpdater(wowForeverGuildResolver, entitiesRepository, viewsRepository),
                    wowForeverGuildResolver
                )
            )
        )
    }
}
