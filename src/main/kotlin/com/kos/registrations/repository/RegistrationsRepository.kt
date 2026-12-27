package com.kos.registrations.repository

import com.kos.common.WithState
import com.kos.registrations.Registration
import com.kos.registrations.RegistrationLink
import java.time.OffsetDateTime

interface RegistrationsRepository : WithState<List<Registration>, RegistrationsRepository> {
    suspend fun insertIfNew(registration: Registration)
    suspend fun count(): Long
    suspend fun getAll(): List<Registration>
    suspend fun getByLink(tokenHash: String, now: OffsetDateTime): Registration?
    suspend fun setLinks(links: Map<String, RegistrationLink>): List<Registration>
    suspend fun delete(ids: Set<String>)
}
