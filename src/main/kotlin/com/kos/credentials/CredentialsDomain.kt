package com.kos.credentials

import com.kos.roles.Role
import kotlinx.serialization.Serializable

@Serializable
data class Credentials(val userName: String, val password: String?, val email: String? = null)

@Serializable
data class CredentialsWithRoles(val userName: String, val roles: List<Role>)

@Serializable
data class CredentialDetails(val userName: String, val roles: List<Role>, val email: String?)

@Serializable
data class CreateCredentialRequest(val userName: String, val password: String? = null, val roles: Set<Role>)

@Serializable
data class EditCredentialRequest(val password: String? = null, val roles: Set<Role>)

@Serializable
data class PatchCredentialRequest(val password: String? = null, val roles: Set<Role>? = null)

@Serializable
data class PasswordChangeRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class CredentialToken(val token: String)

fun CreateCredentialRequest.normalized(): CreateCredentialRequest = copy(userName = userName.lowercase())
