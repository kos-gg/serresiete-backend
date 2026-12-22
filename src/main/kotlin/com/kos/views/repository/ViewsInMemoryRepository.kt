package com.kos.views.repository

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import com.kos.common.InMemoryRepository
import com.kos.common.fold
import com.kos.views.*
import java.time.OffsetDateTime

class ViewsInMemoryRepository : ViewsRepository, InMemoryRepository {

    private val views: MutableList<SimpleView> = mutableListOf()
    private val viewEntities: MutableList<ViewEntity> = mutableListOf()
    private val viewFollowers: MutableSet<Pair<String, String>> = mutableSetOf()
    private val viewInvitations: MutableList<ViewInvitation> = mutableListOf()
    private val nextSyncs: MutableMap<String, OffsetDateTime> = mutableMapOf()

    override suspend fun getOwnViews(owner: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        paginate(views.filter { owner in it.owners }, query)

    override suspend fun getFollowedViews(
        follower: String,
        query: GetViewsQuery
    ): Pair<ViewMetadata, List<SimpleView>> =
        paginate(views.filter { it.published && (it.id to follower) in viewFollowers }, query)

    override suspend fun get(id: String): SimpleView? = views.find { it.id == id }

    override suspend fun create(
        id: String,
        name: String,
        owner: String,
        entitiesIds: List<Pair<Long, String?>>,
        game: Game,
        featured: Boolean,
        extraArguments: ViewExtraArguments?
    ): SimpleView {
        val simpleView =
            SimpleView(id, name, listOf(owner), true, entitiesIds.map { it.first }, game, featured, extraArguments)
        views.add(simpleView)
        entitiesIds.forEach { viewEntities.add(ViewEntity(it.first, id, it.second)) }
        return simpleView
    }

    override suspend fun edit(
        id: String,
        name: String,
        published: Boolean,
        entities: List<Pair<Long, String?>>,
        featured: Boolean
    ): ViewModified {
        val index = views.indexOfFirst { it.id == id }
        val oldView = views[index]
        views.removeAt(index)
        views.add(
            index,
            SimpleView(
                id, name, oldView.owners, published, entities.map { it.first }, oldView.game, featured,
                oldView.extraArguments
            )
        )
        viewEntities.removeIf { it.viewId == id }
        viewEntities.addAll(entities.map { ViewEntity(it.first, id, it.second) })
        return ViewModified(id, name, published, entities.map { it.first }, featured)
    }

    override suspend fun patch(
        id: String,
        name: String?,
        published: Boolean?,
        entities: List<Pair<Long, String?>>?,
        featured: Boolean?
    ): ViewPatched {
        val index = views.indexOfFirst { it.id == id }
        val oldView = views[index]
        views.removeAt(index)
        val simpleView = SimpleView(
            id,
            name ?: oldView.name,
            oldView.owners,
            published ?: oldView.published,
            entities?.map { it.first } ?: oldView.entitiesIds,
            oldView.game,
            featured ?: oldView.featured,
            oldView.extraArguments
        )
        views.add(
            index,
            simpleView
        )
        if (entities != null) {
            viewEntities.removeIf { it.viewId == id }
            viewEntities.addAll(entities.map { ViewEntity(it.first, id, it.second) })
        }
        return ViewPatched(id, name, published, entities?.map { it.first }, featured)
    }

    override suspend fun delete(id: String) {
        val index = views.indexOfFirst { it.id == id }
        views.removeAt(index)
        viewEntities.removeIf { it.viewId == id }
        viewFollowers.removeIf { (viewId, _) -> viewId == id }
        viewInvitations.removeIf { it.viewId == id }
    }

    override suspend fun addOwner(viewId: String, owner: String) {
        val index = views.indexOfFirst { it.id == viewId }
        if (index != -1 && owner !in views[index].owners) {
            views[index] = views[index].copy(owners = views[index].owners + owner)
        }
        viewFollowers.remove(viewId to owner)
    }

    override suspend fun removeOwner(viewId: String, owner: String): List<String> {
        val index = views.indexOfFirst { it.id == viewId }
        if (index == -1) return emptyList()
        val remainingOwners = views[index].owners - owner
        viewInvitations.removeIf { it.viewId == viewId && it.createdBy == owner }
        if (remainingOwners.isEmpty()) delete(viewId)
        else views[index] = views[index].copy(owners = remainingOwners)
        return remainingOwners
    }

    override suspend fun addFollower(viewId: String, follower: String): Boolean {
        val exists = views.any { it.id == viewId }
        if (exists) viewFollowers.add(viewId to follower)
        return exists
    }

    override suspend fun removeFollower(viewId: String, follower: String): Boolean =
        viewFollowers.remove(viewId to follower)

    override suspend fun addInvitationIfOwner(invitation: ViewInvitation, now: OffsetDateTime): Boolean {
        viewInvitations.removeIf { !it.expiresAt.isAfter(now) }
        val isOwner = views.any { it.id == invitation.viewId && invitation.createdBy in it.owners }
        if (isOwner) viewInvitations.add(invitation)
        return isOwner
    }

    override suspend fun hasInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): Boolean =
        viewInvitations.any { it.isUsable(viewId, tokenHash, now) }

