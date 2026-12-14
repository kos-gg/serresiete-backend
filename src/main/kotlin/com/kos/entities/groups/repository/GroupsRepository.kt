package com.kos.entities.groups.repository

import com.kos.common.WithState
import com.kos.entities.domain.EntityRequest
import com.kos.entities.groups.Group
import com.kos.views.Game

interface GroupsRepository : WithState<GroupsState, GroupsRepository> {
    suspend fun insert(group: Group, viewId: String, game: Game)

    suspend fun getTracked(game: Game): List<Pair<Group, String>>

    suspend fun findTracked(request: EntityRequest, game: Game): Pair<Group, String>?

    suspend fun trackingViewId(group: Group, game: Game): String?

    suspend fun getGroup(viewId: String): Group?
}

data class GroupsState(
    val groups: List<Triple<Group, String, Game>>
)
