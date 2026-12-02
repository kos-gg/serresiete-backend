package com.kos.sources.wowclassic

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.clients.HttpError
import com.kos.clients.NotFound
import com.kos.clients.TimeoutError
import com.kos.clients.blizzard.BlizzardClient
import com.kos.clients.blizzard.toWowCharacter
import com.kos.clients.blizzard.toWowItemDetails
import com.kos.clients.wowhead.WowheadClient
import com.kos.clients.wowhead.WowheadItemDisplay
import com.kos.datacache.domain.WowAppearance
import com.kos.datacache.domain.WowAppearanceItem
import com.kos.datacache.domain.WowCustomization
import com.kos.datacache.domain.WowClassicData
import com.kos.datacache.BlizzardMockHelper.getCharacterEquipment
import com.kos.datacache.BlizzardMockHelper.getCharacterMedia
import com.kos.datacache.BlizzardMockHelper.getCharacterProfile
import com.kos.datacache.BlizzardMockHelper.getCharacterSpecializations
import com.kos.datacache.BlizzardMockHelper.getCharacterStats
import com.kos.datacache.BlizzardMockHelper.getItemMedia
import com.kos.datacache.BlizzardMockHelper.getWowCharacterResponse
import com.kos.datacache.BlizzardMockHelper.getWowItemResponse
import com.kos.datacache.DataCache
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.*
import org.mockito.Mockito.*
import kotlin.test.Test
import com.kos.entities.domain.WowCharacter
import com.kos.entities.domain.WowCharacterStatus

class WowClassicEntitySynchronizerTest {
    private val blizzardClient = mock(BlizzardClient::class.java)
    private val wowItemsDatabaseRepository = mock(WowItemsDatabaseRepository::class.java)
    private val wowheadClient = mock(WowheadClient::class.java)

    private val json = Json {
        ignoreUnknownKeys = true
    }

    private val hardcoreEntity = basicWowClassicEntity
    private val deadData = wowClassicDataCache.copy(
        data = wowClassicDataCache.data.replace(""""isDead": false""", """"isDead": true""")
    )

