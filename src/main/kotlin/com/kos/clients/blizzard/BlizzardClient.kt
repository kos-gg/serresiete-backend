package com.kos.clients.blizzard

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.datacache.domain.*
import com.kos.entities.domain.GuildRoster
import com.kos.entities.domain.WowClassicMode
import com.kos.sources.wowclassic.WowEquippedItemRef
import com.kos.sources.wowclassic.WowItemDetails
import com.kos.entities.domain.WowCharacter
import com.kos.entities.domain.WowCharacterStatus
import com.kos.entities.domain.WowForeverCharacter
import com.kos.entities.domain.WowForeverGuildRoster
import com.kos.sources.wow.MythicKeystoneProfile
import com.kos.sources.wowforever.WowForeverEquippedItem

interface BlizzardClient {
    suspend fun getClassicProfile(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacter>

    suspend fun getClassicCharacterStatus(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacterStatus>

    suspend fun getRetailProfile(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowCharacter>

    suspend fun getForeverProfile(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverCharacter>

    suspend fun getForeverGuildRoster(region: String, guild: String): Either<ClientError, WowForeverGuildRoster>

    suspend fun getForeverEquipment(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, List<WowForeverEquippedItem>>

    suspend fun getForeverItemMedia(region: String, id: Long): Either<ClientError, String?>

    suspend fun getForeverSpecializations(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, List<WowForeverSpecialization>>

    suspend fun getForeverSpellMedia(region: String, id: Long): Either<ClientError, String?>

    suspend fun getForeverStatistics(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowStats>

    suspend fun getForeverAvatar(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, String?>

    suspend fun getForeverPvpSummary(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverPvp>

    suspend fun getForeverProfessions(
        region: String,
        name: String,
        surname: String
    ): Either<ClientError, WowForeverProfessions>

    suspend fun getForeverProfessionMedia(region: String, id: Long): Either<ClientError, String?>

    suspend fun getCharacterMedia(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, String?>

    suspend fun getCharacterEquipment(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowEquippedItemRef>>

    suspend fun getCharacterSpecializations(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowSpecialization>>

    suspend fun getCharacterStats(
        mode: WowClassicMode,
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowStats>

    suspend fun getMopCharacterEquipment(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, List<WowEquippedItemRef>>

    suspend fun getMopCharacterStats(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowMopStats>

    suspend fun getMopCharacterSpecializations(
        region: String,
        realm: String,
        character: String
    ): Either<ClientError, WowMopTalents>

    suspend fun getItemMedia(mode: WowClassicMode, region: String, id: Long): Either<ClientError, String?>
    suspend fun getItem(mode: WowClassicMode, region: String, id: Long): Either<ClientError, WowItemDetails>
    suspend fun getClassicGuildRoster(
        mode: WowClassicMode,
        region: String,
        realm: String,
        guild: String
    ): Either<ClientError, GuildRoster>

    suspend fun getRetailGuildRoster(
        region: String,
        realm: String,
        guild: String
    ): Either<ClientError, GuildRoster>

    suspend fun getMythicKeystoneProfile(
        region: String,
        realm: String,
        character: String,
        seasonId: Int
    ): Either<ClientError, MythicKeystoneProfile>

}