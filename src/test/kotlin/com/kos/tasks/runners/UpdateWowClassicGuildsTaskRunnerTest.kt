package com.kos.tasks.runners

import com.kos.entities.groups.GroupsService
import com.kos.entities.groups.GroupSource
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.groups.repository.GroupsState
import com.kos.entities.groups.repository.WowGuildsInMemoryRepository
import com.kos.entities.groups.WowGuild
import com.kos.tasks.TaskCompleted
import arrow.core.Either
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toGuildRoster
import com.kos.clients.blizzard.toWowCharacter
import com.kos.clients.domain.*
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponse
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicGuildUpdater
import com.kos.entities.domain.WowClassicMode
import com.kos.views.Game
import com.kos.views.WowClassicExtraArguments
import com.kos.views.repository.ViewsInMemoryRepository
import io.ktor.util.*
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import com.kos.sources.wowclassic.WowClassicGuildResolver

class UpdateWowClassicGuildsTaskRunnerTest {

    private val blizzardClient = mock(BlizzardClient::class.java)
    private val entitiesRepository = EntitiesInMemoryRepository()
    private val wowGuildsRepository = WowGuildsInMemoryRepository()
    private val viewsRepository = ViewsInMemoryRepository()
    private val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
    private val wowClassicGuildResolver = WowClassicGuildResolver(entitiesRepository, blizzardClient, wowClassicResolver)
    private val groupsService = GroupsService(
        wowGuildsRepository,
        mapOf(
            Game.WOW_CLASSIC to GroupSource(
                wowClassicGuildResolver,
                WowClassicGuildUpdater(wowClassicGuildResolver, entitiesRepository, viewsRepository, DataCacheInMemoryRepository())
            )
        )
    )
    private val runner = UpdateWowClassicGuildsTaskRunner(groupsService)

    @Test
    fun `wow classic guilds are updated and task is recorded as successful`() = runBlocking {
        val realm = "Soulseeker"
        val guild = "Balast"
        val region = "Nolase"
        val blizzardId: Long = 1
        val character = "Surmana"

        viewsRepository.create(
            "1", "guild view", "owner", listOf(), Game.WOW_CLASSIC, false,
            WowClassicExtraArguments(WowClassicMode.ERA_HARDCORE, isGuild = true)
        )
        wowGuildsRepository.withState(
            GroupsState(listOf(Triple(WowGuild(guild, realm, region, blizzardId, WowClassicMode.ERA_HARDCORE), "1", Game.WOW_CLASSIC)))
        )
        `when`(blizzardClient.getClassicGuildRoster(WowClassicMode.ERA_HARDCORE, region, realm, guild))
            .thenReturn(
                Either.Right(
                    GetWowRosterResponse(
                        listOf(WowMemberResponse(WowCharacterResponse(character, 60))),
                        WowGuildResponse(blizzardId)
                    ).toGuildRoster()
                )
            )
        `when`(blizzardClient.getClassicProfile(WowClassicMode.ERA_HARDCORE, region, realm, character.toLowerCasePreservingASCIIRules()))
            .thenReturn(Either.Right(getWowCharacterResponse.copy(name = character, guild = guild).toWowCharacter()))

        val result = runner.run(null)

        assertEquals(Either.Right(TaskCompleted()), result)
    }
}
