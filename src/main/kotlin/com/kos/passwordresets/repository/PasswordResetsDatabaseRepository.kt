package com.kos.passwordresets.repository

import com.kos.common.ioTransaction
import com.kos.passwordresets.PasswordReset
import com.kos.passwordresets.PasswordResetLink
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import java.time.OffsetDateTime

class PasswordResetsDatabaseRepository(private val db: Database) : PasswordResetsRepository {

    object PasswordResets : Table("password_resets") {
        val userName = varchar("user_name", 48)
        val id = varchar("id", 36)
        val requestedAt = timestampWithTimeZone("requested_at")
        val tokenHash = varchar("token_hash", 64).nullable()
        val linkExpiresAt = timestampWithTimeZone("link_expires_at").nullable()

        override val primaryKey = PrimaryKey(userName)
    }

    override suspend fun insertOrRenew(reset: PasswordReset, ifRequestedBefore: OffsetDateTime): Boolean =
        ioTransaction(db) {
            PasswordResets.upsert(
                onUpdateExclude = listOf(PasswordResets.tokenHash, PasswordResets.linkExpiresAt),
                where = { PasswordResets.requestedAt less ifRequestedBefore }
            ) {
                it[userName] = reset.userName
                it[id] = reset.id
                it[requestedAt] = reset.requestedAt
            }.insertedCount > 0
        }

    override suspend fun get(id: String): PasswordReset? =
        ioTransaction(db) {
            PasswordResets.selectAll().where { PasswordResets.id eq id }.map(::resultRowToPasswordReset).singleOrNull()
        }

    override suspend fun getByLink(tokenHash: String, now: OffsetDateTime): PasswordReset? =
        ioTransaction(db) {
            PasswordResets.selectAll()
                .where { (PasswordResets.tokenHash eq tokenHash) and (PasswordResets.linkExpiresAt greater now) }
                .map(::resultRowToPasswordReset)
                .singleOrNull()
        }

    override suspend fun setLink(id: String, link: PasswordResetLink) {
        ioTransaction(db) {
            PasswordResets.update({ PasswordResets.id eq id }) {
                it[tokenHash] = link.tokenHash
                it[linkExpiresAt] = link.expiresAt
            }
        }
    }

    override suspend fun deleteFromUser(userName: String) {
        ioTransaction(db) { PasswordResets.deleteWhere { PasswordResets.userName eq userName } }
    }

    override suspend fun state(): List<PasswordReset> =
        ioTransaction(db) { PasswordResets.selectAll().map(::resultRowToPasswordReset) }

    override suspend fun withState(initialState: List<PasswordReset>): PasswordResetsDatabaseRepository {
        ioTransaction(db) {
            PasswordResets.batchInsert(initialState) {
                this[PasswordResets.userName] = it.userName
                this[PasswordResets.id] = it.id
                this[PasswordResets.requestedAt] = it.requestedAt
                this[PasswordResets.tokenHash] = it.link?.tokenHash
                this[PasswordResets.linkExpiresAt] = it.link?.expiresAt
            }
        }
        return this
    }

    private fun resultRowToPasswordReset(row: ResultRow): PasswordReset =
        PasswordReset(
            row[PasswordResets.id],
            row[PasswordResets.userName],
            row[PasswordResets.requestedAt],
            row[PasswordResets.tokenHash]?.let { tokenHash ->
                row[PasswordResets.linkExpiresAt]?.let { PasswordResetLink(tokenHash, it) }
            }
        )
}
