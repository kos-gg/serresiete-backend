package com.kos.leases

import java.time.Duration

interface LeasesRepository {
    suspend fun tryAcquireOrRenew(name: String, holder: String, ttl: Duration): Boolean
    suspend fun release(name: String, holder: String)
}

class Lease(private val repository: LeasesRepository, val name: String, private val holder: String, private val ttl: Duration) {
    suspend fun acquireOrRenew(): Boolean = repository.tryAcquireOrRenew(name, holder, ttl)
    suspend fun release() = repository.release(name, holder)
}
