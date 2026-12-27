package com.kos.registrations.repository

import com.kos.common.ioTransaction
import com.kos.registrations.Registration
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll

class RegistrationsDatabaseRepository(private val db: Database) : RegistrationsRepository {

    object Registrations : Table("registrations") {
        val id = varchar("id", 36)
        val email = varchar("email", 254)
        val requestedAt = timestampWithTimeZone("requested_at")

        override val primaryKey = PrimaryKey(id)
    }

    override suspend fun insertIfNew(registration: Registration) {
        ioTransaction(db) {
            Registrations.insertIgnore {
                it[id] = registration.id
                it[email] = registration.email
                it[requestedAt] = registration.requestedAt
            }
        }
    }

    override suspend fun count(): Long = ioTransaction(db) { Registrations.selectAll().count() }

    override suspend fun state(): List<Registration> =
        ioTransaction(db) { Registrations.selectAll().map(::resultRowToRegistration) }

    override suspend fun withState(initialState: List<Registration>): RegistrationsDatabaseRepository {
        ioTransaction(db) {
            Registrations.batchInsert(initialState) {
                this[Registrations.id] = it.id
                this[Registrations.email] = it.email
                this[Registrations.requestedAt] = it.requestedAt
            }
        }
        return this
    }

    private fun resultRowToRegistration(row: ResultRow): Registration =
        Registration(row[Registrations.id], row[Registrations.email], row[Registrations.requestedAt])
}
