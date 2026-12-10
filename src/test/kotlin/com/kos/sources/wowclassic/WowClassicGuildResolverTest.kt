package com.kos.sources.wowclassic

import com.kos.entities.groups.WowGuild
import arrow.core.Either
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toGuildRoster
import com.kos.clients.domain.GetWowRosterResponse
import com.kos.clients.domain.WowCharacterResponse
import com.kos.clients.domain.WowGuildResponse
import com.kos.clients.domain.WowMemberResponse
import com.kos.datacache.BlizzardMockHelper
import com.kos.entities.EntitiesTestHelper.basicWowClassicRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import com.kos.eventsourcing.subscriptions.ExpectedFailure

class WowClassicGuildResolverTest {
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val entitiesRepository = EntitiesInMemoryRepository()
    private val guildResolver = WowClassicGuildResolver(
        entitiesRepository,
        blizzardClient,
        WowClassicEntityResolver(entitiesRepository, blizzardClient)
    )
    private val basicWowRequest = basicWowClassicRequest
    private val mode = WowClassicMode.ERA_HARDCORE
    private val guildRequest = WowEntityRequest("Sanxei Guild", basicWowRequest.region, basicWowRequest.realm, mode = mode)

    @Test
    fun `resolves the roster members in the guild's mode and returns the guild payload`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(
                    Either.Right(
                        GetWowRosterResponse(
                            listOf(WowMemberResponse(WowCharacterResponse(basicWowRequest.name, 60))),
                            WowGuildResponse(999)
                        ).toGuildRoster()
                    )
                )
            `when`(
                blizzardClient.getClassicProfile(mode, basicWowRequest.region, basicWowRequest.realm, basicWowRequest.name)
            ).thenReturn(BlizzardMockHelper.getCharacterProfile(basicWowRequest))

            guildResolver.resolve(guildRequest)
                .let { res ->
                    assertEquals(listOf(basicWowRequest.name), res.newMembers.map { it.name })
                    assertEquals(listOf(mode), res.newMembers.map { (it as WowEntityRequest).mode })
                    assertEquals(WowGuild(guildRequest.name, guildRequest.realm, guildRequest.region, 999, mode), res.group)
                }
        }
    }

    @Test
    fun `exists returns the guild payload from the roster in the guild's mode without resolving members`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(
                    Either.Right(
                        GetWowRosterResponse(
                            listOf(WowMemberResponse(WowCharacterResponse(basicWowRequest.name, 60))),
                            WowGuildResponse(999)
                        ).toGuildRoster()
                    )
                )

            assertEquals(
                Either.Right(WowGuild(guildRequest.name, guildRequest.realm, guildRequest.region, 999, mode)),
                guildResolver.exists(guildRequest)
            )
            verify(blizzardClient, never()).getClassicProfile(org.mockito.kotlin.any(), anyString(), anyString(), anyString())
        }
    }

    @Test
    fun `exists returns not found when blizzard does not know the guild`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(Either.Left(NotFound))

            assertEquals(Either.Left(NotFound), guildResolver.exists(guildRequest))
        }
    }

    @Test
    fun `filters out roster members below the minimum level before resolving them`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(
                    Either.Right(
                        GetWowRosterResponse(
                            listOf(WowMemberResponse(WowCharacterResponse("lowlevel", 9))),
                            WowGuildResponse(999)
                        ).toGuildRoster()
                    )
                )

            guildResolver.resolve(guildRequest)
                .let { res -> assertEquals(listOf(), res.newMembers) }

            verify(blizzardClient, never()).getClassicProfile(org.mockito.kotlin.any(), anyString(), anyString(), anyString())
        }
    }

    @Test
    fun `resolving a guild that blizzard does not know fails as expected with the guild in the message`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(Either.Left(NotFound))

            val error = assertFailsWith<ExpectedFailure> { guildResolver.resolve(guildRequest) }

            assertEquals("Guild ${guildRequest.name} (${guildRequest.region}/${guildRequest.realm}) not found", error.message)
        }
    }

    @Test
    fun `resolving a guild fails with blizzard's error when its roster cannot be fetched`() {
        runBlocking {
            `when`(blizzardClient.getClassicGuildRoster(mode, guildRequest.region, guildRequest.realm, guildRequest.name))
                .thenReturn(Either.Left(TimeoutError("Request timeout has expired")))

            val error = assertFailsWith<IllegalStateException> { guildResolver.resolve(guildRequest) }

            assertEquals("Third party call failed: TimeoutError(message=Request timeout has expired)", error.message)
        }
    }
}
