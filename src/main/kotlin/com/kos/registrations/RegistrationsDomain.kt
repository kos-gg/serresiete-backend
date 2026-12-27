package com.kos.registrations

import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

data class Registration(val id: String, val email: String, val requestedAt: OffsetDateTime)

@Serializable
data class RegistrationRequest(val email: String)

fun RegistrationRequest.normalized(): RegistrationRequest = copy(email = email.trim().lowercase())
