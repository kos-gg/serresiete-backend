package com.kos.roles.repository

import com.kos.roles.Role
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class RolesDatabaseRepository(private val db: Database) : RolesRepository {

    object Roles : Table("roles") {
        val role = varchar("role", 256)

        override val primaryKey = PrimaryKey(role)
    }

    private fun resultRowToActivity(row: ResultRow): Role = Role.fromString(row[Roles.role])

    override suspend fun getRoles(): List<Role> {
        return ioTransaction(db) {
            Roles.selectAll().map { resultRowToActivity(it) }
        }
    }

    override suspend fun state(): List<Role> {
        return getRoles()
    }

    override suspend fun withState(initialState: List<Role>): RolesRepository {
        ioTransaction(db) {
            Roles.batchInsert(initialState) {
                this[Roles.role] = it.toString()
            }
        }
        return this
    }

}