package com.kos.views

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.MigrationVersion
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.TestInstance
import java.sql.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShortViewIdsMigrationTest {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private fun flyway(target: MigrationVersion) = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .target(target)
        .load()

    private val oldId = "3f2a9c1e-8b4d-4e2a-9f1c-0123456789ab"

    @Test
    fun `views get a short id everywhere they are referenced and the events are emptied`() {
        flyway(MigrationVersion.fromVersion("1797200000")).migrate()
        embeddedPostgres.postgresDatabase.connection.use { connection ->
            connection.execute(
                """
                insert into views (id, name, game) values ('$oldId', 'raid', 'WOW');
                insert into entities (id) values (1);
                insert into view_entities (entity_id, view_id, alias) values (1, '$oldId', 'tank');
                insert into wow_guilds (blizzard_id, name, realm, region, view_id, game) values (7, 'g', 'r', 'eu', '$oldId', 'WOW');
                insert into users (user_name) values ('eric'), ('kako');
                insert into view_owners (view_id, owner) values ('$oldId', 'eric');
                insert into view_followers (view_id, follower) values ('$oldId', 'kako');
                insert into view_invitations (token_hash, view_id, created_by, expires_at) values ('hash', '$oldId', 'eric', now());
                insert into events (operation_id, aggregate_root, event_type, data, owner, timestamp) values ('op', '/views/$oldId', 'viewCreated', '{}', 'eric', '2026-12-18T10:00:00Z');
                """
            )
        }

        flyway(MigrationVersion.LATEST).migrate()

        embeddedPostgres.postgresDatabase.connection.use { connection ->
            val newId = connection.single("select id from views")
            assertTrue(newId.matches(Regex("[a-zA-Z0-9]{8}")), newId)
            listOf("view_entities", "wow_guilds", "view_owners", "view_followers", "view_invitations").forEach { table ->
                assertEquals(newId, connection.single("select view_id from $table"), table)
            }
            assertEquals("0", connection.single("select count(*) from events"))
        }
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    private fun Connection.execute(sql: String) = createStatement().use { it.execute(sql) }

    private fun Connection.single(sql: String): String = createStatement().use { statement ->
        statement.executeQuery(sql).use { result ->
            result.next()
            result.getString(1)
        }
    }
}
