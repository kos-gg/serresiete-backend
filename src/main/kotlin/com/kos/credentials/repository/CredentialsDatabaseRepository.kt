package com.kos.credentials.repository

import com.kos.credentials.Credentials
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import com.kos.common.ioTransaction
import java.sql.SQLException

class CredentialsDatabaseRepository(private val db: Database) : CredentialsRepository {
    override suspend fun withState(initialState: CredentialsRepositoryState): CredentialsDatabaseRepository {
        ioTransaction(db) {
            Users.batchInsert(initialState.users) {
                this[Users.userName] = it.userName
                this[Users.password] = it.password
                this[Users.email] = it.email
            }
        }
        return this
    }

    object Users : Table("users") {
        val userName = varchar("user_name", 48)
        val password = varchar("password", 128).nullable()
        val email = varchar("email", 254).nullable()

        override val primaryKey = PrimaryKey(userName)
    }

    private fun resultRowToUser(row: ResultRow) = Credentials(
        row[Users.userName],
        row[Users.password],
        row[Users.email]
    )

    override suspend fun getCredentials(): List<Credentials> {
        return ioTransaction(db) { Users.selectAll().map { resultRowToUser(it) } }
    }

    override suspend fun getCredentials(userName: String): Credentials? {
        return ioTransaction(db) {
            Users.selectAll().where { Users.userName.eq(userName) }.map { resultRowToUser(it) }.singleOrNull()
        }
    }

    override suspend fun insertCredentials(userName: String, password: String?, email: String?): Boolean {
        return ioTransaction(db) {
            try {
                Users.insert {
                    it[Users.userName] = userName
                    it[Users.password] = password
                    it[Users.email] = email
                }
                true
            } catch (e: SQLException) {
                if (e.sqlState != "23505") throw e
                false
            }
        }
    }

    override suspend fun getCredentialsByEmail(email: String): Credentials? =
        ioTransaction(db) {
            Users.selectAll().where { Users.email eq email }.map { resultRowToUser(it) }.singleOrNull()
        }

    override suspend fun editCredentials(userName: String, newPassword: String?) {
        ioTransaction(db) {
            Users.update({ Users.userName.eq(userName) }) {
                it[password] = newPassword
            }
        }
    }

    override suspend fun deleteCredentials(user: String) {
        ioTransaction(db) {
            Users.deleteWhere { userName.eq(user) }
        }
    }

    override suspend fun state(): CredentialsRepositoryState {
        return ioTransaction(db) {
            CredentialsRepositoryState(Users.selectAll().map { resultRowToUser(it) })
        }
    }
}