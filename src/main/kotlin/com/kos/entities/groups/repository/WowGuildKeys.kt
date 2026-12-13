package com.kos.entities.groups.repository

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.groups.BlizzardGuild
import com.kos.entities.groups.Group
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild

data class TrackedGuildKey(val name: String, val realm: String?, val region: String, val mode: WowClassicMode)

fun Group.asBlizzardGuild(): BlizzardGuild = when (this) {
    is BlizzardGuild -> this
}

fun BlizzardGuild.mode(): WowClassicMode = when (this) {
    is WowGuild -> mode
    is WowForeverGuild -> WowClassicMode.DEFAULT
}

fun EntityRequest.trackedGuildKey(): TrackedGuildKey? = when (this) {
    is WowEntityRequest -> TrackedGuildKey(name, realm, region, mode)
    is WowForeverEntityRequest -> TrackedGuildKey(name, null, region, WowClassicMode.DEFAULT)
    is LolEntityRequest -> null
}
