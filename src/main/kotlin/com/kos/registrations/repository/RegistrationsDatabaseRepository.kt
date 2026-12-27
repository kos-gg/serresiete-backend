package com.kos.registrations.repository

import com.kos.common.ioTransaction
import com.kos.registrations.Registration
import com.kos.registrations.RegistrationLink
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.OffsetDateTime

class RegistrationsDatabaseRepository(private val db: Database) : RegistrationsRepository {

    object Registrations : Table("registrations") {
        val id = varchar("id", 36)
        val email = varchar("email", 254)
        val requestedAt = timestampWithTimeZone("requested_at")
        val tokenHash = varchar("token_hash", 64).nullable()
        val linkExpiresAt = timestampWithTimeZone("link_expires_at").nullable()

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

    override suspend fun getAll(): List<Registration> =
        ioTransaction(db) {
            Registrations.selectAll().orderBy(Registrations.requestedAt).map(::resultRowToRegistration)
        }

    override suspend fun getByLink(tokenHash: String, now: OffsetDateTime): Registration? =
        ioTransaction(db) {
            Registrations.selectAll()
                .where { (Registrations.tokenHash eq tokenHash) and (Registrations.linkExpiresAt greater now) }
                .map(::resultRowToRegistration)
                .singleOrNull()
        }

    override suspend fun setLinks(links: Map<String, RegistrationLink>): List<Registration> =
        ioTransaction(db) {
            links.forEach { (registrationId, link) ->
                Registrations.update({ Registrations.id eq registrationId }) {
                    it[tokenHash] = link.tokenHash
                    it[linkExpiresAt] = link.expiresAt
                }
            }
            Registrations.selectAll()
                .where { Registrations.id inList links.keys }
                .orderBy(Registrations.requestedAt)
                .map(::resultRowToRegistration)
        }

    override suspend fun delete(ids: Set<String>) {
        ioTransaction(db) { Registrations.deleteWhere { id inList ids } }
    }

    override suspend fun state(): List<Registration> =
        ioTransaction(db) { Registrations.selectAll().map(::resultRowToRegistration) }

    override suspend fun withState(initialState: List<Registration>): RegistrationsDatabaseRepository {
        ioTransaction(db) {
            Registrations.batchInsert(initialState) {
                this[Registrations.id] = it.id
                this[Registrations.email] = it.email
                this[Registrations.requestedAt] = it.requestedAt
                this[Registrations.tokenHash] = it.link?.tokenHash
                this[Registrations.linkExpiresAt] = it.link?.expiresAt
            }
        }
        return this
    }

    private fun resultRowToRegistration(row: ResultRow): Registration =
        Registration(
            row[Registrations.id],
            row[Registrations.email],
            row[Registrations.requestedAt],
            row[Registrations.tokenHash]?.let { tokenHash ->
                row[Registrations.linkExpiresAt]?.let { RegistrationLink(tokenHash, it) }
            }
        )
}
