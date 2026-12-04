package com.kos.entities.groups

import arrow.core.Either
import com.kos.common.WithLogger
import com.kos.entities.EntityUpdater
import com.kos.entities.GroupUpdateFailed
import com.kos.entities.PartialFailure
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.InsertEntityRequest
import com.kos.entities.repository.EntitiesRepository
import com.kos.views.repository.ViewsRepository

class GroupUpdater<M : InsertEntityRequest>(
    private val groupResolver: GroupResolver<*, M>,
    private val entitiesRepository: EntitiesRepository,
    private val viewsRepository: ViewsRepository
) : EntityUpdater<Pair<Group, String>>, WithLogger("GroupUpdater") {

    override suspend fun update(entities: List<Pair<Group, String>>): List<PartialFailure> =
        entities.groupBy { it.first.externalId }
            .values
            .mapNotNull { rows ->
                val group = rows.first().first
                update(group, group.toRequest(), rows.map { it.second })
            }

    suspend fun update(
        group: Group,
        request: EntityRequest,
        viewIds: List<String>,
        canLeaveView: suspend (entityId: Long) -> Boolean = { true }
    ): PartialFailure? =
        Either.catch { updateGroup(group, request, viewIds, canLeaveView) }
            .leftOrNull()
            ?.let { GroupUpdateFailed(group, it) }

    private suspend fun updateGroup(
        group: Group,
        request: EntityRequest,
        viewIds: List<String>,
        canLeaveView: suspend (entityId: Long) -> Boolean
    ) {
        logger.info("Updating ${groupResolver.game} group ${group.description()} (${viewIds.size} view(s))")
        val resolved = groupResolver.resolve(request)

        renameChangedMembers(resolved)

        val inserted = entitiesRepository.insert(resolved.newMembers, groupResolver.game)
        logger.info("Inserted new entities $inserted to EntityRepository")

        val inGroup = (resolved.existing.map { (_, entity) -> entity.id } + inserted.map { it.id }).toSet()
        syncViewMembership(group, viewIds, inGroup, canLeaveView)

        logger.info("Finished updating ${groupResolver.game} group ${group.description()}")
    }

    private suspend fun renameChangedMembers(resolved: ResolvedGroup<*, M>) =
        resolved.existing
            .filter { (member, entity) -> groupResolver.hasMemberChanged(member, entity) }
            .forEach { (member, entity) -> entitiesRepository.update(entity.id, member, groupResolver.game) }

    private suspend fun syncViewMembership(
        group: Group,
        viewIds: List<String>,
        inGroup: Set<Long>,
        canLeaveView: suspend (entityId: Long) -> Boolean
    ) {
        val currentlyAssociated = viewsRepository.get(viewIds.first())?.entitiesIds?.toSet().orEmpty()
        val noLongerInGroup = (currentlyAssociated - inGroup).filter { canLeaveView(it) }.toSet()
        val joinedGroup = inGroup - currentlyAssociated

        if (noLongerInGroup.isNotEmpty()) {
            viewIds.forEach { viewId ->
                logger.info("Disassociating ${noLongerInGroup.size} entities from viewId $viewId and group ${group.name}")
                viewsRepository.disassociateEntitiesFromView(noLongerInGroup, viewId)
            }
        }

        if (joinedGroup.isNotEmpty()) {
            viewIds.forEach { viewId ->
                logger.info("Associating $joinedGroup entities to viewId $viewId and group ${group.name}")
                viewsRepository.associateEntitiesIdsToView(joinedGroup.map { it to null }, viewId)
            }
        }
    }
}
