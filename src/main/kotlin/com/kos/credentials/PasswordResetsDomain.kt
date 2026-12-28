package com.kos.credentials

import java.time.OffsetDateTime

data class PasswordResetLink(val tokenHash: String, val expiresAt: OffsetDateTime)

data class PasswordReset(
    val id: String,
    val userName: String,
    val requestedAt: OffsetDateTime,
    val link: PasswordResetLink? = null
)
