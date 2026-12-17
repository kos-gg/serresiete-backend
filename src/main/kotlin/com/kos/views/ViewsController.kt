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
    ): Either<ControllerError, View> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                return when (val maybeView = viewsService.get(id)) {
                    null -> Either.Left(NotFound(id))
                    else -> {
                        if ((client in maybeView.owners && activities.contains(Activities.getOwnView))
                            || activities.contains(Activities.getAnyView)
                        ) Either.Right(maybeView)
                        else Either.Left(NotEnoughPermissions(client))
                    }
                }
            }
        }
    }

    suspend fun getViewData(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, ViewData> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                return when (val maybeView = viewsService.get(id)) {
                    null -> Either.Left(NotFound(id))
                    else -> {
                        if (activities.contains(Activities.getViewData) && maybeView.published) {
                            Either.Right(ViewData(maybeView.name, groupsService.getGroup(id), viewsService.getData(maybeView), maybeView.extraArguments))
                        } else if (!maybeView.published) Either.Left(NotPublished(id))
                        else Either.Left(NotEnoughPermissions(client))
                    }
                }
            }
        }
    }

    suspend fun getViewCachedData(
        client: String?,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, ViewData> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                return when (val maybeView = viewsService.getSimple(id)) {
                    null -> Either.Left(NotFound(id))
                    else -> {
                        if (activities.contains(Activities.getViewCachedData) && maybeView.published)
                            Either.Right(ViewData(maybeView.name, groupsService.getGroup(id), viewsService.getCachedData(maybeView), maybeView.extraArguments))
                        else if (!maybeView.published) Either.Left(NotPublished(id))
                        else Either.Left(NotEnoughPermissions(client))
                    }
                }
            }
        }
    }

    suspend fun createView(
        client: String?,
        request: ViewRequest,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.createViews)) {
                    if (request.featured && !activities.contains(Activities.featureView))
                        Either.Left(CantFeatureView)
                    else viewsService.create(client, request)
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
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
    ): Either<ControllerError, Operation> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> when (val maybeView = viewsService.getSimple(id)) {
                null -> Either.Left(NotFound(id))
                else -> {
                    if (canDeleteView(maybeView, client, activities)) {
                        Either.Right(viewsService.delete(client, maybeView))
                    } else
                        Either.Left(NotEnoughPermissions(client))
                }
            }
        }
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