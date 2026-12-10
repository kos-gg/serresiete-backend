package com.kos.entities.groups.repository

import com.kos.entities.groups.WowGuild
import com.kos.views.Game
import com.kos.views.repository.ViewsDatabaseRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WowGuildsDatabaseRepositoryTest : GroupsRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    private val db = Database.connect(embeddedPostgres.postgresDatabase)
    private val viewsRepository = ViewsDatabaseRepository(db)
    override val repository = WowGuildsDatabaseRepository(db)

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    override suspend fun createView(owner: String, game: Game): String {
        val id = UUID.randomUUID().toString()
        viewsRepository.create(id, "view-$id", owner, listOf(), game, false, null)
        return id
    }

    @Test
    fun `deleting the view that tracks a guild frees the guild for another view`() {
        runBlocking {
            val viewA = createView("sanxei", Game.WOW)
            val viewB = createView("sanxei", Game.WOW)
            repository.insert(WowGuild("guild", "realm", "region", 1L), viewA, Game.WOW)

            viewsRepository.delete(viewA)
            assertEquals(listOf(), repository.getTracked(Game.WOW))

            repository.insert(WowGuild("guild", "realm", "region", 1L), viewB, Game.WOW)
            assertEquals(listOf(viewB), repository.getTracked(Game.WOW).map { it.second })
        }
    }
}
