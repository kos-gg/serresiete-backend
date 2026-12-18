package com.kos.views

import com.kos.common.WithLogger
import com.kos.entities.EntitiesService
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.Resolved
import com.kos.entities.domain.WithAlias
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupsService
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.views.repository.ViewsRepository

class ViewsEventService(
    private val viewsRepository: ViewsRepository,
    private val entitiesService: EntitiesService,
    private val groupsService: GroupsService
) : WithLogger("ViewsEventService") {

    private data class ViewMembers(
        val entities: List<entityIdWithAlias>,
        val unchecked: List<EntityRequest> = emptyList()
    )

    suspend fun createView(viewToBeCreatedEvent: ViewToBeCreatedEvent): ViewCreatedEvent {
        val requested = viewToBeCreatedEvent.entities.inModeOf(viewToBeCreatedEvent.extraArguments)
        val (members, guild) = when (val guildRequest = guildRequestOf(requested, viewToBeCreatedEvent.extraArguments)) {
            null -> resolveAndInsert(requested, viewToBeCreatedEvent.game) to null
            else -> resolveGuildMembers(guildRequest, viewToBeCreatedEvent.game)
        }

        val view = viewsRepository.create(
            viewToBeCreatedEvent.id,
            viewToBeCreatedEvent.name,
            viewToBeCreatedEvent.owner,
            members.entities,
            viewToBeCreatedEvent.game,
            viewToBeCreatedEvent.featured,
            viewToBeCreatedEvent.extraArguments
        )

        guild?.let {
            groupsService.insert(it, view.id, viewToBeCreatedEvent.game)
        }

        return ViewCreatedEvent.fromSimpleView(view, members.unchecked)
    }

    private fun guildRequestOf(
        requested: List<WithAlias<EntityRequest>>,
        extraArguments: ViewExtraArguments?
    ): EntityRequest? =
        requested.firstOrNull()?.value?.takeIf { extraArguments.isGuild }

    private suspend fun List<WithAlias<EntityRequest>>.inModeOfView(viewId: String): List<WithAlias<EntityRequest>> =
        inModeOf(viewsRepository.get(viewId)?.extraArguments)

    private suspend fun resolveAndInsert(requested: List<WithAlias<EntityRequest>>, game: Game): ViewMembers {
        val aliases = requested.distinctBy { it.value }.associate { it.value to it.alias }
        val resolved = entitiesService.resolveEntities(aliases.keys.toList(), game)
        val inserted = entitiesService.insert(resolved.entities.map { it.value }, game)
            .zip(resolved.entities) { entity, new -> Resolved(new.request, entity) }

        return ViewMembers(
            entities = (inserted + resolved.existing).map { it.value.id to aliases[it.request] },
            unchecked = resolved.unchecked
        )
    }

    private suspend fun resolveGuildMembers(guildRequest: EntityRequest, game: Game): Pair<ViewMembers, Group> {
        val resolvedGuild = groupsService.resolve(guildRequest, game)
        groupsService.trackingViewId(resolvedGuild.group, game)?.let { viewId ->
            throw ExpectedFailure("Guild ${resolvedGuild.group.description()} is already tracked by view $viewId")
        }
        val members = entitiesService.insert(resolvedGuild.newMembers, game) +
                resolvedGuild.existing.map { (_, entity) -> entity }

        return ViewMembers(members.map { it.id to null }) to resolvedGuild.group
    }

    suspend fun editView(viewToBeEditedEvent: ViewToBeEditedEvent): ViewEditedEvent {
        val members = resolveAndInsert(
            viewToBeEditedEvent.entities.inModeOfView(viewToBeEditedEvent.id),
            viewToBeEditedEvent.game
        )

        val viewModified = viewsRepository.edit(
            viewToBeEditedEvent.id,
            viewToBeEditedEvent.name,
            viewToBeEditedEvent.published,
            members.entities,
            viewToBeEditedEvent.featured
        )

        return ViewEditedEvent.fromViewModified(
            viewToBeEditedEvent.id,
            viewToBeEditedEvent.game,
            viewModified,
            members.unchecked
        )
    }

    suspend fun patchView(viewToBePatchedEvent: ViewToBePatchedEvent): ViewPatchedEvent {
        val members = viewToBePatchedEvent.entities?.let {
            resolveAndInsert(it.inModeOfView(viewToBePatchedEvent.id), viewToBePatchedEvent.game)
        }
        val patchedView = viewsRepository.patch(
            viewToBePatchedEvent.id,
            viewToBePatchedEvent.name,
            viewToBePatchedEvent.published,
            members?.entities,
            viewToBePatchedEvent.featured
        )

        return ViewPatchedEvent.fromViewPatched(
            viewToBePatchedEvent.id,
            viewToBePatchedEvent.game,
            patchedView,
            members?.unchecked.orEmpty()
        )
    }

    suspend fun joinView(event: ViewOwnerToBeJoinedEvent): ViewOwnerJoinedEvent {
        existingView(event.id)
        viewsRepository.addOwner(event.id, event.owner)
        return ViewOwnerJoinedEvent(event.id, event.owner, event.invitedBy)
    }

    suspend fun leaveView(event: ViewOwnerToBeLeftEvent): EventData {
        val view = existingView(event.id)
        val remainingOwners = viewsRepository.removeOwner(event.id, event.owner)
        return if (remainingOwners.isEmpty()) ViewDeletedEvent(
            view.id,
            view.name,
            view.owners,
            view.entitiesIds,
            view.published,
            view.game,
            view.featured
        ) else ViewOwnerLeftEvent(event.id, event.owner)
    }

    private suspend fun existingView(id: String): SimpleView =
        viewsRepository.get(id) ?: throw ExpectedFailure("View $id no longer exists")

    suspend fun deleteView(event: ViewToBeDeletedEvent): ViewDeletedEvent {
        viewsRepository.delete(event.id)
        return ViewDeletedEvent(
            event.id,
            event.name,
            event.owners,
            event.entities,
            event.published,
            event.game,
            event.featured
        )
    }
}
