package com.kos.credentials.repository

import com.kos.common.InMemoryRepository
import com.kos.credentials.Credentials

class CredentialsInMemoryRepository : CredentialsRepository, InMemoryRepository {
    private val users = mutableListOf<Credentials>()
    override suspend fun getCredentials(): List<Credentials> {
        return users
    }

    override suspend fun getCredentials(userName: String): Credentials? {
        return users.find { it.userName == userName }
    }

    override suspend fun insertCredentials(userName: String, password: String?, email: String?): Boolean =
        users.none { it.userName == userName || email != null && it.email == email } &&
                users.add(Credentials(userName, password, email))

    override suspend fun getCredentialsByEmail(email: String): Credentials? = users.find { it.email == email }

    override suspend fun editCredentials(userName: String, newPassword: String?) {
        val index = users.map { it.userName }.indexOf(userName)
        users[index] = users[index].copy(password = newPassword)
    }

    override suspend fun deleteCredentials(user: String) {
        users.removeIf { it.userName == user }
    }

    override suspend fun state(): CredentialsRepositoryState {
        return CredentialsRepositoryState(users)
    }

    override suspend fun withState(initialState: CredentialsRepositoryState): CredentialsInMemoryRepository {
        users.addAll(initialState.users)
        return this
    }

    override fun clear() {
        users.clear()
    }
}