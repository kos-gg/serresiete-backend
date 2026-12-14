package com.kos.views

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*

private const val TOKEN_BYTES = 32

private val secureRandom = SecureRandom()

fun newInvitationToken(): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(TOKEN_BYTES).also(secureRandom::nextBytes))

fun hashInvitationToken(token: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))
