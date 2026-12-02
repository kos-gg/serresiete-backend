package com.kos.activities.repository

import com.kos.activities.Activity
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import com.kos.common.ioTransaction

class ActivitiesDatabaseRepository(private val db: Database) : ActivitiesRepository {

    object Activities : Table("activities") {
        val activity = varchar("activity", 256)

        override val primaryKey = PrimaryKey(activity)
    }

    private fun resultRowToActivity(row: ResultRow): Activity = row[Activities.activity]

    override suspend fun getActivities(): Set<Activity> {
        return ioTransaction(db) {
            Activities.selectAll().map { resultRowToActivity(it) }.toSet()
        }
    }

    override suspend fun state(): Set<Activity> {
        return getActivities()
    }

    override suspend fun withState(initialState: Set<Activity>): ActivitiesRepository {
        ioTransaction(db) {
            Activities.batchInsert(initialState) {
                this[Activities.activity] = it
            }
        }
        return this
    }

}