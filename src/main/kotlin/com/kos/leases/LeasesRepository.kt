package com.kos.leases

import java.time.Duration

// A lease gives one holder exclusive use of something (a subscription, a scheduled task) until it expires.
interface LeasesRepository {
    // Acquires the lease, or renews it when the holder already has it. False while someone else holds it unexpired.
    suspend fun tryAcquire(name: String, holder: String, ttl: Duration): Boolean

    // Releases the lease if the holder still has it.
    suspend fun release(name: String, holder: String)
}

class Lease(private val repository: LeasesRepository, val name: String, private val holder: String, private val ttl: Duration) {
    suspend fun acquire(): Boolean = repository.tryAcquire(name, holder, ttl)
    suspend fun release() = repository.release(name, holder)
}
