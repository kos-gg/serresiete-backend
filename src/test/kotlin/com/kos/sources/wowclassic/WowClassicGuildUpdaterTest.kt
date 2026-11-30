package com.kos.sources.wowclassic

import com.kos.entities.guilds.WowGuild
import arrow.core.Either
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
import com.kos.views.WowClassicExtraArguments
import com.kos.entities.GuildUpdateFailed
import com.kos.entities.domain.EntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.views.Game
import com.kos.views.repository.ViewsInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals

class WowClassicGuildUpdaterTest {
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val entitiesRepository = EntitiesInMemoryRepository()
    private val viewsRepository = ViewsInMemoryRepository()
    private val resolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
    private val updater = WowClassicGuildUpdater(
        WowClassicGuildResolver(entitiesRepository, blizzardClient, resolver),
        resolver,
        entitiesRepository,
        viewsRepository
    )

    private val basicWowRequest = basicWowClassicRequest.copy(mode = WowClassicMode.ANNIVERSARY)
    private val region = basicWowRequest.region
    private val realm = basicWowRequest.realm

    private suspend fun createGuildView(id: String): String {
        viewsRepository.create(
            id, "sanxei guild roster", "sanxei", listOf(), Game.WOW_CLASSIC, false,
            WowClassicExtraArguments(WowClassicMode.ANNIVERSARY, isGuild = true)
        )
        return id
    }

    @Test
    fun `update reports a guild's resolution failure without blocking the other guilds`() {
        runBlocking {
            val brokenViewId = createGuildView("broken-guild-view")
            val healthyViewId = createGuildView("healthy-guild-view")
            val brokenGuild = WowGuild("BrokenGuild", realm, region, 1L)
            val brokenGuildError = TimeoutError("Request timeout has expired")

            `when`(blizzardClient.getClassicGuildRoster(WowClassicMode.ANNIVERSARY, region, realm, "BrokenGuild"))
                .thenReturn(Either.Left(brokenGuildError))
            `when`(blizzardClient.getClassicGuildRoster(WowClassicMode.ANNIVERSARY, region, realm, "HealthyGuild")).thenReturn(
                Either.Right(
                    GetWowRosterResponse(
                        listOf(WowMemberResponse(WowCharacterResponse(basicWowRequest.name, 60))),
                        WowGuildResponse(2L)
                    ).toGuildRoster()
                )
            )
            `when`(blizzardClient.getClassicProfile(WowClassicMode.ANNIVERSARY, region, realm, basicWowRequest.name))
                .thenReturn(BlizzardMockHelper.getCharacterProfile(basicWowRequest))

            val errors = updater.update(
                listOf(
                    brokenGuild to brokenViewId,
                    WowGuild("HealthyGuild", realm, region, 2L) to healthyViewId
                )
            )

            assertEquals(listOf(brokenGuild), errors.map { (it as GuildUpdateFailed).guild })
            assertEquals(emptyList(), viewsRepository.get(brokenViewId)!!.entitiesIds)

            val healthyMember = entitiesRepository.get(basicWowRequest as EntityRequest, Game.WOW_CLASSIC)!!
            assertEquals(listOf(healthyMember.id), viewsRepository.get(healthyViewId)!!.entitiesIds)
            assertEquals(WowClassicMode.ANNIVERSARY, (healthyMember as com.kos.entities.domain.WowEntity).mode)
        }
    }
}
