package com.kos.passwords

import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

data class PasswordResetLink(val tokenHash: String, val expiresAt: OffsetDateTime)

data class PasswordReset(
    val id: String,
    val userName: String,
    val requestedAt: OffsetDateTime,
    val link: PasswordResetLink? = null
)

@Serializable
data class PasswordResetRequest(val email: String)

fun PasswordResetRequest.normalized(): PasswordResetRequest = copy(email = email.trim().lowercase())

@Serializable
data class PasswordResetCompletionRequest(val token: String, val password: String)

@Serializable
data class PasswordChangeRequest(val currentPassword: String, val newPassword: String)
