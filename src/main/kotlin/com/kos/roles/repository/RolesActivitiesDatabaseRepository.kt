package com.kos.roles.repository

import com.kos.activities.Activity
import com.kos.roles.Role
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.core.eq
import com.kos.common.ioTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

class RolesActivitiesDatabaseRepository(private val db: Database) : RolesActivitiesRepository {

    object RoleActivities : Table("roles_activities") {
        val role = (varchar("role", 48))
        val activity = varchar("activity", 128)

        override val primaryKey = PrimaryKey(role, activity)
    }

    override suspend fun state(): Map<Role, Set<Activity>> {
        return ioTransaction(db) {
            RoleActivities.selectAll().groupBy(
                keySelector = { Role.fromString(it[RoleActivities.role]) },
                valueTransform = { it[RoleActivities.activity] }
            ).mapValues { (_, activities) ->
                activities.toSet()
            }
        }
    }

    override suspend fun withState(initialState: Map<Role, Set<Activity>>): RolesActivitiesRepository {
        ioTransaction(db) {
            RoleActivities.batchInsert(initialState.flatMap { (role, activities) ->
                activities.map {
                    Pair(role, it)
                }
            }) {
                this[RoleActivities.role] = it.first.toString()
                this[RoleActivities.activity] = it.second
            }
        }
        return this
    }

    override suspend fun getActivitiesFromRole(role: Role): Set<Activity> {
        return transaction {
            RoleActivities.selectAll().where { RoleActivities.role eq role.toString() }.map {
                it[RoleActivities.activity]
            }.toSet()
        }
    }

    override suspend fun updateActivitiesFromRole(role: Role, activities: Set<Activity>) {
        ioTransaction(db) {
            RoleActivities.deleteWhere { RoleActivities.role.eq(role.toString()) }
            RoleActivities.batchInsert(activities) {
                this[RoleActivities.role] = role.toString()
                this[RoleActivities.activity] = it
            }
        }
    }
}