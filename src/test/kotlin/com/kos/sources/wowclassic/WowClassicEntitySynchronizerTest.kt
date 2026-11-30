package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toWowCharacter
import com.kos.clients.blizzard.toWowItemDetails
import com.kos.datacache.domain.WowClassicData
import com.kos.clients.raiderio.RaiderIoClient
import com.kos.datacache.BlizzardMockHelper.getCharacterEquipment
import com.kos.datacache.BlizzardMockHelper.getCharacterMedia
import com.kos.datacache.BlizzardMockHelper.getCharacterProfile
import com.kos.datacache.BlizzardMockHelper.getCharacterSpecializations
import com.kos.datacache.BlizzardMockHelper.getCharacterStats
import com.kos.datacache.BlizzardMockHelper.getItemMedia
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponse
import com.kos.datacache.BlizzardMockHelper.getWowItemResponse
import com.kos.datacache.TestHelper.wowClassicDataCache
import com.kos.datacache.repository.DataCacheInMemoryRepository
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowClassicEntity
import com.kos.entities.PartialFailure
import com.kos.entities.ThirdPartyCallFailed
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntity
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesState
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.views.Game
import com.kos.views.ViewEntity
import com.kos.views.ViewsTestHelper.basicSimpleWowClassicView
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.mockito.Mockito.*
import kotlin.test.Test
import com.kos.entities.domain.WowCharacter

class WowClassicEntitySynchronizerTest {
    private val raiderIoClient = mock(RaiderIoClient::class.java)
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val wowItemsDatabaseRepository = mock(WowItemsDatabaseRepository::class.java)

    private val json = Json {
        ignoreUnknownKeys = true
    }

