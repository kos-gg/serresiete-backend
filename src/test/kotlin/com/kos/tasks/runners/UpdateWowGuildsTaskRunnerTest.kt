package com.kos.tasks.runners

import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.GroupSource
import com.kos.entities.groups.repository.GroupsState
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.groups.WowGuild
import com.kos.entities.groups.GroupUpdater
import com.kos.tasks.TaskCompleted
import com.kos.sources.wow.MythicKeystoneProfile
import arrow.core.Either
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toGuildRoster
import com.kos.clients.domain.GetWowRosterResponse
import com.kos.clients.domain.WowCharacterResponse
import com.kos.clients.domain.WowGuildResponse
import com.kos.clients.domain.WowMemberResponse
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.views.Game
import com.kos.views.repository.ViewsInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wow.staticdata.wowseason.WowSeason
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonInMemoryRepository
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonsState

class UpdateWowGuildsTaskRunnerTest {

    private val blizzardClient = mock(BlizzardClient::class.java)
    private val season = WowSeason(16, "Midnight Season 1", "season-mn-1", 11, "{}", true)
    private val seasonRepository = runBlocking { WowSeasonInMemoryRepository().withState(WowSeasonsState(listOf(season))) }
    private val entitiesRepository = EntitiesInMemoryRepository()
    private val wowGuildsRepository = WowGuildsInMemoryRepository()
    private val viewsRepository = ViewsInMemoryRepository()
    private val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, seasonRepository)
    private val groupsService = GroupsService(
        wowGuildsRepository,
        mapOf(Game.WOW to GroupSource(wowGuildResolver, GroupUpdater(wowGuildResolver, entitiesRepository, viewsRepository)))
    )
    private val runner = UpdateWowGuildsTaskRunner(groupsService)

    @Test
    fun `wow guilds are updated and task is recorded as successful`() = runBlocking {
        val realm = "twisting-nether"
        val guild = "Method"
        val region = "eu"
        val blizzardId: Long = 1
        val character = "kakarona"
        val viewId = "1"

        viewsRepository.create(viewId, "guild view", "sanxei", listOf(), Game.WOW, false, null)
        wowGuildsRepository.withState(
            GroupsState(listOf(Triple(WowGuild(guild, realm, region, blizzardId), viewId, Game.WOW)))
        )

        `when`(blizzardClient.getRetailGuildRoster(region, realm, guild))
            .thenReturn(
                Either.Right(
                    GetWowRosterResponse(
                        listOf(WowMemberResponse(WowCharacterResponse(character, 90, 1))),
                        WowGuildResponse(blizzardId)
                    ).toGuildRoster()
                )
            )
        `when`(blizzardClient.getMythicKeystoneProfile(region, realm, character, season.id))
            .thenReturn(Either.Right(MythicKeystoneProfile(1500.0, emptyList())))

        val result = runner.run(null)

        assertEquals(Either.Right(TaskCompleted()), result)

        val updatedView = viewsRepository.get(viewId)!!
        val characterRequest: EntityRequest = WowEntityRequest(character, region, realm)
        val characterEntity = entitiesRepository.get(characterRequest, Game.WOW)!!
        assertEquals(listOf(characterEntity.id), updatedView.entitiesIds)
    }
}
