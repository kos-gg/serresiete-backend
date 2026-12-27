package com.kos.registrations

import com.kos.common.OffsetDateTimeSerializer
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

data class RegistrationLink(val tokenHash: String, val expiresAt: OffsetDateTime)

data class Registration(
    val id: String,
    val email: String,
    val requestedAt: OffsetDateTime,
    val link: RegistrationLink? = null
)

@Serializable
data class RegistrationRequest(val email: String)

fun RegistrationRequest.normalized(): RegistrationRequest = copy(email = email.trim().lowercase())

@Serializable
data class RegistrationCompletionRequest(val token: String, val userName: String, val password: String)

fun RegistrationCompletionRequest.normalized(): RegistrationCompletionRequest = copy(userName = userName.lowercase())

@Serializable
data class RegistrationsReviewRequest(val ids: Set<String>)

@Serializable
data class RegistrationResponse(
    val id: String,
    val email: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val requestedAt: OffsetDateTime,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val linkExpiresAt: OffsetDateTime?
)

fun Registration.toResponse(): RegistrationResponse = RegistrationResponse(id, email, requestedAt, link?.expiresAt)

@Serializable
data class RegistrationApprovalResponse(
    val id: String,
    val email: String,
    val token: String,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val expiresAt: OffsetDateTime
)
