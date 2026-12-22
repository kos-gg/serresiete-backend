package com.kos.views.repository

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import com.kos.common.fold
import com.kos.common.getOrThrow
import com.kos.common.ioTransaction
import com.kos.credentials.repository.CredentialsDatabaseRepository.Users
import com.kos.entities.repository.EntitiesDatabaseRepository.Entities
import com.kos.views.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.javatime.CurrentTimestampWithTimeZone
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.*
import java.sql.Connection
import java.time.OffsetDateTime

class ViewsDatabaseRepository(private val db: Database) : ViewsRepository {

    private val json = Json {
        serializersModule = SerializersModule {
            polymorphic(ViewExtraArguments::class) {
                subclass(WowExtraArguments::class, WowExtraArguments.serializer())
                subclass(WowClassicExtraArguments::class, WowClassicExtraArguments.serializer())
            }
        }
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    override suspend fun withState(initialState: ViewsState): ViewsDatabaseRepository {
        ioTransaction(db) {
            Views.batchInsert(initialState.views) {
                this[Views.id] = it.id
                this[Views.name] = it.name
                this[Views.published] = it.published
                this[Views.game] = it.game.toString()
                this[Views.featured] = it.featured
                this[Views.lastSyncedAt] = it.lastSyncedAt?.toString()
                this[Views.extraArguments] =
                    it.extraArguments?.let { ea -> json.encodeToString<ViewExtraArguments>(ea) }
            }
            ViewOwners.batchInsert(initialState.views.flatMap { view -> view.owners.map { view.id to it } }) {
                this[ViewOwners.viewId] = it.first
                this[ViewOwners.owner] = it.second
            }
            ViewEntities.batchInsert(initialState.viewEntities) {
                this[ViewEntities.viewId] = it.viewId
                this[ViewEntities.entityId] = it.entityId
                this[ViewEntities.alias] = it.alias
            }
        }
        return this
    }

    object Views : Table("views") {
        val id = varchar("id", 48)
        val name = varchar("name", 128)
        val published = bool("published")
        val game = text("game")
        val featured = bool("featured")
        val extraArguments = text("extra_arguments").nullable()
        val lastSyncedAt = text("last_synced_at").nullable()
        val nextSyncAt = timestampWithTimeZone("next_sync_at").nullable()

        override val primaryKey = PrimaryKey(id)
    }

    object ViewOwners : Table("view_owners") {
        val viewId = varchar("view_id", 48).references(Views.id, onDelete = ReferenceOption.CASCADE)
        val owner = varchar("owner", 48)
        val joinedAt = timestampWithTimeZone("joined_at").defaultExpression(CurrentTimestampWithTimeZone)

        override val primaryKey = PrimaryKey(viewId, owner)
    }

    object ViewFollowers : Table("view_followers") {
        val viewId = varchar("view_id", 48).references(Views.id, onDelete = ReferenceOption.CASCADE)
        val follower = varchar("follower", 48).references(Users.userName, onDelete = ReferenceOption.CASCADE)
        val followedAt = timestampWithTimeZone("followed_at").defaultExpression(CurrentTimestampWithTimeZone)

        override val primaryKey = PrimaryKey(viewId, follower)
    }

    object ViewInvitations : Table("view_invitations") {
        val tokenHash = varchar("token_hash", 64)
        val viewId = varchar("view_id", 48)
        val createdBy = varchar("created_by", 48)
        val expiresAt = timestampWithTimeZone("expires_at")

        override val primaryKey = PrimaryKey(tokenHash)
    }

    private fun resultRowToSimpleView(row: ResultRow, entityIds: List<Long>, owners: List<String>): SimpleView {
        return SimpleView(
            row[Views.id],
            row[Views.name],
            owners,
            row[Views.published],
            entityIds,
            Game.fromString(row[Views.game]).getOrThrow(),
            row[Views.featured],
            row[Views.extraArguments]?.let { json.decodeFromString<ViewExtraArguments>(it) },
            row[Views.lastSyncedAt]?.let { OffsetDateTime.parse(it) }
        )
    }

    private fun resultRowsToSimpleViews(rows: List<ResultRow>): List<SimpleView> {
        if (rows.isEmpty()) return emptyList()
        val viewIds = rows.map { it[Views.id] }
        val entityIdsByView = ViewEntities.selectAll()
            .where { ViewEntities.viewId inList viewIds }
            .map { resultRowToViewEntity(it) }
            .groupBy({ it.viewId }, { it.entityId })
        val ownersByView = ownersOf(viewIds)

        return rows.map { row ->
            resultRowToSimpleView(
                row,
                entityIdsByView[row[Views.id]] ?: emptyList(),
                ownersByView[row[Views.id]] ?: emptyList()
            )
        }
    }

    private fun ownersOf(viewIds: List<String>): Map<String, List<String>> =
        ViewOwners.selectAll()
            .where { ViewOwners.viewId inList viewIds }
            .orderBy(ViewOwners.joinedAt to SortOrder.ASC, ViewOwners.owner to SortOrder.ASC)
            .groupBy({ it[ViewOwners.viewId] }, { it[ViewOwners.owner] })

    object ViewEntities : Table("view_entities") {
        val entityId = long("entity_id").references(
            Entities.id, onDelete = ReferenceOption.CASCADE
        )
        val viewId = varchar("view_id", 48).references(
            Views.id, onDelete = ReferenceOption.CASCADE
        )
        val alias = varchar("alias", 48).nullable()
    }

    private fun resultRowToViewEntity(row: ResultRow): ViewEntity = ViewEntity(
        row[ViewEntities.entityId],
        row[ViewEntities.viewId],
        row[ViewEntities.alias]
    )

    override suspend fun get(id: String): SimpleView? {
        return ioTransaction(db) {
            resultRowsToSimpleViews(Views.selectAll().where { Views.id.eq(id) }.toList())
        }.singleOrNull()
    }

    override suspend fun create(
        id: String,
        name: String,
        owner: String,
        entitiesIds: List<entityIdWithAlias>,
        game: Game,
        featured: Boolean,
        extraArguments: ViewExtraArguments?,
    ): SimpleView {
        ioTransaction(db) {
            if (Views.selectAll().where { Views.id eq id }.empty()) {
                Views.insert {
                    it[Views.id] = id
                    it[Views.name] = name
                    it[published] = true
                    it[Views.game] = game.toString()
                    it[Views.featured] = featured
                    it[Views.extraArguments] =
                        extraArguments?.let { ea -> json.encodeToString<ViewExtraArguments>(ea) }
                }
                ViewOwners.insert {
                    it[viewId] = id
                    it[ViewOwners.owner] = owner
                }
            }
            associateEntitiesIdsToViewQuery(entitiesIds, id)
        }
        return SimpleView(id, name, listOf(owner), true, entitiesIds.map { it.first }, game, featured, extraArguments)
    }

    override suspend fun edit(
        id: String,
        name: String,
        published: Boolean,
        entities: List<entityIdWithAlias>,
        featured: Boolean
    ): ViewModified {
        ioTransaction(db) {
            Views.update({ Views.id.eq(id) }) {
                it[Views.name] = name
                it[Views.published] = published
                it[Views.featured] = featured
            }
            ViewEntities.deleteWhere { viewId.eq(id) }
            associateEntitiesIdsToViewQuery(entities, id)
        }
        return ViewModified(id, name, published, entities.map { it.first }, featured)
    }

    override suspend fun patch(
        id: String,
        name: String?,
        published: Boolean?,
        entities: List<entityIdWithAlias>?,
        featured: Boolean?
    ): ViewPatched {
        ioTransaction(db) {
            name?.let { Views.update({ Views.id.eq(id) }) { statement -> statement[Views.name] = it } }
            published?.let { Views.update({ Views.id.eq(id) }) { statement -> statement[Views.published] = it } }
            entities?.let {
                ViewEntities.deleteWhere { viewId.eq(id) }
                associateEntitiesIdsToViewQuery(it, id)
            }
            featured?.let { Views.update({ Views.id.eq(id) }) { statement -> statement[Views.featured] = it } }
        }
        return ViewPatched(id, name, published, entities?.map { it.first }, featured)
    }

    private fun associateEntitiesIdsToViewQuery(
        entitiesIds: List<entityIdWithAlias>,
        id: String
    ): List<ResultRow> = ViewEntities.batchInsert(entitiesIds, ignore = true) {
        this[ViewEntities.viewId] = id
        this[ViewEntities.entityId] = it.first
        this[ViewEntities.alias] = it.second
    }

    override suspend fun associateEntitiesIdsToView(
        entities: List<entityIdWithAlias>,
        id: String
    ) {
        ioTransaction(db) { associateEntitiesIdsToViewQuery(entities, id) }
    }

    override suspend fun disassociateEntitiesFromView(
        entities: Set<Long>,
        id: String
    ) {
        ioTransaction(db) {
            ViewEntities.deleteWhere { viewId.eq(id) and entityId.inList(entities) }
        }
    }

    override suspend fun delete(id: String) {
        ioTransaction(db) { Views.deleteWhere { Views.id.eq(id) } }
    }

    override suspend fun addOwner(viewId: String, owner: String) {
        ioTransaction(db) {
            ViewOwners.insertIgnore {
                it[ViewOwners.viewId] = viewId
                it[ViewOwners.owner] = owner
            }
            ViewFollowers.deleteWhere { (ViewFollowers.viewId eq viewId) and (follower eq owner) }
        }
    }

    override suspend fun removeOwner(viewId: String, owner: String): List<String> =
        ioTransaction(db) {
            ViewOwners.deleteWhere { (ViewOwners.viewId eq viewId) and (ViewOwners.owner eq owner) }
            ownersOf(listOf(viewId))[viewId].orEmpty()
                .also { remainingOwners -> if (remainingOwners.isEmpty()) Views.deleteWhere { id eq viewId } }
        }

    override suspend fun addFollower(viewId: String, follower: String): Boolean =
        ioTransaction(db) {
            val exists = !Views.selectAll().where { Views.id eq viewId }
                .forUpdate(ForUpdateOption.PostgreSQL.ForKeyShare())
                .empty()
            if (exists) ViewFollowers.insertIgnore {
                it[ViewFollowers.viewId] = viewId
                it[ViewFollowers.follower] = follower
            }
            exists
        }

    override suspend fun removeFollower(viewId: String, follower: String): Boolean =
        ioTransaction(db) {
            ViewFollowers.deleteWhere {
                (ViewFollowers.viewId eq viewId) and (ViewFollowers.follower eq follower)
            } > 0
        }

    override suspend fun addInvitationIfOwner(invitation: ViewInvitation, now: OffsetDateTime): Boolean =
        ioTransaction(db, Connection.TRANSACTION_READ_COMMITTED) {
            ViewInvitations.deleteWhere { expiresAt lessEq now }
            val isOwner = !ViewOwners.selectAll()
                .where { (ViewOwners.viewId eq invitation.viewId) and (ViewOwners.owner eq invitation.createdBy) }
                .forUpdate(ForUpdateOption.PostgreSQL.ForKeyShare())
                .empty()
            if (isOwner) ViewInvitations.insert {
                it[tokenHash] = invitation.tokenHash
                it[viewId] = invitation.viewId
                it[createdBy] = invitation.createdBy
                it[expiresAt] = invitation.expiresAt
            }
            isOwner
        }

    override suspend fun hasInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): Boolean =
        ioTransaction(db) {
            !ViewInvitations.selectAll().where { usableInvitation(viewId, tokenHash, now) }.empty()
        }

