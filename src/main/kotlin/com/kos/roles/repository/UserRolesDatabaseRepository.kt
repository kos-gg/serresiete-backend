package com.kos.roles.repository

import com.kos.common.ioTransaction
import com.kos.roles.Role
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.*

class UserRolesDatabaseRepository(private val db: Database) : UserRolesRepository {

    object UserRoles : Table("credentials_roles") {
        val userName = varchar("user_name", 48)
        val role = varchar("role", 48)

        override val primaryKey = PrimaryKey(userName, role)
    }

    override suspend fun state(): Map<String, List<Role>> =
        ioTransaction(db) {
            UserRoles.selectAll().groupBy({ it[UserRoles.userName] }, { Role.fromString(it[UserRoles.role]) })
        }

    override suspend fun withState(initialState: Map<String, List<Role>>): UserRolesDatabaseRepository {
        ioTransaction(db) {
            UserRoles.batchInsert(initialState.flatMap { (userName, roles) -> roles.map { userName to it } }) {
                this[UserRoles.userName] = it.first
                this[UserRoles.role] = it.second.toString()
            }
        }
        return this
    }

    override suspend fun getUserRoles(userName: String): List<Role> =
        ioTransaction(db) {
            UserRoles.selectAll().where { UserRoles.userName.eq(userName) }.map { Role.fromString(it[UserRoles.role]) }
        }

    override suspend fun setUserRoles(userName: String, roles: Set<Role>) {
        ioTransaction(db) {
            UserRoles.deleteWhere { UserRoles.userName.eq(userName) }
            UserRoles.batchInsert(roles) {
                this[UserRoles.userName] = userName
                this[UserRoles.role] = it.toString()
            }
        }
    }
}
