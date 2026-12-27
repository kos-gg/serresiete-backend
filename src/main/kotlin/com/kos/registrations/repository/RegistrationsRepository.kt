package com.kos.registrations.repository

import com.kos.common.WithState
import com.kos.registrations.Registration

interface RegistrationsRepository : WithState<List<Registration>, RegistrationsRepository> {
    suspend fun insertIfNew(registration: Registration)
    suspend fun count(): Long
}