    // Under the pool's REPEATABLE READ, losing a race for the invitation fails to serialize instead of finding it gone.
    override suspend fun useInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): ViewInvitation? =
        ioTransaction(db, Connection.TRANSACTION_READ_COMMITTED) {
            ViewInvitations
                .deleteReturning { usableInvitation(viewId, tokenHash, now) }
                .singleOrNull()
                ?.let(::resultRowToViewInvitation)
        }

    private fun resultRowToViewInvitation(row: ResultRow): ViewInvitation =
        ViewInvitation(
            row[ViewInvitations.viewId],
            row[ViewInvitations.tokenHash],
            row[ViewInvitations.createdBy],
            row[ViewInvitations.expiresAt]
        )

    private fun usableInvitation(viewId: String, tokenHash: String, now: OffsetDateTime): Op<Boolean> =
        (ViewInvitations.viewId eq viewId) and
                (ViewInvitations.tokenHash eq tokenHash) and
                (ViewInvitations.expiresAt greater now)

    override suspend fun getViews(query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        queryViews(null, query)

    override suspend fun getOwnViews(owner: String, query: GetViewsQuery): Pair<ViewMetadata, List<SimpleView>> =
        queryViews(
            Views.id inSubQuery ViewOwners.select(ViewOwners.viewId).where { ViewOwners.owner eq owner },
            query
        )

    override suspend fun getFollowedViews(
        follower: String,
        query: GetViewsQuery
    ): Pair<ViewMetadata, List<SimpleView>> =
        queryViews(
            (Views.published eq true) and
                    (Views.id inSubQuery ViewFollowers.select(ViewFollowers.viewId)
                        .where { ViewFollowers.follower eq follower }),
            query
        )

    private suspend fun queryViews(
        userCondition: Op<Boolean>?,
        query: GetViewsQuery
    ): Pair<ViewMetadata, List<SimpleView>> {
        val (game, featured, page, limit, includeMetadata) = query
        return ioTransaction(db) {
            val featuredCondition = if (featured) Views.featured eq true else null
            val gameCondition = game?.let { Views.game eq it.toString() }

            val queryWithWhere =
                Views.selectAll().adjustWhere {
                    Op.TRUE
                        .andIfNotNull(featuredCondition)
                        .andIfNotNull(gameCondition)
                        .andIfNotNull(userCondition)
                }

            val totalRows = if (includeMetadata) queryWithWhere.count().toInt() else null

            val views = resultRowsToSimpleViews(
                limit.fold(
                    { queryWithWhere },
                    { queryWithWhere.limit(it).offset(((page ?: 1) - 1).toLong() * it) }
                ).toList()
            )

            Pair(ViewMetadata(totalRows), views)
        }
    }

    override suspend fun getViewEntity(viewId: String, entityId: Long): ViewEntity? {
        return ioTransaction(db) {
            ViewEntities.selectAll().where(ViewEntities.entityId.eq(entityId) and ViewEntities.viewId.eq(viewId))
                .map { resultRowToViewEntity(it) }.singleOrNull()
        }
    }

    override suspend fun getViewEntities(viewId: String): List<ViewEntity> =
        ioTransaction(db) {
            ViewEntities.selectAll().where(ViewEntities.viewId.eq(viewId)).map { resultRowToViewEntity(it) }
        }

    override suspend fun reserveSync(
        viewId: String,
        now: OffsetDateTime,
        nextSyncAt: OffsetDateTime
    ): Either<OffsetDateTime, Unit> =
        ioTransaction(db, Connection.TRANSACTION_READ_COMMITTED) {
            val reserved = Views.update({
                (Views.id eq viewId) and (Views.nextSyncAt.isNull() or (Views.nextSyncAt lessEq now))
            }) {
                it[Views.nextSyncAt] = nextSyncAt
            } > 0
            if (reserved) Unit.right()
            else Views.select(Views.nextSyncAt).where { Views.id eq viewId }.single()[Views.nextSyncAt]!!.left()
        }

    override suspend fun updateLastSyncedAt(viewId: String, at: OffsetDateTime) {
        ioTransaction(db) {
            Views.update({ Views.id.eq(viewId) }) {
                it[lastSyncedAt] = at.toString()
            }
        }
    }

    override suspend fun state(): ViewsState {
        return ioTransaction(db) {
            ViewsState(
                resultRowsToSimpleViews(Views.selectAll().toList()),
                ViewEntities.selectAll().map { resultRowToViewEntity(it) }
            )
        }
    }
}