    @Test
    fun `the wow classic cache service retrieves a dead character and this character is skipped`() {
        runBlocking {
            val dataCacheRepository = DataCacheInMemoryRepository().withState(
                listOf(
                    wowClassicDataCache.copy(
                        data = wowClassicDataCache.data.replace(
                            """"isDead": false""",
                            """"isDead": true"""
                        )
                    )
                )
            )

            val wowClassicEntityCacheService = WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository,

                )

            wowClassicEntityCacheService.synchronize(
                listOf(
                    basicWowClassicEntity
                )
            )

            dataCacheRepository.get(basicWowEntity.id).maxByOrNull { it.inserted }?.let {
                val expectedClassicData = json.decodeFromString<WowClassicData>(it.data)
                assertTrue(expectedClassicData.isDead)
            }
            assertEquals(1, dataCacheRepository.state().size)
            verify(blizzardClient, times(0)).getClassicProfile(
                basicWowClassicEntity.mode!!,
                basicWowClassicEntity.region,
                basicWowClassicEntity.realm,
                basicWowClassicEntity.name
            )
        }
    }


    @Test
    fun `the wow classic cache service deletes the wow classic entity if not found neither in api or data cache repository`() {
        runBlocking {

            `when`(
                blizzardClient.getClassicProfile(
                    basicWowClassicEntity.mode!!,
                    basicWowClassicEntity.region,
                    basicWowClassicEntity.realm,
                    basicWowClassicEntity.name
                )
            ).thenReturn(
                Either.Left(NotFound)
            )

            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf())
            val viewsRepository = ViewsInMemoryRepository()
                .withState(
                    ViewsState(
                        listOf(basicSimpleWowClassicView.copy(entitiesIds = listOf(1))),
                        basicSimpleWowClassicView.entitiesIds.map {
                            ViewEntity(
                                it,
                                basicSimpleWowClassicView.id,
                                "alias"
                            )
                        })
                )
            val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository, viewsRepository)
                .withState(
                    EntitiesState(
                        listOf(),
                        listOf(basicWowClassicEntity, basicWowClassicEntity.copy(id = 2, blizzardId = 123)),
                        listOf()
                    )
                )

            val cacheResult = WowClassicEntitySynchronizer(
                dataCacheRepository,
                entitiesRepository,
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository,

                ).synchronize(
                listOf(
                    basicWowClassicEntity
                )
            )

            assertTrue(cacheResult.isEmpty())
            assertNull(entitiesRepository.get(1, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `the wow classic cache service marks a character as dead if not found in blizzard api`() {
        runBlocking {

            `when`(
                blizzardClient.getClassicProfile(
                    basicWowClassicEntity.mode!!,
                    basicWowClassicEntity.region,
                    basicWowClassicEntity.realm,
                    basicWowClassicEntity.name
                )
            ).thenReturn(
                Either.Left(NotFound)
            )

            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))
            WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository,

                ).synchronize(
                listOf(
                    basicWowClassicEntity
                )
            )
            dataCacheRepository.get(basicWowClassicEntity.id).maxByOrNull { it.inserted }?.let {
                val expectedClassicData = json.decodeFromString<WowClassicData>(it.data)
                assertTrue(expectedClassicData.isDead)
            }
            assertEquals(2, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `the wow classic cache service marks a character as dead when it is found but with different blizzard id`() {
        runBlocking {

            `when`(
                blizzardClient.getClassicProfile(
                    basicWowClassicEntity.mode!!,
                    basicWowClassicEntity.region,
                    basicWowClassicEntity.realm,
                    basicWowClassicEntity.name
                )
            ).thenReturn(Either.Right(getWowCharacterResponse.toWowCharacter()))

            val dataCacheRepository = DataCacheInMemoryRepository().withState(
                listOf(
                    wowClassicDataCache
                )
            )

            WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository,

                ).synchronize(
                listOf(
                    basicWowClassicEntity
                )
            )

            dataCacheRepository.get(basicWowClassicEntity.id).maxByOrNull { it.inserted }?.let {
                val expectedClassicData = json.decodeFromString<WowClassicData>(it.data)
                assertTrue(expectedClassicData.isDead)
            }
            assertEquals(2, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `the wow classic cache service inserts a new cache entry when there is no recent data and character is found in blizzard api`() {
        runBlocking {
            stubSuccessfulBlizzardSync(basicWowClassicEntity, Either.Right(getWowCharacterResponse.copy(id = 12345).toWowCharacter()))

            val dataCacheRepository = DataCacheInMemoryRepository().withState(
                listOf()
            )

            WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository,

                ).synchronize(
                listOf(
                    basicWowClassicEntity
                )
            )

            dataCacheRepository.get(basicWowClassicEntity.id).maxByOrNull { it.inserted }?.let {
                val expectedClassicData = json.decodeFromString<WowClassicData>(it.data)
                assertFalse(expectedClassicData.isDead)
            }
            assertEquals(1, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `an item blizzard fails to return is taken from the local items database`() {
        runBlocking {
            stubSuccessfulBlizzardSync(basicWowClassicEntity)
            `when`(blizzardClient.getItem(basicWowClassicEntity.mode!!, basicWowClassicEntity.region, 18421))
                .thenReturn(Either.Left(TimeoutError("timeout")))
            `when`(wowItemsDatabaseRepository.getItem(18421))
                .thenReturn(getWowItemResponse.toWowItemDetails())
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(basicWowClassicEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(1, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `an item missing from both blizzard and the local items database fails the entity with blizzard's error`() {
        runBlocking {
            stubSuccessfulBlizzardSync(basicWowClassicEntity)
            `when`(blizzardClient.getItem(basicWowClassicEntity.mode!!, basicWowClassicEntity.region, 18421))
                .thenReturn(Either.Left(TimeoutError("timeout")))
            `when`(wowItemsDatabaseRepository.getItem(18421)).thenReturn(null)
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(basicWowClassicEntity))

            assertEquals(listOf(ThirdPartyCallFailed(basicWowClassicEntity.id, TimeoutError("timeout"))), errors)
            assertEquals(0, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `a character not found in a mode without deaths keeps its entity and data and fails the sync`() {
        runBlocking {
            val eraEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ERA)
            `when`(blizzardClient.getClassicProfile(WowClassicMode.ERA, eraEntity.region, eraEntity.realm, eraEntity.name))
                .thenReturn(Either.Left(NotFound))
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))
            val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
                .withState(EntitiesState(listOf(), listOf(eraEntity), listOf()))

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                entitiesRepository,
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(eraEntity))

            assertEquals(listOf(ThirdPartyCallFailed(eraEntity.id, NotFound)), errors)
            assertEquals(listOf(wowClassicDataCache), dataCacheRepository.state())
            assertEquals(eraEntity, entitiesRepository.get(eraEntity.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a character not found in a mode without deaths and without data is not deleted`() {
        runBlocking {
            val progressionEntity = basicWowClassicEntity.copy(mode = WowClassicMode.PROGRESSION)
            `when`(
                blizzardClient.getClassicProfile(
                    WowClassicMode.PROGRESSION,
                    progressionEntity.region,
                    progressionEntity.realm,
                    progressionEntity.name
                )
            ).thenReturn(Either.Left(NotFound))
            val dataCacheRepository = DataCacheInMemoryRepository()
            val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
                .withState(EntitiesState(listOf(), listOf(progressionEntity), listOf()))

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                entitiesRepository,
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(progressionEntity))

            assertEquals(listOf(ThirdPartyCallFailed(progressionEntity.id, NotFound)), errors)
            assertEquals(progressionEntity, entitiesRepository.get(progressionEntity.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a character found with a different blizzard id in a mode without deaths is synced instead of marked as dead`() {
        runBlocking {
            val eraEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ERA)
            stubSuccessfulBlizzardSync(eraEntity, Either.Right(getWowCharacterResponse.toWowCharacter()))
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(eraEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            val newest = dataCacheRepository.get(eraEntity.id).maxBy { it.inserted }
            assertFalse(json.decodeFromString<WowClassicData>(newest.data).isDead)
            assertEquals(2, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `every blizzard call of the sync uses the entity's mode`() {
        runBlocking {
            val anniversaryEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ANNIVERSARY)
            stubSuccessfulBlizzardSync(anniversaryEntity)
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                EntitiesInMemoryRepository(),
                raiderIoClient,
                blizzardClient,
                wowItemsDatabaseRepository
            ).synchronize(listOf(anniversaryEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(1, dataCacheRepository.state().size)
            val (mode, region) = WowClassicMode.ANNIVERSARY to anniversaryEntity.region
            verify(blizzardClient).getClassicProfile(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
            verify(blizzardClient).getCharacterMedia(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
            verify(blizzardClient).getCharacterEquipment(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
            verify(blizzardClient).getCharacterStats(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
            verify(blizzardClient).getCharacterSpecializations(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
            verify(blizzardClient).getItem(mode, region, 18421)
            verify(blizzardClient).getItemMedia(mode, region, 18421)
        }
    }

    private suspend fun stubSuccessfulBlizzardSync(
        entity: WowEntity,
        characterProfile: Either<ClientError, WowCharacter> = getCharacterProfile(entity)
    ) {
        `when`(blizzardClient.getClassicProfile(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(characterProfile)
        `when`(blizzardClient.getCharacterMedia(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterMedia(entity))
        `when`(blizzardClient.getCharacterEquipment(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterEquipment())
        `when`(blizzardClient.getCharacterStats(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterStats())
        `when`(blizzardClient.getCharacterSpecializations(entity.mode!!, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterSpecializations())
        `when`(blizzardClient.getItemMedia(entity.mode!!, entity.region, 18421))
            .thenReturn(getItemMedia())
        `when`(blizzardClient.getItem(entity.mode!!, entity.region, 18421))
            .thenReturn(getWowItemResponse())
        `when`(raiderIoClient.wowheadEmbeddedCalculator(entity.region, entity.realm, entity.name))
            .thenReturn(Either.Right("030030303-02020202-"))
    }
}