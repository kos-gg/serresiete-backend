package com.kos.views

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.common.WithLogger
import com.kos.common.error.*
import com.kos.common.hashSingleUseToken
import com.kos.common.newSingleUseToken
import com.kos.datacache.DataCacheService
import com.kos.datacache.domain.Data
import com.kos.entities.EntitiesService
import com.kos.entities.domain.*
import com.kos.entities.groups.GroupsService
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.roles.RolesService
import com.kos.views.repository.ViewsRepository
import java.time.Duration
import java.time.OffsetDateTime
import java.util.*

class ViewsService(
    private val viewsRepository: ViewsRepository,
    private val entitiesService: EntitiesService,
    private val groupsService: GroupsService,
    private val dataCacheService: DataCacheService,
    private val rolesService: RolesService,
    private val eventStore: EventStore
) : WithLogger("ViewsService") {

    suspend fun getOwnViews(owner: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        viewsRepository.getOwnViews(owner, query)

    suspend fun getFollowedViews(follower: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        viewsRepository.getFollowedViews(follower, query)

    suspend fun getViews(query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        viewsRepository.getViews(query)

    suspend fun get(id: String): View? {
        return when (val simpleView = viewsRepository.get(id)) {
            null -> null
            else -> {
                View(
                    simpleView.id,
                    simpleView.name,
                    simpleView.owners,
                    simpleView.published,
                    simpleView.entitiesIds.mapNotNull {
                        entitiesService.get(it, simpleView.game)
                    }.mapNotNull { entity ->
                        viewsRepository.getViewEntity(simpleView.id, entity.id)?.let {
                            EntityWithAlias(entity, it.alias)
                        }
                    },
                    simpleView.game,
                    simpleView.featured,
                    simpleView.extraArguments,
                    simpleView.lastSyncedAt
                )
            }
        }
    }

    suspend fun getSimple(id: String): SimpleView? = viewsRepository.get(id)

    suspend fun updateLastSyncedAt(viewId: String, at: OffsetDateTime) =
        viewsRepository.updateLastSyncedAt(viewId, at)

    suspend fun create(owner: String, request: ViewRequest): Either<CreateViewError, Operation> {
        return either {
            ensureMaxNumberOfEntities(owner, request.entities).bind()
            ensureEntitiesMatchGame(request.entities, request.game).bind()
            ensureValidRegions(request.entities).bind()
            ensureAliases(request.entities).bind()
            ensureRequest(request).bind()

            when (val trackedView = trackingViewOf(request)) {
                null -> {
                    ensureMaxNumberOfViews(owner, request.game).bind()
                    saveViewCreation(owner, request)
                }

                else -> {
                    ensureCanJoin(owner, trackedView).bind()
                    saveJoinView(owner, trackedView.id)
                }
            }
        }
    }

    private suspend fun trackingViewOf(request: ViewRequest): SimpleView? =
        if (request.isGuild)
            groupsService.findTracked(request.entities.inModeOf(request.extraArguments).single(), request.game)
                ?.let { (_, viewId) -> viewsRepository.get(viewId) }
        else null

    private suspend fun saveJoinView(owner: String, viewId: String, invitedBy: String? = null): Operation =
        eventStore.save(
            Event(
                "/views/$viewId",
                UUID.randomUUID().toString(),
                owner = owner,
                eventData = ViewOwnerToBeJoinedEvent(viewId, owner, invitedBy)
            )
        ).copy(resourceId = viewId)

    private suspend fun saveViewCreation(owner: String, request: ViewRequest): Operation {
        val operationId = UUID.randomUUID().toString()
        val viewId = newViewId()
        val aggregateRoot = "/views/$viewId"
        val event = Event(
            aggregateRoot,
            operationId,
            owner = owner,
            eventData = ViewToBeCreatedEvent(
                viewId,
                request.name,
                request.published,
                request.entities,
                request.game,
                owner,
                request.featured,
                request.extraArguments
            )
        )
        return eventStore.save(event).copy(resourceId = viewId)
    }

    suspend fun edit(owner: String, id: String, request: ViewRequest): Either<EditViewError, Operation> {
        return either {
            ensureMaxNumberOfEntities(owner, request.entities).bind()
            ensureEntitiesMatchGame(request.entities, request.game).bind()
            ensureValidRegions(request.entities).bind()
            ensureAliases(request.entities).bind()
            ensureSurnames(request.entities).bind()

            val operationId = UUID.randomUUID().toString()
            val aggregateRoot = "/views/$id"
            val event = Event(
                aggregateRoot,
                operationId,
                owner = owner,
                eventData = ViewToBeEditedEvent(
                    id,
                    request.name,
                    request.published,
                    request.entities,
                    request.game,
                    request.featured
                )
            )
            eventStore.save(event)
        }
    }

    suspend fun patch(owner: String, id: String, request: ViewPatchRequest): Either<EditViewError, Operation> {
        return either {
            ensureMaxNumberOfEntities(owner, request.entities).bind()
            ensureEntitiesMatchGame(request.entities, request.game).bind()
            ensureValidRegions(request.entities).bind()
            ensureAliases(request.entities).bind()
            ensureSurnames(request.entities).bind()

            val operationId = UUID.randomUUID().toString()
            val aggregateRoot = "/views/$id"
            val event = Event(
                aggregateRoot,
                operationId,
                owner = owner,
                eventData = ViewToBePatchedEvent(
                    id,
                    request.name,
                    request.published,
                    request.entities,
                    request.game,
                    request.featured
                )
            )

            eventStore.save(event)
        }
    }

    suspend fun delete(owner: String, viewToDelete: SimpleView): Operation =
        if (owner in viewToDelete.owners) saveLeaveView(owner, viewToDelete.id)
        else saveViewDeletion(owner, viewToDelete)

    suspend fun leaveOwnViews(owner: String) =
        viewsRepository.getOwnViews(owner, GetViewsQuery(null, false, null, null, false)).second
            .forEach { saveLeaveView(owner, it.id) }

    private suspend fun saveLeaveView(owner: String, viewId: String): Operation =
        eventStore.save(
            Event(
                "/views/$viewId",
                UUID.randomUUID().toString(),
                owner = owner,
                eventData = ViewOwnerToBeLeftEvent(viewId, owner)
            )
        )

    private suspend fun saveViewDeletion(owner: String, viewToDelete: SimpleView): Operation {
        val operationId = UUID.randomUUID().toString()
        val aggregateRoot = "/views/${viewToDelete.id}"
        val event = Event(
            aggregateRoot,
            operationId,
            owner = owner,
            eventData = ViewToBeDeletedEvent(
                viewToDelete.id,
                viewToDelete.name,
                viewToDelete.owners,
                viewToDelete.entitiesIds,
                viewToDelete.published,
                viewToDelete.game,
                viewToDelete.featured
            )
        )
        return eventStore.save(event)
    }

    suspend fun follow(follower: String, viewId: String): Either<ControllerError, Unit> = either {
        val view = ensureNotNull(viewsRepository.get(viewId)) { NotFound(viewId) }
        ensure(!view.isGuild) { GuildViewNotFollowable }
        ensure(view.published) { NotPublished(viewId) }
        ensure(follower !in view.owners) { AlreadyViewOwner(viewId) }

        val followedViews =
            viewsRepository.getFollowedViews(follower, GetViewsQuery(view.game, false, null, null, false)).second
        if (followedViews.none { it.id == viewId }) {
            ensure(followedViews.size < getMaxNumberOfFollowedViewsByRole(follower).bind()) { TooMuchFollowedViews }
            val stillExists = viewsRepository.addFollower(viewId, follower)
            ensure(stillExists) { NotFound(viewId) }
        }
    }

    suspend fun unfollow(follower: String, viewId: String): Either<ControllerError, Unit> = either {
        val unfollowed = viewsRepository.removeFollower(viewId, follower)
        ensure(unfollowed) { ViewNotFollowed(viewId) }
    }

    suspend fun invite(owner: String, viewId: String): Either<ControllerError, ViewInvitationResponse> = either {
        val view = ensureNotNull(viewsRepository.get(viewId)) { NotFound(viewId) }
        ensure(owner in view.owners) { NotEnoughPermissions(owner) }
        ensure(!view.isGuild) { GuildViewNotInvitable }
        ensure(view.published) { NotPublished(viewId) }

        val token = newSingleUseToken()
        val now = OffsetDateTime.now()
        val invitation = ViewInvitation(viewId, hashSingleUseToken(token), owner, now.plus(INVITATION_LIFETIME))
        val stillOwner = viewsRepository.addInvitationIfOwner(invitation, now)
        ensure(stillOwner) { NotEnoughPermissions(owner) }
        ViewInvitationResponse(token, invitation.expiresAt)
    }

    suspend fun acceptInvitation(guest: String, viewId: String, token: String): Either<ControllerError, Operation> =
        either {
            val tokenHash = hashSingleUseToken(token)
            val now = OffsetDateTime.now()
            ensure(viewsRepository.hasInvitation(viewId, tokenHash, now)) { InvitationNotValid }
            val view = ensureNotNull(viewsRepository.get(viewId)) { InvitationNotValid }
            ensureCanJoin(guest, view).bind()

            val invitation = viewsRepository.useInvitation(viewId, tokenHash, now)
            ensureNotNull(invitation) { InvitationNotValid }
            saveJoinView(guest, viewId, invitation.createdBy)
        }

    private suspend fun ensureCanJoin(user: String, view: SimpleView): Either<CreateViewError, Unit> = either {
        ensure(user !in view.owners) { AlreadyViewOwner(view.id) }
        ensureMaxNumberOfViews(user, view.game).bind()
    }

    suspend fun getData(view: View): List<WithAlias<Data>> =
        dataCacheService.getData(view.entities.map { it.value.id.withAlias(it.alias) }, oldFirst = false)

    suspend fun getCachedData(simpleView: SimpleView): List<WithAlias<Data>> {
        val aliases = viewsRepository.getViewEntities(simpleView.id).associate { it.entityId to it.alias }
        return dataCacheService.getData(simpleView.entitiesIds.map { it.withAlias(aliases[it]) }, oldFirst = true)
    }

    private suspend fun getMaxNumberOfViewsByRole(owner: String): Either<UserWithoutRoles, Int> = either {
        ensureNotNull(rolesService.getUserRoles(owner).maxOfOrNull { it.maxNumberOfViews }) { UserWithoutRoles }
    }

    private suspend fun getMaxNumberOfFollowedViewsByRole(follower: String): Either<UserWithoutRoles, Int> = either {
        ensureNotNull(
            rolesService.getUserRoles(follower).maxOfOrNull { it.maxNumberOfFollowedViews }) { UserWithoutRoles }
    }

    private suspend fun getMaxNumberOfEntitiesByRole(owner: String): Either<UserWithoutRoles, Int> = either {
        ensureNotNull(
            rolesService.getUserRoles(owner).maxOfOrNull { it.maxNumberOfEntities }) { UserWithoutRoles }
    }

    private suspend fun ensureMaxNumberOfViews(owner: String, game: Game): Either<CreateViewError, Unit> {
        return either {
            val ownerMaxViews = getMaxNumberOfViewsByRole(owner).bind()
            val ownViewsCount =
                viewsRepository.getOwnViews(owner, GetViewsQuery(game, false, null, null, false)).second.size
            ensure(ownViewsCount < ownerMaxViews) { TooMuchViews }
        }
    }

    private suspend fun ensureMaxNumberOfEntities(
        owner: String,
        entities: List<EntityRequest>?
    ): Either<ViewEntitiesError, Unit> {
        return either {
            val ownerMaxNumberOfEntities = getMaxNumberOfEntitiesByRole(owner).bind()
            entities?.let { entitiesToInsert ->
                ensure(entitiesToInsert.size <= ownerMaxNumberOfEntities) { TooMuchEntities }
            }
        }
    }

    private fun ensureEntitiesMatchGame(
        entities: List<EntityRequest>?,
        game: Game
    ): Either<EntitiesDoNotMatchGame, Unit> = either {
        ensure(entities.orEmpty().all { it.belongsTo(game) }) { EntitiesDoNotMatchGame }
    }

    private fun ensureValidRegions(entities: List<EntityRequest>?): Either<InvalidRegion, Unit> = either {
        ensure(entities.orEmpty().all { it.hasValidRegion() }) { InvalidRegion }
    }

    private fun ensureAliases(entities: List<EntityRequest>?): Either<AliasTooLong, Unit> = either {
        ensure(entities.orEmpty().all { it.hasValidAlias() }) { AliasTooLong }
    }

    private fun ensureSurnames(entities: List<EntityRequest>?): Either<MissingSurname, Unit> = either {
        ensure(entities.orEmpty().none { it.missesSurname() }) { MissingSurname }
    }

    private fun ensureRequest(
        request: ViewRequest
    ): Either<CreateViewError, Unit> = either {
        when (request.game) {
            Game.WOW, Game.WOW_FOREVER -> request.extraArguments?.let { extra ->
                ensure(extra is WowExtraArguments) { ExtraArgumentsWrongType }
            }

            Game.WOW_CLASSIC -> ensure(request.extraArguments.hasClassicMode) { ClassicModeRequired }
            Game.LOL -> Unit
        }

        if (request.isGuild) {
            ensure(request.entities.size == 1) { GuildViewMoreThanOneEntity }
            ensure(request.entities.none { it.hasSurname() }) { GuildSurnameNotAllowed }
            ensure(request.published) { GuildViewMustBePublished }
        } else ensureSurnames(request.entities).bind()
    }

    private companion object {
        val INVITATION_LIFETIME: Duration = Duration.ofHours(1)
    }
}
