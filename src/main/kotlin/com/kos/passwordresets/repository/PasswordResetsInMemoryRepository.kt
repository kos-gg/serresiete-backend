package com.kos.passwordresets.repository

import com.kos.common.InMemoryRepository
import com.kos.passwordresets.PasswordReset
import com.kos.passwordresets.PasswordResetLink
import java.time.OffsetDateTime

class PasswordResetsInMemoryRepository : PasswordResetsRepository, InMemoryRepository {
    private val resets = mutableListOf<PasswordReset>()

    override suspend fun insertOrRenew(reset: PasswordReset, ifRequestedBefore: OffsetDateTime): Boolean {
        val previous = resets.find { it.userName == reset.userName }
        return when {
            previous == null -> resets.add(reset)
            previous.requestedAt < ifRequestedBefore -> resets.remove(previous) && resets.add(reset.copy(link = previous.link))
            else -> false
        }
    }

    override suspend fun get(id: String): PasswordReset? = resets.find { it.id == id }

    override suspend fun getByLink(tokenHash: String, now: OffsetDateTime): PasswordReset? =
        resets.find { it.link?.tokenHash == tokenHash && it.link.expiresAt > now }

    override suspend fun setLink(id: String, link: PasswordResetLink) {
        resets.replaceAll { if (it.id == id) it.copy(link = link) else it }
    }

    override suspend fun deleteFromUser(userName: String) {
        resets.removeAll { it.userName == userName }
    }

    override suspend fun state(): List<PasswordReset> = resets.toList()

    override suspend fun withState(initialState: List<PasswordReset>): PasswordResetsInMemoryRepository {
        resets.addAll(initialState)
        return this
    }

    override fun clear() {
        resets.clear()
    }
}
