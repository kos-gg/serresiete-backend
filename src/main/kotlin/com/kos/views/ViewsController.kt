package com.kos.views

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.*
import com.kos.entities.groups.GroupsService
import com.kos.eventsourcing.events.Operation

class ViewsController(
    private val viewsService: ViewsService,
    private val groupsService: GroupsService
) {

    suspend fun getViews(
        client: String?,
        activities: Set<Activity>,
        query: GetViewsQuery
    ): Either<ControllerError, Pair<ViewMetadata?, List<SimpleView>>> = either {
        ensureNotNull(client) { NotAuthorized }
        when {
            query.followed -> {
                ensure(Activities.followViews in activities) { NotEnoughPermissions(client) }
                viewsService.getFollowedViews(client, query)
            }

            Activities.getAnyViews in activities -> viewsService.getViews(query)
            Activities.getOwnViews in activities -> viewsService.getOwnViews(client, query)
            else -> raise(NotEnoughPermissions(client))
        }.withMetadataIfRequested(query.includeMetadata)
    }

    suspend fun getView(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, View> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.getOwnView in activities || Activities.getAnyView in activities) { NotEnoughPermissions(client) }
        val view = ensureNotNull(viewsService.get(id)) { NotFound(id) }
        ensure(canGetView(view, client, activities)) { NotEnoughPermissions(client) }
        view
    }

    suspend fun getViewData(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, ViewData> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(activities.contains(Activities.getViewData)) { NotEnoughPermissions(client) }

        val view = ensureNotNull(viewsService.get(id)) { NotFound(id) }
        ensure(view.published) { NotPublished(id) }
        ViewData(view.name, view.game, groupsService.getGroup(id), viewsService.getData(view), view.extraArguments)
    }

    suspend fun getViewCachedData(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, ViewData> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.getViewCachedData in activities) { NotEnoughPermissions(client) }

        val view = ensureNotNull(viewsService.getSimple(id)) { NotFound(id) }
        ensure(view.published) { NotPublished(id) }
        ViewData(view.name, view.game, groupsService.getGroup(id), viewsService.getCachedData(view), view.extraArguments)
    }

    suspend fun createView(
        client: String?,
        request: ViewRequest,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.createViews in activities) { NotEnoughPermissions(client) }
        ensure(!request.featured || Activities.featureView in activities) { CantFeatureView }
        viewsService.create(client, request).bind()
    }

    suspend fun editView(
        client: String?,
        request: ViewRequest,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> = either {
        ensureNotNull(client) { NotAuthorized }
        val view = ensureNotNull(viewsService.get(id)) { NotFound(id) }
        ensure(canEditView(view, client, activities)) { NotEnoughPermissions(client) }
        ensure(!view.isGuild) { GuildViewNotEditable }
        ensure(view.featured == request.featured || Activities.featureView in activities) { CantFeatureView }
        viewsService.edit(client, view.id, request).bind()
    }

    suspend fun patchView(
        client: String?,
        request: ViewPatchRequest,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> = either {
        //TODO: We can propagate view fields to those who are optional from patch, or we can keep it like this to display which fields we modified
        ensureNotNull(client) { NotAuthorized }
        val view = ensureNotNull(viewsService.get(id)) { NotFound(id) }
        ensure(canEditView(view, client, activities)) { NotEnoughPermissions(client) }
        if (view.isGuild) {
            ensure(request.name == null && request.entities == null) { GuildViewNotEditable }
            ensure(request.published != false) { GuildViewMustBePublished }
        }
        request.featured?.let { ensure(Activities.featureView in activities) { CantFeatureView } }
        viewsService.patch(client, view.id, request).bind()
    }

    suspend fun deleteView(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.deleteOwnView in activities || Activities.deleteAnyView in activities) {
            NotEnoughPermissions(
                client
            )
        }
        val view = ensureNotNull(viewsService.getSimple(id)) { NotFound(id) }
        ensure(canDeleteView(view, client, activities)) { NotEnoughPermissions(client) }
        viewsService.delete(client, view)
    }

    suspend fun followView(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.followViews in activities) { NotEnoughPermissions(client) }
        viewsService.follow(client, id).bind()
    }

    suspend fun unfollowView(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.followViews in activities) { NotEnoughPermissions(client) }
        viewsService.unfollow(client, id).bind()
    }

    suspend fun inviteToView(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, ViewInvitationResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.editOwnView in activities) { NotEnoughPermissions(client) }
        viewsService.invite(client, id).bind()
    }

    suspend fun acceptInvitation(
        client: String?,
        id: String,
        token: String,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.createViews in activities) { NotEnoughPermissions(client) }
        viewsService.acceptInvitation(client, id, token).bind()
    }

    private fun canGetView(
        maybeView: View,
        client: String?,
        activities: Set<Activity>
    ) = ((client in maybeView.owners && activities.contains(Activities.getOwnView))
            || activities.contains(Activities.getAnyView))

    private fun canDeleteView(
        maybeView: SimpleView,
        client: String?,
        activities: Set<Activity>
    ) = ((client in maybeView.owners && activities.contains(Activities.deleteOwnView))
            || activities.contains(Activities.deleteAnyView))

    private fun canEditView(
        maybeView: View,
        client: String?,
        activities: Set<Activity>
    ) = ((client in maybeView.owners && activities.contains(Activities.editOwnView))
            || activities.contains(Activities.editAnyView))

    private fun Pair<ViewMetadata, List<SimpleView>>.withMetadataIfRequested(
        includeMetadata: Boolean
    ): Pair<ViewMetadata?, List<SimpleView>> = if (includeMetadata) this else Pair(null, second)

}