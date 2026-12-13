package com.kos.entities.groups

import arrow.core.Either
import com.kos.clients.ClientError
import com.kos.entities.domain.Entity
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.repository.EntitiesRepository
import com.kos.entities.repository.getCurrentAndNewMembers
import com.kos.views.Game

data class GroupWithMembers<G : Group, M : InsertEntityRequest>(val group: G, val members: List<M>)

data class ResolvedGroup<G : Group, M : InsertEntityRequest>(
    val group: G,
    val newMembers: List<InsertEntityRequest>,
    val existing: List<Pair<M, Entity>>
)

interface GroupResolver<G : Group, M : InsertEntityRequest> {
    val game: Game
    val entitiesRepository: EntitiesRepository

    suspend fun resolveGroup(group: EntityRequest): GroupWithMembers<G, M>

    suspend fun resolveRoster(newMembers: List<M>): List<InsertEntityRequest>

    fun hasMemberChanged(member: M, tracked: Entity): Boolean

    suspend fun exists(group: EntityRequest): Either<ClientError, G>

    suspend fun resolve(group: EntityRequest): ResolvedGroup<G, M> {
        val (resolvedGroup, members) = resolveGroup(group)
        val (newMembers, existing) = entitiesRepository.getCurrentAndNewMembers(members, game)
        return ResolvedGroup(resolvedGroup, resolveRoster(newMembers), existing)
    }
}
