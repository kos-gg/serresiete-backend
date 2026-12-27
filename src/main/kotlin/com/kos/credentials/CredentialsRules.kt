package com.kos.credentials

private const val MAX_PASSWORD_BYTES = 72
private const val MIN_PASSWORD_LENGTH = 8
private const val MIN_LENGTH_OF_ANY_PASSWORD = 15

fun isValidPassword(password: String): Boolean =
    password.toByteArray().size <= MAX_PASSWORD_BYTES &&
            (password.length >= MIN_LENGTH_OF_ANY_PASSWORD ||
                    password.length >= MIN_PASSWORD_LENGTH &&
                    password.any { it in '0'..'9' } &&
                    password.any { it in 'a'..'z' })