    override suspend fun useInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): ViewInvitation? =
        viewInvitations.firstOrNull { it.isUsable(viewId, tokenHash, now) }
            ?.also { viewInvitations.remove(it) }

    private fun ViewInvitation.isUsable(viewId: String, tokenHash: String, now: OffsetDateTime): Boolean =
        this.viewId == viewId && this.tokenHash == tokenHash && expiresAt.isAfter(now)

    override suspend fun getViews(query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        paginate(views.toList(), query)

    private suspend fun paginate(
        candidates: List<SimpleView>,
        query: GetViewsQuery
    ): Pair<ViewMetadata, List<SimpleView>> {
        val (game, featured, page, limit, includeMetadata) = query
        val maybeFeaturedViews = if (featured) candidates.filter { it.featured } else candidates

        val filteredViews = game.fold(
            { maybeFeaturedViews },
            { maybeFeaturedViews.filter { it.game == game } }
        )

        val pagedViews = limit.fold(
            { filteredViews },
            { filteredViews.drop(((page ?: 1) - 1) * it).take(it) }
        )

        val totalCount = if (includeMetadata) filteredViews.count() else null
        return Pair(ViewMetadata(totalCount), pagedViews)
    }

    override suspend fun getViewEntity(viewId: String, entityId: Long): ViewEntity? {
        return viewEntities.firstOrNull { it.entityId == entityId && it.viewId == viewId }
    }

    override suspend fun getViewEntities(viewId: String): List<ViewEntity> =
        viewEntities.filter { it.viewId == viewId }

    override suspend fun associateEntitiesIdsToView(
        entities: List<Pair<Long, String?>>,
        id: String
    ) {
        entities.forEach { viewEntities.add(ViewEntity(it.first, id, it.second)) }
        val index = views.indexOfFirst { it.id == id }
        if (index != -1) {
            views[index] = views[index].copy(entitiesIds = views[index].entitiesIds + entities.map { it.first })
        }
    }

    override suspend fun disassociateEntitiesFromView(
        entities: Set<Long>,
        id: String
    ) {
        viewEntities.removeIf { it.viewId == id && it.entityId in entities }
        val index = views.indexOfFirst { it.id == id }
        if (index != -1) {
            views[index] = views[index].copy(entitiesIds = views[index].entitiesIds.toSet().minus(entities).toList())
        }
    }

    override suspend fun reserveSync(
        viewId: String,
        now: OffsetDateTime,
        nextSyncAt: OffsetDateTime
    ): Either<OffsetDateTime, Unit> {
        nextSyncs[viewId]?.takeIf { it.isAfter(now) }?.let { return it.left() }
        nextSyncs[viewId] = nextSyncAt
        return Unit.right()
    }

    override suspend fun updateLastSyncedAt(viewId: String, at: OffsetDateTime) {
        val index = views.indexOfFirst { it.id == viewId }
        if (index != -1) {
            views[index] = views[index].copy(lastSyncedAt = at)
        }
    }

    override suspend fun state(): ViewsState {
        return ViewsState(views, viewEntities)
    }

    override suspend fun withState(initialState: ViewsState): ViewsInMemoryRepository {
        views.addAll(initialState.views)
        viewEntities.addAll(initialState.viewEntities)

        return this
    }

    override fun clear() {
        views.clear()
        viewEntities.clear()
        viewFollowers.clear()
        viewInvitations.clear()
        nextSyncs.clear()
    }
}