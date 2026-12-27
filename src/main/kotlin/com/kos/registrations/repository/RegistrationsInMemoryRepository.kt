package com.kos.registrations.repository

import com.kos.common.InMemoryRepository
import com.kos.registrations.Registration

class RegistrationsInMemoryRepository : RegistrationsRepository, InMemoryRepository {
    private val registrations = mutableListOf<Registration>()

    override suspend fun insertIfNew(registration: Registration) {
        if (registrations.none { it.email == registration.email }) registrations.add(registration)
    }

    override suspend fun count(): Long = registrations.size.toLong()

    override suspend fun state(): List<Registration> = registrations.toList()

    override suspend fun withState(initialState: List<Registration>): RegistrationsInMemoryRepository {
        registrations.addAll(initialState)
        return this
    }

    override fun clear() {
        registrations.clear()
    }
}
