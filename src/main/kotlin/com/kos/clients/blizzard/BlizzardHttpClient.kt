package com.kos.clients.blizzard

import arrow.core.Either
import arrow.core.flatMap
import com.kos.clients.ClientError
import com.kos.clients.blizzard.BlizzardHttpClient.BlizzardHttpClientConstants.BATTLENET_NAMESPACE
import com.kos.clients.domain.*
import com.kos.clients.fetchFromApi
import com.kos.common.WithLogger
import com.kos.datacache.domain.WowForeverProfessions
import com.kos.datacache.domain.WowForeverPvp
import com.kos.datacache.domain.WowForeverSpecialization
import com.kos.datacache.domain.WowMopStats
import com.kos.datacache.domain.WowMopTalents
import com.kos.datacache.domain.WowSpecialization
import com.kos.datacache.domain.WowStats
import com.kos.entities.domain.*
import com.kos.sources.wow.MythicKeystoneProfile
import com.kos.sources.wowforever.WowForeverEquippedItem
import com.kos.sources.wowclassic.WowEquippedItemRef
import com.kos.sources.wowclassic.WowItemDetails
import io.ktor.client.*
import io.ktor.client.request.*
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class BlizzardHttpClient(
    private val client: HttpClient
) : BlizzardClient, WithLogger("blizzardClient") {

    object BlizzardHttpClientConstants {
        const val BATTLENET_NAMESPACE = "Battlenet-Namespace"
    }

    private val baseURI: (String) -> URI = { region -> URI("https://$region.api.blizzard.com") }

    override suspend fun getClassicProfile(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacter> {
        logger.debug("getClassicProfile for $region $realm $character")
        return fetchFromApi<GetWowCharacterResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toWowCharacter() }
    }

    override suspend fun getClassicCharacterStatus(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacterStatus> {
        logger.debug("getClassicCharacterStatus for $region $realm $character")
        return fetchFromApi<GetWowCharacterStatusResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/status?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toWowCharacterStatus() }
    }

    override suspend fun getRetailProfile(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacter> {
        logger.debug("getRetailProfile for $region $realm $character")
        return fetchFromApi<GetWowCharacterResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, "profile-$region")
            }
        }.map { it.toWowCharacter() }
    }

    override suspend fun getForeverProfile(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverCharacter> {
        logger.debug("getForeverProfile for $region $name $surname")
        return fetchFromApi<GetWowForeverCharacterResponse> {
            client.get(url(region, "/profile/wow/character/${foreverCharacterSlug(name, surname)}?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowForeverCharacter() }
    }

    override suspend fun getForeverGuildRoster(
        region: String,
        guild: String
    ): Either<ClientError, WowForeverGuildRoster> {
        logger.debug("getForeverGuildRoster for $region $guild")
        return fetchFromApi<GetWowForeverRosterResponse> {
            client.get(url(region, "/data/wow/guild/${slugify(guild)}/roster?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowForeverGuildRoster() }
    }

    override suspend fun getForeverEquipment(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, List<WowForeverEquippedItem>> {
        logger.debug("getForeverEquipment for $region $name $surname")
        return fetchFromApi<GetWowForeverEquipmentResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${foreverCharacterSlug(name, surname)}/equipment?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowForeverEquippedItems() }
    }

    override suspend fun getForeverItemMedia(region: String, id: Long): Either<ClientError, String?> {
        logger.debug("getForeverItemMedia for $id")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(url(region, "/data/wow/media/item/$id?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverStaticNamespace(region))
            }
        }.map { it.asset("icon") }
    }

    override suspend fun getForeverSpecializations(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, List<WowForeverSpecialization>> {
        logger.debug("getForeverSpecializations for $region $name $surname")
        return fetchFromApi<GetWowForeverSpecializationsResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${foreverCharacterSlug(name, surname)}/specializations?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toActiveForeverSpecializations() }
    }

    override suspend fun getForeverSpellMedia(region: String, id: Long): Either<ClientError, String?> {
        logger.debug("getForeverSpellMedia for $id")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(url(region, "/data/wow/media/spell/$id?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverStaticNamespace(region))
            }
        }.map { it.asset("icon") }
    }

    override suspend fun getForeverStatistics(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowStats> {
        logger.debug("getForeverStatistics for $region $name $surname")
        return fetchFromApi<GetWowCharacterStatsResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${foreverCharacterSlug(name, surname)}/statistics?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowStats() }
    }

    override suspend fun getForeverAvatar(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, String?> {
        logger.debug("getForeverAvatar for $region $name $surname")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${foreverCharacterSlug(name, surname)}/character-media?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.asset("avatar-sd") }
    }

    override suspend fun getForeverPvpSummary(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverPvp> {
        logger.debug("getForeverPvpSummary for $region $name $surname")
        return fetchFromApi<GetWowForeverPvpSummaryResponse> {
            client.get(url(region, "/profile/wow/character/${foreverCharacterSlug(name, surname)}/pvp-summary?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowForeverPvp() }
    }

    override suspend fun getForeverProfessions(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverProfessions> {
        logger.debug("getForeverProfessions for $region $name $surname")
        return fetchFromApi<GetWowForeverProfessionsResponse> {
            client.get(url(region, "/profile/wow/character/${foreverCharacterSlug(name, surname)}/professions?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverProfileNamespace(region))
            }
        }.map { it.toWowForeverProfessions() }
    }

    override suspend fun getForeverProfessionMedia(region: String, id: Long): Either<ClientError, String?> {
        logger.debug("getForeverProfessionMedia for $id")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(url(region, "/data/wow/media/profession/$id?locale=en_US")) {
                header(BATTLENET_NAMESPACE, foreverStaticNamespace(region))
            }
        }.map { it.asset("icon") }
    }

    override suspend fun getCharacterMedia(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, String?> {
        logger.debug("getCharacterMedia for $region $realm $character")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/character-media?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.asset("avatar") }
    }

    override suspend fun getCharacterEquipment(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowEquippedItemRef>> {
        logger.debug("getCharacterEquipment for $region $realm $character")
        return fetchFromApi<GetWowEquipmentResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/equipment?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toEquippedItemRefs() }
    }

    override suspend fun getCharacterSpecializations(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowSpecialization>> {
        logger.debug("getCharacterSpecialitzation for $region $realm $character")
        return fetchFromApi<GetWowSpecializationsResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/specializations?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toActiveSpecializations() }
    }

    override suspend fun getCharacterStats(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowStats> {
        logger.debug("getCharacterStats for $region $realm $character")
        return fetchFromApi<GetWowCharacterStatsResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/statistics?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toWowStats() }
    }

    override suspend fun getMopCharacterEquipment(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowEquippedItemRef>> {
        logger.debug("getMopCharacterEquipment for $region $realm $character")
        return fetchFromApi<GetMopEquipmentResponse> {
            client.get(classicCharacterUrl(region, realm, character, "equipment")) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.PROGRESSION, region))
            }
        }.map { it.toEquippedItemRefs() }
    }

    override suspend fun getMopCharacterStats(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowMopStats> {
        logger.debug("getMopCharacterStats for $region $realm $character")
        return fetchFromApi<GetMopCharacterStatsResponse> {
            client.get(classicCharacterUrl(region, realm, character, "statistics")) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.PROGRESSION, region))
            }
        }.map { it.toWowMopStats() }
    }

    override suspend fun getMopCharacterSpecializations(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowMopTalents> {
        logger.debug("getMopCharacterSpecializations for $region $realm $character")
        return fetchFromApi<GetMopSpecializationsResponse> {
            client.get(classicCharacterUrl(region, realm, character, "specializations")) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.PROGRESSION, region))
            }
        }.map { it.toWowMopTalents() }
    }

    override suspend fun getItemMedia(
        mode: WowClassicMode,
        region: String,
        id: Long
    ): Either<ClientError, String?> {
        logger.debug("getItemMedia for $id")
        return fetchFromApi<GetWowMediaResponse> {
            client.get(url(region, "/data/wow/media/item/$id?locale=en_US")) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.STATIC, mode, region))
            }
        }.map { it.asset("icon") }
    }

    override suspend fun getItem(mode: WowClassicMode, region: String, id: Long): Either<ClientError, WowItemDetails> {
        logger.debug("getItem for $id")
        return fetchFromApi<GetWowItemResponse> {
            client.get(url(region, "/data/wow/item/$id?locale=en_US")) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.STATIC, mode, region))
            }
        }.map { it.toWowItemDetails() }
    }

    override suspend fun getClassicGuildRoster(
        mode: WowClassicMode,
        region: String,
        realm: String,
        guild: String
    ): Either<ClientError, GuildRoster> =
        fetchFromApi<GetWowRosterResponse> {
            client.get(
                url(
                    region,
                    "/data/wow/guild/${encodedName(realm)}/${slugify(guild)}/roster?locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, classicNamespace(ClassicNamespaceKind.PROFILE, mode, region))
            }
        }.map { it.toGuildRoster() }

    override suspend fun getRetailGuildRoster(
        region: String,
        realm: String,
        guild: String
    ): Either<ClientError, GuildRoster> {
        val namespace = "profile-$region"
        return fetchFromApi<GetWowRosterResponse> {
            client.get(
                url(
                    region,
                    "/data/wow/guild/${encodedName(realm)}/${slugify(guild)}/roster?namespace=$namespace&locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, namespace)
            }
        }.map { it.toGuildRoster() }
    }

    override suspend fun getMythicKeystoneProfile(
        region: String,
        realm: String,
        character: String,
        seasonId: Int
    ): Either<ClientError, MythicKeystoneProfile> {
        val namespace = "profile-$region"
        return fetchFromApi<GetWowMythicKeystoneSeasonResponse> {
            client.get(
                url(
                    region,
                    "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/mythic-keystone-profile/season/$seasonId?namespace=$namespace&locale=en_US"
                )
            ) {
                header(BATTLENET_NAMESPACE, namespace)
            }
        }.flatMap { it.toMythicKeystoneProfile() }
    }

    private fun classicCharacterUrl(region: String, realm: String, character: String, resource: String) =
        url(region, "/profile/wow/character/${encodedName(realm)}/${encodedName(character)}/$resource?locale=en_US")

    private fun url(region: String, path: String) = (baseURI(region).toString() + URI(path).toString()).lowercase()

    private fun foreverCharacterSlug(name: String, surname: String) = "${encodedName(name)}-${encodedName(surname)}"

    private fun foreverProfileNamespace(region: String) = "profile-forever-$region"

    private fun foreverStaticNamespace(region: String) = "static-forever-$region"

    private fun encodedName(name: String) = URLEncoder.encode(name, StandardCharsets.UTF_8.toString())

    private fun slugify(name: String) = encodedName(name.trim().replace(Regex("\\s+"), "-"))
}
