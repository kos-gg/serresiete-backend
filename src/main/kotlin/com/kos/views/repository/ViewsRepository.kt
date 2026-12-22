package com.kos.views.repository

import arrow.core.Either
import com.kos.common.WithState
import com.kos.views.*
import java.time.OffsetDateTime

data class ViewsState(
    val views: List<SimpleView>,
    val viewEntities: List<ViewEntity>
)

interface ViewsRepository : WithState<ViewsState, ViewsRepository> {
    suspend fun getOwnViews(owner: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>>
    suspend fun getFollowedViews(follower: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>>
    suspend fun get(id: String): SimpleView?
    suspend fun getViews(query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>>
    suspend fun getViewEntity(viewId: String, entityId: Long): ViewEntity?
    suspend fun getViewEntities(viewId: String): List<ViewEntity>

    suspend fun create(
        id: String,
        name: String,
        owner: String,
        entitiesIds: List<Pair<Long, String?>>,
        game: Game,
        featured: Boolean,
        extraArguments: ViewExtraArguments? = null
    ): SimpleView

    suspend fun edit(
        id: String,
        name: String,
        published: Boolean,
        entities: List<Pair<Long, String?>>,
        featured: Boolean
    ): ViewModified

    suspend fun patch(
        id: String,
        name: String?,
        published: Boolean?,
        entities: List<Pair<Long, String?>>?,
        featured: Boolean?
    ): ViewPatched

    suspend fun delete(id: String)
    suspend fun addOwner(viewId: String, owner: String)
    suspend fun removeOwner(viewId: String, owner: String): List<String>
    suspend fun addFollower(viewId: String, follower: String): Boolean
    suspend fun removeFollower(viewId: String, follower: String): Boolean
    suspend fun addInvitationIfOwner(invitation: ViewInvitation, now: OffsetDateTime): Boolean
    suspend fun hasInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): Boolean
    suspend fun useInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): ViewInvitation?
    suspend fun associateEntitiesIdsToView(entities: List<Pair<Long, String?>>, id: String)
    suspend fun disassociateEntitiesFromView(entities: Set<Long>, id: String)
    suspend fun reserveSync(
        viewId: String,
        now: OffsetDateTime,
        nextSyncAt: OffsetDateTime
    ): Either<OffsetDateTime, Unit>
    suspend fun updateLastSyncedAt(viewId: String, at: OffsetDateTime)
}