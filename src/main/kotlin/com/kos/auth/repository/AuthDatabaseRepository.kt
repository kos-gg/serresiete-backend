package com.kos.auth.repository

import com.kos.auth.Authorization
import com.kos.credentials.repository.CredentialsDatabaseRepository.Users
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import com.kos.common.ioTransaction
import java.sql.Connection
import java.time.OffsetDateTime

class AuthDatabaseRepository(private val db: Database) : AuthRepository {

    private val daysBeforeAccessTokenExpires: Long = 1
    private val daysBeforeRefreshTokenExpires: Long = 30

    override suspend fun withState(initialState: List<Authorization>): AuthDatabaseRepository {
        ioTransaction(db) {
            Authorizations.batchInsert(initialState) {
                this[Authorizations.userName] = it.userName
                this[Authorizations.token] = it.token
                this[Authorizations.lastUsed] = it.lastUsed.toString()
                this[Authorizations.validUntil] = it.validUntil?.toString()
                this[Authorizations.isAccess] = it.isAccess
            }
        }
        return this
    }

    object Authorizations : Table("authorizations") {
        val userName = varchar("user_name", 48)
        val token = text("token")
        val lastUsed = text("last_used")
        val validUntil = text("valid_until").nullable()
        val isAccess = bool("is_access")

        override val primaryKey = PrimaryKey(token)
    }

    private fun resultRowToAuthorization(row: ResultRow) = Authorization(
        row[Authorizations.userName],
        row[Authorizations.token],
        OffsetDateTime.parse(row[Authorizations.lastUsed]),
        row[Authorizations.validUntil]?.let {
            OffsetDateTime.parse(it)
        },
        row[Authorizations.isAccess]
    )

    override suspend fun insertToken(
        userName: String,
        token: String,
        isAccess: Boolean
    ): Boolean =
        ioTransaction(db, Connection.TRANSACTION_READ_COMMITTED) {
            val userExists = !Users.selectAll()
                .where { Users.userName eq userName }
                .forUpdate(ForUpdateOption.PostgreSQL.ForKeyShare())
                .empty()
            if (userExists) Authorizations.insert {
                it[Authorizations.userName] = userName
                it[this.token] = token
                it[lastUsed] = OffsetDateTime.now().toString()
                it[validUntil] = OffsetDateTime.now()
                    .plusDays(if (isAccess) daysBeforeAccessTokenExpires else daysBeforeRefreshTokenExpires)
                    .toString()
                it[Authorizations.isAccess] = isAccess
            }
            userExists
        }

    override suspend fun replaceServiceToken(userName: String, token: String) {
        ioTransaction(db) {
            Authorizations.deleteWhere { Authorizations.userName eq userName }
            Authorizations.insert {
                it[Authorizations.userName] = userName
                it[Authorizations.token] = token
                it[lastUsed] = OffsetDateTime.now().toString()
                it[validUntil] = null
                it[isAccess] = true
            }
        }
    }

    override suspend fun deleteTokensFromUser(userName: String): Boolean =
        ioTransaction(db) {
            Authorizations.deleteWhere { this.userName.eq(userName) } > 0
        }

    override suspend fun getAuthorization(token: String): Authorization? {
        return ioTransaction(db) {
            Authorizations.selectAll().where { Authorizations.token eq token }.map { resultRowToAuthorization(it) }
                .singleOrNull()
        }
    }

    override suspend fun deleteExpiredTokens(): Int {
        return ioTransaction(db) {
            Authorizations.deleteWhere { validUntil.less(OffsetDateTime.now().toString()) }
        }
    }

    override suspend fun state(): List<Authorization> {
        return ioTransaction(db) {
            Authorizations.selectAll().map { resultRowToAuthorization(it) }
        }
    }
}