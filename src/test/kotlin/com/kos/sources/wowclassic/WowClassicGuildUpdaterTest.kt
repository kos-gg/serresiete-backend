package com.kos.sources.wowclassic

import com.kos.entities.groups.WowGuild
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
import com.kos.entities.GroupUpdateFailed
import com.kos.entities.domain.EntityRequest
import com.kos.datacache.TestHelper.wowClassicDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.domain.WowEntity
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.Game
import com.kos.views.repository.ViewsInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals

class WowClassicGuildUpdaterTest {
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val dataCacheRepository = DataCacheInMemoryRepository()
    private val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
    private val viewsRepository = ViewsInMemoryRepository()
    private val resolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
    private val updater = WowClassicGuildUpdater(
        WowClassicGuildResolver(entitiesRepository, blizzardClient, resolver),
        entitiesRepository,
        viewsRepository,
        dataCacheRepository
    )

    private val basicWowRequest = basicWowClassicRequest.copy(mode = WowClassicMode.ANNIVERSARY)
    private val region = basicWowRequest.region
    private val realm = basicWowRequest.realm

    private suspend fun createGuildView(
        id: String,
        mode: WowClassicMode = WowClassicMode.ANNIVERSARY,
        members: List<Long> = listOf()
    ): String {
        viewsRepository.create(
            id, "sanxei guild roster", "sanxei", members.map { it to null }, Game.WOW_CLASSIC, false,
            WowClassicExtraArguments(mode, isGuild = true)
        )
        return id
    }

    private suspend fun trackMembers(mode: WowClassicMode, deadEntityIds: Set<Long>): List<WowEntity> {
        val members = listOf(
            WowEntity(1, "deadleaver", region, realm, 101, mode),
            WowEntity(2, "aliveleaver", region, realm, 102, mode),
            WowEntity(3, "oldname", region, realm, 103, mode)
        )
        entitiesRepository.withState(EntitiesState(listOf(), members, listOf()))
        members.forEach { member ->
            val isDead = member.id in deadEntityIds
            dataCacheRepository.insert(
                listOf(
                    wowClassicDataCache.copy(
                        entityId = member.id,
                        data = wowClassicDataCache.data.replace(""""isDead": false""", """"isDead": $isDead""")
                    )
                )
            )
        }
        return members
    }

    private suspend fun stubRoster(mode: WowClassicMode, guild: String, vararg members: Pair<String, Long>) {
        `when`(blizzardClient.getClassicGuildRoster(mode, region, realm, guild)).thenReturn(
            Either.Right(
                GetWowRosterResponse(
                    members.map { (name, id) -> WowMemberResponse(WowCharacterResponse(name, 60, id)) },
                    WowGuildResponse(7L)
                ).toGuildRoster()
            )
        )
    }

    private suspend fun stubProfile(mode: WowClassicMode, name: String, id: Long) {
        `when`(blizzardClient.getClassicProfile(mode, region, realm, name)).thenReturn(
            Either.Right(BlizzardMockHelper.getCharacterProfile(basicWowRequest).getOrNull()!!.copy(id = id))
        )
    }

    @Test
    fun `a hardcore guild keeps dead members that left, removes alive ones, renames and adds members by id`() {
        runBlocking {
            val mode = WowClassicMode.ERA_HARDCORE
            trackMembers(mode, deadEntityIds = setOf(1))
            val viewId = createGuildView("hardcore-guild-view", mode, listOf(1, 2, 3))
            stubRoster(mode, "Guild", "newname" to 103, "newbie" to 104)
            stubProfile(mode, "newbie", 104)

            val errors = updater.update(listOf(WowGuild("Guild", realm, region, 7L, mode) to viewId))

            assertEquals(emptyList(), errors)
            val newbie = entitiesRepository.get(WowEntityRequest("newbie", region, realm, 104, mode = mode) as InsertEntityRequest, Game.WOW_CLASSIC)!!
            assertEquals(setOf(1L, 3L, newbie.id), viewsRepository.get(viewId)!!.entitiesIds.toSet())
            assertEquals("newname", entitiesRepository.get(3, Game.WOW_CLASSIC)!!.name)
        }
    }

    @Test
    fun `a guild in a mode without deaths removes every member that left, whatever its data says`() {
        runBlocking {
            val mode = WowClassicMode.ERA
            trackMembers(mode, deadEntityIds = setOf(1))
            val viewId = createGuildView("era-guild-view", mode, listOf(1, 2, 3))
            stubRoster(mode, "Guild", "oldname" to 103)

            val errors = updater.update(listOf(WowGuild("Guild", realm, region, 7L, mode) to viewId))

            assertEquals(emptyList(), errors)
            assertEquals(listOf(3L), viewsRepository.get(viewId)!!.entitiesIds)
        }
    }

    @Test
    fun `a guild without a wow classic mode is reported as failed without asking blizzard`() {
        runBlocking {
            val viewId = createGuildView("modeless-guild-view")
            val guild = WowGuild("Guild", realm, region, 7L)

            val errors = updater.update(listOf(guild to viewId))

            assertEquals(listOf(guild), errors.map { (it as GroupUpdateFailed).group })
            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `update reports a guild's resolution failure without blocking the other guilds`() {
        runBlocking {
            val brokenViewId = createGuildView("broken-guild-view")
            val healthyViewId = createGuildView("healthy-guild-view")
            val brokenGuild = WowGuild("BrokenGuild", realm, region, 1L, WowClassicMode.ANNIVERSARY)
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
                    WowGuild("HealthyGuild", realm, region, 2L, WowClassicMode.ANNIVERSARY) to healthyViewId
                )
            )

            assertEquals(listOf(brokenGuild), errors.map { (it as GroupUpdateFailed).group })
            assertEquals(emptyList(), viewsRepository.get(brokenViewId)!!.entitiesIds)

            val healthyMember = entitiesRepository.get(basicWowRequest as EntityRequest, Game.WOW_CLASSIC)!!
            assertEquals(listOf(healthyMember.id), viewsRepository.get(healthyViewId)!!.entitiesIds)
            assertEquals(WowClassicMode.ANNIVERSARY, (healthyMember as com.kos.entities.domain.WowEntity).mode)
        }
    }
}
