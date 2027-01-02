package com.kos.entities.repository

import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.entities.domain.*
import com.kos.views.Game
import com.kos.views.repository.ViewsDatabaseRepository
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import com.kos.common.ioTransaction
import java.time.OffsetDateTime

class EntitiesDatabaseRepository(private val db: Database) : EntitiesRepository {

    private val wowEntityRepository = WowEntityDatabaseRepository(db)
    private val wowClassicEntityRepository = WowClassicEntityDatabaseRepository(db)
    private val lolEntityRepository = LolEntityDatabaseRepository(db)
    private val wowForeverEntityRepository = WowForeverEntityDatabaseRepository(db)

    private fun repositoryFor(game: Game): GameEntityRepository = when (game) {
        Game.WOW -> wowEntityRepository
        Game.WOW_CLASSIC -> wowClassicEntityRepository
        Game.LOL -> lolEntityRepository
        Game.WOW_FOREVER -> wowForeverEntityRepository
    }

    override suspend fun withState(initialState: EntitiesState): EntitiesDatabaseRepository {
        wowEntityRepository.withState(initialState.wowEntities)
        wowClassicEntityRepository.withState(initialState.wowClassicEntities)
        lolEntityRepository.withState(initialState.lolEntities)
        wowForeverEntityRepository.withState(initialState.wowForeverEntities)
        return this
    }

    object Entities : Table("entities") {
        val id = long("id")

        override val primaryKey = PrimaryKey(id)
    }

    override suspend fun insert(
        entities: List<InsertEntityRequest>,
        game: Game
    ): List<Entity> = repositoryFor(game).insert(entities)

    override suspend fun update(
        id: Long,
        entity: InsertEntityRequest,
        game: Game
    ): Int = repositoryFor(game).update(id, entity)

    override suspend fun get(id: Long, game: Game): Entity? = repositoryFor(game).get(id)

    override suspend fun get(request: EntityRequest, game: Game): Entity? = repositoryFor(game).get(request)

    override suspend fun get(entity: InsertEntityRequest, game: Game): Entity? = repositoryFor(game).get(entity)

    override suspend fun get(game: Game): List<Entity> = repositoryFor(game).getAll()

    override suspend fun getEntitiesOlderThan(game: Game, olderThanMinutes: Long, maxEntities: Int): List<Entity> =
        repositoryFor(game).getOlderThan(olderThanMinutes, maxEntities)

    override suspend fun getViewsFromEntity(id: Long, game: Game?): List<String> {
        return ioTransaction(db) {
            ViewsDatabaseRepository.ViewEntities.selectAll()
                .where { ViewsDatabaseRepository.ViewEntities.entityId.eq(id) }
                .map {
                    it[ViewsDatabaseRepository.ViewEntities.viewId]
                }
        }
    }

    override suspend fun getTracked(query: GetTrackedEntitiesQuery): GetTrackedEntitiesResponse = when (query.game) {
        Game.WOW -> wowEntityRepository.getTracked(query)
        Game.WOW_CLASSIC -> wowClassicEntityRepository.getTracked(query)
        Game.LOL -> lolEntityRepository.getTracked(query)
        Game.WOW_FOREVER -> wowForeverEntityRepository.getTracked(query)
    }

    override suspend fun search(text: String, game: Game, limit: Int): List<Entity> =
        repositoryFor(game).search(text, limit)

    override suspend fun delete(id: Long) {
        return ioTransaction(db) {
            Entities.deleteWhere { Entities.id.eq(id) }
        }
    }

    override suspend fun state(): EntitiesState = EntitiesState(
        wowEntityRepository.state(),
        wowClassicEntityRepository.state(),
        lolEntityRepository.state(),
        wowForeverEntityRepository.state()
    )
}

internal suspend fun selectNextId(db: Database): Long =
    ioTransaction(db) {
        TransactionManager.current().exec("""select nextval('entities_ids') as id""") { rs ->
            if (rs.next()) rs.getLong("id")
            else -1
        }
    } ?: -1

internal fun Expression<String>.startsWith(prefix: String): Op<Boolean> {
    val literal = LikePattern.ofLiteral(prefix.lowercase())
    return this like literal.copy(pattern = "${literal.pattern}%")
}

