package com.kos.clients.raiderio

import com.kos.clients.domain.*
import com.kos.datacache.domain.*
import com.kos.sources.wow.staticdata.wowseason.Dungeon
import com.kos.sources.wow.staticdata.wowseason.Season
import com.kos.sources.wow.WowCharacterProfile

fun RaiderIoProfile.toWowCharacterProfile(specRanks: List<MythicPlusRankWithSpecName>) = WowCharacterProfile(
    name = name,
    realm = realm,
    region = region,
    race = race,
    faction = faction,
    `class` = `class`,
    spec = spec.orEmpty(),
    score = seasonScores[0].scores.all,
    overallRank = mythicPlusRanks.overall.toMythicPlusRank(),
    classRank = mythicPlusRanks.`class`.toMythicPlusRank(),
    specRanks = specRanks,
    bestRuns = mythicPlusBestRuns.map { it.toMythicPlusRun() },
    recentRuns = mythicPlusRecentRuns.map { it.toMythicPlusRun() },
    equippedItemLevel = gear.itemLevelEquipped,
    guild = guild?.name
)

fun MythicPlusRankResponse.toMythicPlusRank() = MythicPlusRank(world, region, realm)

fun MythicPlusRunResponse.toMythicPlusRun() = MythicPlusRun(
    runId = runId,
    dungeonId = dungeonId,
    dungeon = dungeon,
    shortName = shortName,
    keyLevel = keyLevel,
    upgrades = upgrades,
    dateCompleted = dateCompleted,
    clearTimeMs = clearTimeMs,
    dungeonTimeMs = dungeonTimeMs,
    score = score,
    url = url,
    affixes = affixes.map { Affix(it.affix) },
    spec = spec?.let { ClassSpec(it.id, it.name, it.role) }
)

fun SeasonResponse.toSeason() = Season(
    isCurrentSeason = isCurrentSeason,
    name = name,
    slug = slug,
    blizzardSeasonId = blizzardSeasonId,
    dungeons = dungeons.map { Dungeon(it.name, it.shortName, it.dungeonId, it.icon) }
)
