package com.kos.leases

import com.kos.common.InMemoryRepository
import java.time.Duration
import java.time.Instant

class LeasesInMemoryRepository : LeasesRepository, InMemoryRepository {
    private val leases = mutableMapOf<String, Pair<String, Instant>>()

    override suspend fun tryAcquireOrRenew(name: String, holder: String, ttl: Duration): Boolean = synchronized(leases) {
        val now = Instant.now()
        val current = leases[name]
        if (current != null && current.first != holder && !current.second.isBefore(now)) return false
        leases[name] = holder to now.plus(ttl)
        true
    }

    override suspend fun release(name: String, holder: String) {
        synchronized(leases) { if (leases[name]?.first == holder) leases.remove(name) }
    }

    override fun clear() = leases.clear()
}