    @Test
    fun `a hardcore character whose newest data is dead is skipped without calling blizzard`() {
        runBlocking {
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(deadData))

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(listOf(deadData), dataCacheRepository.state())
            verifyNoInteractions(blizzardClient)
        }
    }

    @Test
    fun `a hardcore character with the same id that is not a ghost is synced alive`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(hardcoreEntity.blizzardId, true)))
            stubSuccessfulBlizzardSync(hardcoreEntity)
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(2, dataCacheRepository.state().size)
            assertFalse(newestData(dataCacheRepository).isDead)
            verify(blizzardClient).getCharacterEquipment(hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name)
        }
    }

    @Test
    fun `a hardcore ghost stores its last full snapshot as dead and is never synced again`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(hardcoreEntity.blizzardId, true)))
            stubSuccessfulBlizzardSync(
                hardcoreEntity,
                Either.Right(getCharacterProfile(hardcoreEntity).getOrNull()!!.copy(level = 42, isDead = true))
            )
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))
            val synchronizer = synchronizer(dataCacheRepository)

            synchronizer.synchronize(listOf(hardcoreEntity))
            synchronizer.synchronize(listOf(hardcoreEntity))

            assertEquals(2, dataCacheRepository.state().size)
            val newest = newestData(dataCacheRepository)
            assertTrue(newest.isDead)
            assertEquals(42, newest.level)
            verify(blizzardClient, times(1)).getClassicCharacterStatus(
                hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name
            )
        }
    }

    @Test
    fun `a hardcore character whose name now has a different id is marked dead from its cached data`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(999, true)))
            val (dataCacheRepository, entitiesRepository) = repositoriesWith(wowClassicDataCache)

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertMarkedDeadFromCache(dataCacheRepository)
            assertEquals(hardcoreEntity, entitiesRepository.get(hardcoreEntity.id, Game.WOW_CLASSIC))
            verify(blizzardClient, never()).getClassicProfile(
                hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name
            )
        }
    }

    @Test
    fun `a hardcore character whose status is not valid is marked dead from its cached data`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(hardcoreEntity.blizzardId, false)))
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(wowClassicDataCache))

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertMarkedDeadFromCache(dataCacheRepository)
        }
    }

    @Test
    fun `a hardcore character not found in its status nor its profile is marked dead from its cached data`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Left(NotFound))
            stubProfile(hardcoreEntity, Either.Left(NotFound))
            val (dataCacheRepository, entitiesRepository) = repositoriesWith(wowClassicDataCache)

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertMarkedDeadFromCache(dataCacheRepository)
            assertEquals(hardcoreEntity, entitiesRepository.get(hardcoreEntity.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a hardcore character gone from blizzard without cached data is left untouched and never deleted`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Left(NotFound))
            stubProfile(hardcoreEntity, Either.Left(NotFound))
            val (dataCacheRepository, entitiesRepository) = repositoriesWith()

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(emptyList<Any>(), dataCacheRepository.state())
            assertEquals(hardcoreEntity, entitiesRepository.get(hardcoreEntity.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a hardcore character not found only in its status fails the sync without changes`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Left(NotFound))
            stubProfile(hardcoreEntity, getCharacterProfile(hardcoreEntity))

            assertFailsWithoutChanges(NotFound)
        }
    }

    @Test
    fun `a hardcore character not found only in its profile fails the sync without changes`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(hardcoreEntity.blizzardId, true)))
            stubProfile(hardcoreEntity, Either.Left(NotFound))

            assertFailsWithoutChanges(NotFound)
        }
    }

    @Test
    fun `a hardcore character whose status fails fails the sync without changes`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Left(HttpError(503, null)))

            assertFailsWithoutChanges(HttpError(503, null))
        }
    }

    @Test
    fun `a hardcore character whose profile fails fails the sync without changes`() {
        runBlocking {
            stubStatus(hardcoreEntity, Either.Right(WowCharacterStatus(hardcoreEntity.blizzardId, true)))
            stubProfile(hardcoreEntity, Either.Left(TimeoutError("timeout")))

            assertFailsWithoutChanges(TimeoutError("timeout"))
        }
    }

    private suspend fun assertFailsWithoutChanges(error: ClientError) {
        val (dataCacheRepository, entitiesRepository) = repositoriesWith(wowClassicDataCache)

        val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

        assertEquals(listOf(ThirdPartyCallFailed(hardcoreEntity.id, error)), errors)
        assertEquals(listOf(wowClassicDataCache), dataCacheRepository.state())
        assertEquals(hardcoreEntity, entitiesRepository.get(hardcoreEntity.id, Game.WOW_CLASSIC))
    }

    private suspend fun assertMarkedDeadFromCache(dataCacheRepository: DataCacheInMemoryRepository) {
        assertEquals(2, dataCacheRepository.state().size)
        val cached = json.decodeFromString<WowClassicData>(wowClassicDataCache.data)
        assertEquals(cached.copy(isDead = true), newestData(dataCacheRepository))
    }

    private suspend fun newestData(dataCacheRepository: DataCacheInMemoryRepository): WowClassicData =
        json.decodeFromString(dataCacheRepository.get(hardcoreEntity.id).maxBy { it.inserted }.data)

    private suspend fun repositoriesWith(
        vararg cached: DataCache
    ): Pair<DataCacheInMemoryRepository, EntitiesInMemoryRepository> {
        val dataCacheRepository = DataCacheInMemoryRepository().withState(cached.toList())
        val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
            .withState(EntitiesState(listOf(), listOf(hardcoreEntity), listOf()))
        return dataCacheRepository to entitiesRepository
    }

    private fun synchronizer(dataCacheRepository: DataCacheInMemoryRepository) =
        WowClassicEntitySynchronizer(dataCacheRepository, blizzardClient, wowItemsDatabaseRepository, wowheadClient)

    private suspend fun stubStatus(entity: WowEntity, status: Either<ClientError, WowCharacterStatus>) {
        `when`(blizzardClient.getClassicCharacterStatus(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(status)
    }

    private suspend fun stubProfile(entity: WowEntity, profile: Either<ClientError, WowCharacter>) {
        `when`(blizzardClient.getClassicProfile(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(profile)
    }

    @Test
    fun `an item blizzard fails to return is taken from the local items database`() {
        runBlocking {
            stubSuccessfulBlizzardSync(basicWowClassicEntity)
            `when`(blizzardClient.getItem(basicWowClassicEntity.mode, basicWowClassicEntity.region, 18421))
                .thenReturn(Either.Left(TimeoutError("timeout")))
            `when`(wowItemsDatabaseRepository.getItem(18421))
                .thenReturn(getWowItemResponse.toWowItemDetails())
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
            ).synchronize(listOf(basicWowClassicEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(1, dataCacheRepository.state().size)
        }
    }

    @Test
    fun `an item missing from both blizzard and the local items database fails the entity with blizzard's error`() {
        runBlocking {
            stubSuccessfulBlizzardSync(basicWowClassicEntity)
            `when`(blizzardClient.getItem(basicWowClassicEntity.mode, basicWowClassicEntity.region, 18421))
                .thenReturn(Either.Left(TimeoutError("timeout")))
            `when`(wowItemsDatabaseRepository.getItem(18421)).thenReturn(null)
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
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
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
            ).synchronize(listOf(eraEntity))

            assertEquals(listOf(ThirdPartyCallFailed(eraEntity.id, NotFound)), errors)
            assertEquals(listOf(wowClassicDataCache), dataCacheRepository.state())
            assertEquals(eraEntity, entitiesRepository.get(eraEntity.id, Game.WOW_CLASSIC))
        }
    }

    @Test
    fun `a character not found in a mode without deaths and without data is not deleted`() {
        runBlocking {
            val anniversaryEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ANNIVERSARY)
            `when`(
                blizzardClient.getClassicProfile(
                    WowClassicMode.ANNIVERSARY,
                    anniversaryEntity.region,
                    anniversaryEntity.realm,
                    anniversaryEntity.name
                )
            ).thenReturn(Either.Left(NotFound))
            val dataCacheRepository = DataCacheInMemoryRepository()
            val entitiesRepository = EntitiesInMemoryRepository(dataCacheRepository)
                .withState(EntitiesState(listOf(), listOf(anniversaryEntity), listOf()))

            val errors = WowClassicEntitySynchronizer(
                dataCacheRepository,
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
            ).synchronize(listOf(anniversaryEntity))

            assertEquals(listOf(ThirdPartyCallFailed(anniversaryEntity.id, NotFound)), errors)
            assertEquals(anniversaryEntity, entitiesRepository.get(anniversaryEntity.id, Game.WOW_CLASSIC))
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
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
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
                blizzardClient,
                wowItemsDatabaseRepository,
                wowheadClient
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
            verify(blizzardClient, never()).getClassicCharacterStatus(mode, region, anniversaryEntity.realm, anniversaryEntity.name)
        }
    }

    @Test
    fun `era and anniversary characters are stored as wow classic data`() {
        runBlocking {
            listOf(WowClassicMode.ERA, WowClassicMode.ANNIVERSARY).forEach { mode ->
                val entity = basicWowClassicEntity.copy(mode = mode)
                stubSuccessfulBlizzardSync(entity)
                val dataCacheRepository = DataCacheInMemoryRepository()

                val errors = synchronizer(dataCacheRepository).synchronize(listOf(entity))

                assertEquals(emptyList<PartialFailure>(), errors)
                assertEquals("wow_classic", storedType(dataCacheRepository, entity).first)
            }
        }
    }

    private suspend fun storedType(dataCacheRepository: DataCacheInMemoryRepository, entity: WowEntity): Pair<String, String> {
        val data = dataCacheRepository.get(entity.id).single().data
        return json.parseToJsonElement(data).jsonObject["type"]!!.jsonPrimitive.content to data
    }

    private suspend fun stubSuccessfulBlizzardSync(
        entity: WowEntity,
        characterProfile: Either<ClientError, WowCharacter> = getCharacterProfile(entity)
    ) {
        stubStatus(entity, Either.Right(WowCharacterStatus(entity.blizzardId, true)))
        `when`(blizzardClient.getClassicProfile(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(characterProfile)
        `when`(blizzardClient.getCharacterMedia(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterMedia(entity))
        `when`(blizzardClient.getCharacterEquipment(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterEquipment())
        `when`(blizzardClient.getCharacterStats(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterStats())
        `when`(blizzardClient.getCharacterSpecializations(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(getCharacterSpecializations())
        `when`(blizzardClient.getItemMedia(entity.mode, entity.region, 18421))
            .thenReturn(getItemMedia())
        `when`(blizzardClient.getItem(entity.mode, entity.region, 18421))
            .thenReturn(getWowItemResponse())
        `when`(blizzardClient.getCharacterAppearance(entity.mode, entity.region, entity.realm, entity.name))
            .thenReturn(Either.Right(appearance))
        `when`(wowheadClient.getItemDisplay("classic", shoulders.itemId)).thenReturn(Either.Right(shouldersDisplay))
        `when`(wowheadClient.getItemDisplay("classic", sword.itemId)).thenReturn(Either.Right(swordDisplay))
        `when`(wowheadClient.getItemDisplay("tbc", shoulders.itemId)).thenReturn(Either.Right(shouldersDisplay))
        `when`(wowheadClient.getItemDisplay("tbc", sword.itemId)).thenReturn(Either.Right(swordDisplay))
    }

    private val shoulders = WowAppearanceItemRef(7352, "SHOULDER")
    private val sword = WowAppearanceItemRef(16886, "MAIN_HAND")
    private val shouldersDisplay = WowheadItemDisplay(4593, 3)
    private val swordDisplay = WowheadItemDisplay(28586, 13)
    private val customizations = listOf(WowCustomization(58, 913), WowCustomization(60, 948))
    private val appearance = WowCharacterAppearance(5, customizations, listOf(shoulders, sword))
    private val shouldersAppearance = WowAppearanceItem(7352, "SHOULDER", 4593, 3)
    private val swordAppearance = WowAppearanceItem(16886, "MAIN_HAND", 28586, 13)

    private fun cachedDataWith(appearance: WowAppearance): DataCache =
        wowClassicDataCache.copy(
            data = json.encodeToString(
                json.decodeFromString<WowClassicData>(wowClassicDataCache.data).copy(appearance = appearance)
            )
        )

    @Test
    fun `the appearance is stored with the wowhead display of every item`() {
        runBlocking {
            stubSuccessfulBlizzardSync(hardcoreEntity)
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(
                WowAppearance(5, customizations, listOf(shouldersAppearance, swordAppearance)),
                newestData(dataCacheRepository).appearance
            )
        }
    }

    @Test
    fun `anniversary characters take their item displays from wowhead tbc`() {
        runBlocking {
            val anniversaryEntity = basicWowClassicEntity.copy(mode = WowClassicMode.ANNIVERSARY)
            stubSuccessfulBlizzardSync(anniversaryEntity)

            synchronizer(DataCacheInMemoryRepository()).synchronize(listOf(anniversaryEntity))

            verify(wowheadClient).getItemDisplay("tbc", shoulders.itemId)
            verify(wowheadClient, never()).getItemDisplay("classic", shoulders.itemId)
        }
    }

    @Test
    fun `an item whose display could not be fetched from wowhead is left out of the appearance`() {
        runBlocking {
            stubSuccessfulBlizzardSync(hardcoreEntity)
            `when`(wowheadClient.getItemDisplay("classic", shoulders.itemId)).thenReturn(Either.Left(TimeoutError("timeout")))
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(listOf(swordAppearance), newestData(dataCacheRepository).appearance?.items)
        }
    }

    @Test
    fun `an item without display in wowhead is left out of the appearance`() {
        runBlocking {
            stubSuccessfulBlizzardSync(hardcoreEntity)
            `when`(wowheadClient.getItemDisplay("classic", shoulders.itemId)).thenReturn(Either.Right(WowheadItemDisplay(0, 3)))
            val dataCacheRepository = DataCacheInMemoryRepository()

            synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(listOf(swordAppearance), newestData(dataCacheRepository).appearance?.items)
        }
    }

    @Test
    fun `items of slots without model are not asked to wowhead`() {
        runBlocking {
            val ring = WowAppearanceItemRef(17694, "FINGER_1")
            val necklace = WowAppearanceItemRef(12040, "NECK")
            val trinket = WowAppearanceItemRef(11122, "TRINKET_2")
            stubSuccessfulBlizzardSync(hardcoreEntity)
            `when`(blizzardClient.getCharacterAppearance(hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name))
                .thenReturn(Either.Right(appearance.copy(items = listOf(necklace, shoulders, ring, trinket, sword))))
            val dataCacheRepository = DataCacheInMemoryRepository()

            synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            listOf(ring, necklace, trinket).forEach { verify(wowheadClient, never()).getItemDisplay("classic", it.itemId) }
            assertEquals(listOf(shouldersAppearance, swordAppearance), newestData(dataCacheRepository).appearance?.items)
        }
    }

    @Test
    fun `when the appearance could not be fetched the sync succeeds keeping the cached appearance`() {
        runBlocking {
            val cachedAppearance = WowAppearance(5, customizations, listOf(shouldersAppearance))
            stubSuccessfulBlizzardSync(hardcoreEntity)
            `when`(blizzardClient.getCharacterAppearance(hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name))
                .thenReturn(Either.Left(TimeoutError("timeout")))
            val dataCacheRepository = DataCacheInMemoryRepository().withState(listOf(cachedDataWith(cachedAppearance)))

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(2, dataCacheRepository.state().size)
            assertEquals(cachedAppearance, newestData(dataCacheRepository).appearance)
        }
    }

    @Test
    fun `when the appearance could not be fetched and there is no cached appearance, the appearance is unknown`() {
        runBlocking {
            stubSuccessfulBlizzardSync(hardcoreEntity)
            `when`(blizzardClient.getCharacterAppearance(hardcoreEntity.mode, hardcoreEntity.region, hardcoreEntity.realm, hardcoreEntity.name))
                .thenReturn(Either.Left(NotFound))
            val dataCacheRepository = DataCacheInMemoryRepository()

            val errors = synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            assertEquals(emptyList<PartialFailure>(), errors)
            assertEquals(null, newestData(dataCacheRepository).appearance)
        }
    }

    @Test
    fun `displays of items already in the cached appearance are not asked to wowhead again`() {
        runBlocking {
            stubSuccessfulBlizzardSync(hardcoreEntity)
            val dataCacheRepository = DataCacheInMemoryRepository()
                .withState(listOf(cachedDataWith(WowAppearance(5, customizations, listOf(shouldersAppearance)))))

            synchronizer(dataCacheRepository).synchronize(listOf(hardcoreEntity))

            verify(wowheadClient, never()).getItemDisplay("classic", shoulders.itemId)
            verify(wowheadClient).getItemDisplay("classic", sword.itemId)
            assertEquals(listOf(shouldersAppearance, swordAppearance), newestData(dataCacheRepository).appearance?.items)
        }
    }

    @Test
    fun `an item display shared by several characters of the same sync is asked to wowhead only once`() {
        runBlocking {
            val otherEntity = basicWowClassicEntity.copy(id = 2, name = "otro", blizzardId = 2)
            stubSuccessfulBlizzardSync(hardcoreEntity)
            stubSuccessfulBlizzardSync(otherEntity)

            synchronizer(DataCacheInMemoryRepository()).synchronize(listOf(hardcoreEntity, otherEntity))

            verify(wowheadClient, times(1)).getItemDisplay("classic", shoulders.itemId)
        }
    }
}