package com.kos.views

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.*
import com.kos.eventsourcing.events.Operation

class ViewsController(
    private val viewsService: ViewsService,
) {

    suspend fun getViews(
        client: String?,
        activities: Set<Activity>,
        query: GetViewsQuery
    ): Either<ControllerError, Pair<ViewMetadata?, List<SimpleView>>> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getAnyViews)) {
                    Either.Right(viewsService.getViews(query).withMetadataIfRequested(query.includeMetadata))
                } else if (activities.contains(Activities.getOwnViews)) {
                    Either.Right(viewsService.getOwnViews(client, query).withMetadataIfRequested(query.includeMetadata))
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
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
                            Either.Right(ViewData(maybeView.name, viewsService.getData(maybeView)))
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
                            Either.Right(ViewData(maybeView.name, viewsService.getCachedData(maybeView)))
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
    ): Either<ControllerError, Operation> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> when (val maybeView = viewsService.get(id)) {
                null -> Either.Left(NotFound(id))
                else -> {
                    if (canEditView(maybeView, client, activities)) {
                        if (maybeView.isGuild)
                            Either.Left(GuildViewNotEditable)
                        else if (maybeView.featured != request.featured && !activities.contains(Activities.featureView))
                            Either.Left(CantFeatureView)
                        else viewsService.edit(client, maybeView.id, request)
                    } else
                        Either.Left(NotEnoughPermissions(client))
                }
            }
        }
    }

    suspend fun patchView(
        client: String?,
        request: ViewPatchRequest,
        id: String,
        activities: Set<Activity>
    ): Either<ControllerError, Operation> {
        //TODO: We can propagate view fields to those who are optional from patch, or we can keep it like this to display which fields we modified
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> when (val maybeView = viewsService.get(id)) {
                null -> Either.Left(NotFound(id))
                else -> {
                    if (canEditView(maybeView, client, activities)) {
                        if (maybeView.isGuild && (request.name != null || request.entities != null))
                            Either.Left(GuildViewNotEditable)
                        else if (request.featured != null && !activities.contains(Activities.featureView))
                            Either.Left(CantFeatureView)
                        else if (maybeView.isGuild && request.published == false)
                            Either.Left(GuildViewMustBePublished)
                        else viewsService.patch(client, maybeView.id, request)
                    } else
                        Either.Left(NotEnoughPermissions(client))
                }
            }
        }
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