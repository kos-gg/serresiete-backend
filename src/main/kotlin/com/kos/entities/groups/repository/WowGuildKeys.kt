package com.kos.entities.groups.repository

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.entities.groups.BlizzardGuild
import com.kos.entities.groups.Group

data class TrackedGuildKey(val name: String, val realm: String?, val region: String)

fun Group.asBlizzardGuild(): BlizzardGuild = when (this) {
    is BlizzardGuild -> this
}

fun EntityRequest.trackedGuildKey(): TrackedGuildKey? = when (this) {
    is WowEntityRequest -> TrackedGuildKey(name, realm, region)
    is WowForeverEntityRequest -> TrackedGuildKey(name, null, region)
    is LolEntityRequest -> null
}
