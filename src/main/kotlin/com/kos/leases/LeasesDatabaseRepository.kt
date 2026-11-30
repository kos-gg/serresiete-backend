package com.kos.leases

import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.TextColumnType
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.javatime.timestampWithTimeZone
import org.jetbrains.exposed.sql.statements.StatementType
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import java.sql.Connection
import java.time.Duration

class LeasesDatabaseRepository(private val db: Database) : LeasesRepository {

    object Leases : Table("leases") {
        val name = text("name")
        val holder = text("holder")
        val expiresAt = timestampWithTimeZone("expires_at")

        override val primaryKey = PrimaryKey(name)
    }

    // A single statement, so two instances racing for the same lease can't both get it. READ COMMITTED makes a
    // concurrent renewal re-check the condition on the latest row instead of failing to serialize, as the pool's
    // REPEATABLE READ would.
    override suspend fun tryAcquire(name: String, holder: String, ttl: Duration): Boolean =
        newSuspendedTransaction(Dispatchers.IO, db, Connection.TRANSACTION_READ_COMMITTED) {
            exec(
                """
                insert into leases (name, holder, expires_at) values (?, ?, now() + make_interval(secs => ?::double precision))
                on conflict (name) do update set holder = excluded.holder, expires_at = excluded.expires_at
                where leases.holder = excluded.holder or leases.expires_at < now()
                returning name
                """.trimIndent(),
                listOf(TextColumnType() to name, TextColumnType() to holder, TextColumnType() to ttl.toMillis() / 1000.0),
                StatementType.SELECT
            ) { it.next() } ?: false
        }

    override suspend fun release(name: String, holder: String) {
        newSuspendedTransaction(Dispatchers.IO, db, Connection.TRANSACTION_READ_COMMITTED) {
            Leases.deleteWhere { (Leases.name eq name) and (Leases.holder eq holder) }
        }
    }
}
