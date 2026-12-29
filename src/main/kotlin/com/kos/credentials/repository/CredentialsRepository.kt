package com.kos.credentials.repository

import com.kos.common.WithState
import com.kos.credentials.Credentials

interface CredentialsRepository : WithState<CredentialsRepositoryState, CredentialsRepository> {
    suspend fun getCredentials(): List<Credentials>
    suspend fun getCredentials(userName: String): Credentials?
    suspend fun insertCredentials(userName: String, password: String?, email: String? = null): Boolean
    suspend fun getCredentialsByEmail(email: String): Credentials?
    suspend fun editCredentials(userName: String, newPassword: String?)
    suspend fun deleteCredentials(user: String)
}

data class CredentialsRepositoryState(
    val users: List<Credentials>
)