package com.kos.leases

import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.TextColumnType
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.transactions.experimental.newSuspendedTransaction
import java.sql.Connection
import java.time.Duration

class LeasesDatabaseRepository(private val db: Database) : LeasesRepository {

    object Leases : Table("leases") {
        val name = text("name")
        val holder = text("holder")
        val expiresAt = timestampWithTimeZone("expires_at")

        override val primaryKey = PrimaryKey(name)
    }

    // Under the pool's REPEATABLE READ, racing a concurrent renewal fails to serialize instead of re-checking the row.
    override suspend fun tryAcquireOrRenew(name: String, holder: String, ttl: Duration): Boolean =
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
