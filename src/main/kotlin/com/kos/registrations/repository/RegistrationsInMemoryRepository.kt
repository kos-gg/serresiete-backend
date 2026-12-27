package com.kos.registrations.repository

import com.kos.common.InMemoryRepository
import com.kos.registrations.Registration
import com.kos.registrations.RegistrationLink
import java.time.OffsetDateTime

class RegistrationsInMemoryRepository : RegistrationsRepository, InMemoryRepository {
    private val registrations = mutableListOf<Registration>()

    override suspend fun insertIfNew(registration: Registration) {
        if (registrations.none { it.email == registration.email }) registrations.add(registration)
    }

    override suspend fun count(): Long = registrations.size.toLong()

    override suspend fun getAll(): List<Registration> = registrations.sortedBy { it.requestedAt }

    override suspend fun getByLink(tokenHash: String, now: OffsetDateTime): Registration? =
        registrations.find { it.link?.tokenHash == tokenHash && it.link.expiresAt > now }

    override suspend fun setLinks(links: Map<String, RegistrationLink>): List<Registration> {
        registrations.replaceAll { registration -> links[registration.id]?.let { registration.copy(link = it) } ?: registration }
        return registrations.filter { it.id in links }
    }

    override suspend fun delete(ids: Set<String>) {
        registrations.removeAll { it.id in ids }
    }

    override suspend fun state(): List<Registration> = registrations.toList()

    override suspend fun withState(initialState: List<Registration>): RegistrationsInMemoryRepository {
        registrations.addAll(initialState)
        return this
    }

    override fun clear() {
        registrations.clear()
    }
}