// Sorts by each text column in order, shortest first.
internal fun searchQuery(
    entityIdColumn: Column<Long>,
    textColumns: List<Column<String>>,
    condition: Op<Boolean>,
    limit: Int,
    mapper: (ResultRow) -> Entity
): List<Entity> =
    entityIdColumn.table
        .selectAll()
        .where { condition }
        .orderBy(
            *textColumns.flatMap { listOf(it.charLength() to SortOrder.ASC, it to SortOrder.ASC) }.toTypedArray(),
            entityIdColumn to SortOrder.ASC
        )
        .limit(limit)
        .map(mapper)

internal fun entitiesOlderThanQuery(
    entityIdColumn: Column<Long>,
    game: Game,
    olderThanMinutes: Long,
    mapper: (ResultRow) -> Entity,
    limit: Int
): List<Entity> {
    val caches = DataCacheDatabaseRepository.DataCaches
    val subQuery = caches
        .select(caches.entityId, caches.inserted.max().alias("inserted"))
        .where { caches.game eq game.toString() }
        .groupBy(caches.entityId)
    val subQueryAliased = subQuery.alias("dc")
    val threshold = OffsetDateTime.now().minusMinutes(olderThanMinutes).toString()

    return entityIdColumn.table
        .leftJoin(subQueryAliased, { entityIdColumn }, { subQueryAliased[caches.entityId] })
        .selectAll().where {
            subQueryAliased[caches.inserted].isNull() or
                    (subQueryAliased[caches.inserted] lessEq threshold)
        }
        .orderBy(subQueryAliased[caches.inserted], SortOrder.ASC_NULLS_FIRST)
        .limit(limit)
        .map(mapper)
}

internal fun trackedEntitiesQuery(
    entityIdColumn: Column<Long>,
    nameColumn: Column<String>,
    query: GetTrackedEntitiesQuery,
    mapper: (ResultRow) -> Entity
): GetTrackedEntitiesResponse {
    val caches = DataCacheDatabaseRepository.DataCaches
    val lastCachedAt = caches.inserted.max().alias("last_cached_at")
    val cachesByEntity = caches
        .select(caches.entityId, lastCachedAt)
        .where { caches.game eq query.game.toString() }
        .groupBy(caches.entityId)
        .alias("dc")

    val viewEntities = ViewsDatabaseRepository.ViewEntities
    val views = ViewsDatabaseRepository.Views
    val viewsCount = viewEntities.viewId.count().alias("views_count")
    val viewsByEntity = viewEntities
        .join(views, JoinType.INNER, viewEntities.viewId, views.id)
        .select(viewEntities.entityId, viewsCount)
        .where { views.game eq query.game.toString() }
        .groupBy(viewEntities.entityId)
        .alias("ve")

    val lastCachedAtField = cachesByEntity[lastCachedAt]
    val viewsCountField = viewsByEntity[viewsCount]
    val filtered = entityIdColumn.table
        .leftJoin(cachesByEntity, { entityIdColumn }, { cachesByEntity[caches.entityId] })
        .leftJoin(viewsByEntity, { entityIdColumn }, { viewsByEntity[viewEntities.entityId] })
        .select(entityIdColumn.table.columns + lastCachedAtField + viewsCountField)
        .where {
            query.name?.let { name ->
                val literal = LikePattern.ofLiteral(name.lowercase())
                nameColumn.lowerCase() like literal.copy(pattern = "%${literal.pattern}%")
            } ?: Op.TRUE
        }

    val totalCount = if (query.includeMetadata) filtered.count().toInt() else null

    val ordered = filtered.orderBy(
        lastCachedAtField to SortOrder.ASC_NULLS_FIRST,
        entityIdColumn to SortOrder.ASC
    )
    val records = (query.limit?.let { ordered.limit(it).offset(((query.page ?: 1) - 1).toLong() * it) } ?: ordered)
        .map { row ->
            TrackedEntity(
                mapper(row),
                row.getOrNull(lastCachedAtField)?.let { OffsetDateTime.parse(it) },
                row.getOrNull(viewsCountField)?.toInt() ?: 0
            )
        }

    return GetTrackedEntitiesResponse(totalCount?.let { TrackedEntitiesMetadata(it) }, records)
}
