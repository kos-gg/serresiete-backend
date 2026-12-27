package com.kos.views

import com.kos.common.WithLogger
import com.kos.credentials.CredentialsService
import com.kos.entities.EntitiesService
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.ResolvedEntities
import com.kos.entities.groups.Group
import com.kos.entities.groups.GroupsService
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.views.repository.ViewsRepository

class ViewsEventService(
    private val viewsRepository: ViewsRepository,
    private val entitiesService: EntitiesService,
    private val groupsService: GroupsService,
    private val credentialsService: CredentialsService
) : WithLogger("ViewsEventService") {

    suspend fun createView(viewToBeCreatedEvent: ViewToBeCreatedEvent): ViewCreatedEvent {
        val requested = viewToBeCreatedEvent.entities.inModeOf(viewToBeCreatedEvent.extraArguments)
        val (resolved, guild) = when (val guildRequest =
            guildRequestOf(requested, viewToBeCreatedEvent.extraArguments)) {
            null -> entitiesService.resolveEntities(requested, viewToBeCreatedEvent.game) to null
            else -> resolveGuildMembers(guildRequest, viewToBeCreatedEvent.game)
        }

        val inserted = entitiesService
            .insert(resolved.entities.map { it.first }, viewToBeCreatedEvent.game)

        val entities = inserted.zip(resolved.entities.map { it.second }) +
                resolved.existing

        ensureUserExists(viewToBeCreatedEvent.owner)
        val view = viewsRepository.create(
            viewToBeCreatedEvent.id,
            viewToBeCreatedEvent.name,
            viewToBeCreatedEvent.owner,
            entities.map { it.first.id to it.second },
            viewToBeCreatedEvent.game,
            viewToBeCreatedEvent.featured,
            viewToBeCreatedEvent.extraArguments
        )

        guild?.let {
            groupsService.insert(it, view.id, viewToBeCreatedEvent.game)
        }

        return ViewCreatedEvent.fromSimpleView(view, resolved.unchecked)
    }

    private fun guildRequestOf(requested: List<EntityRequest>, extraArguments: ViewExtraArguments?): EntityRequest? =
        requested.firstOrNull()?.takeIf { extraArguments.isGuild }

    private suspend fun List<EntityRequest>.inModeOfView(viewId: String): List<EntityRequest> =
        inModeOf(viewsRepository.get(viewId)?.extraArguments)

    private suspend fun resolveGuildMembers(guildRequest: EntityRequest, game: Game): Pair<ResolvedEntities, Group> {
        val resolvedGuild = groupsService.resolve(guildRequest, game)
        groupsService.trackingViewId(resolvedGuild.group, game)?.let { viewId ->
            throw ExpectedFailure("Guild ${resolvedGuild.group.description()} is already tracked by view $viewId")
        }
        return ResolvedEntities(
            entities = resolvedGuild.newMembers.map { it to null },
            existing = resolvedGuild.existing.map { (_, entity) -> entity to null }
        ) to resolvedGuild.group
    }

    suspend fun editView(viewToBeEditedEvent: ViewToBeEditedEvent): ViewEditedEvent {
        val resolved =
            entitiesService.resolveEntities(
                viewToBeEditedEvent.entities.inModeOfView(viewToBeEditedEvent.id),
                viewToBeEditedEvent.game
            )

        val inserted = entitiesService
            .insert(resolved.entities.map { it.first }, viewToBeEditedEvent.game)

        val entities = inserted.zip(resolved.entities.map { it.second }) +
                resolved.existing
        val viewModified = viewsRepository.edit(
            viewToBeEditedEvent.id,
            viewToBeEditedEvent.name,
            viewToBeEditedEvent.published,
            entities.map { it.first.id to it.second },
            viewToBeEditedEvent.featured
        )

        return ViewEditedEvent.fromViewModified(
            viewToBeEditedEvent.id,
            viewToBeEditedEvent.game,
            viewModified,
            resolved.unchecked
        )
    }

    suspend fun patchView(viewToBePatchedEvent: ViewToBePatchedEvent): ViewPatchedEvent {
        val resolved = viewToBePatchedEvent.entities?.let {
            entitiesService.resolveEntities(it.inModeOfView(viewToBePatchedEvent.id), viewToBePatchedEvent.game)
        }
        val entitiesToInsert = resolved?.let { resolvedEntities ->
            val inserted = entitiesService
                .insert(resolvedEntities.entities.map { it.first }, viewToBePatchedEvent.game)

            inserted.zip(resolvedEntities.entities.map { it.second }) +
                    resolvedEntities.existing
        }
        val patchedView = viewsRepository.patch(
            viewToBePatchedEvent.id,
            viewToBePatchedEvent.name,
            viewToBePatchedEvent.published,
            entitiesToInsert?.map { it.first.id to it.second },
            viewToBePatchedEvent.featured
        )

        return ViewPatchedEvent.fromViewPatched(
            viewToBePatchedEvent.id,
            viewToBePatchedEvent.game,
            patchedView,
            resolved?.unchecked.orEmpty()
        )
    }

    suspend fun joinView(event: ViewOwnerToBeJoinedEvent): ViewOwnerJoinedEvent {
        existingView(event.id)
        ensureUserExists(event.owner)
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

    private suspend fun ensureUserExists(userName: String) {
        credentialsService.getCredential(userName) ?: throw ExpectedFailure("User $userName no longer exists")
    }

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
