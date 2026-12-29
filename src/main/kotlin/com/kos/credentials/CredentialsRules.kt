package com.kos.credentials

private const val MAX_USER_NAME_LENGTH = 39
private const val MAX_PASSWORD_BYTES = 72
private const val MIN_PASSWORD_LENGTH = 8
private const val MIN_LENGTH_OF_ANY_PASSWORD = 15

private val userNameFormat = Regex("[a-z0-9]+(-[a-z0-9]+)*")

private val commonPasswords: Set<String> by lazy {
    checkNotNull(Credentials::class.java.getResource("/common-passwords.txt")).readText().lines().toSet()
}

fun isValidUserName(userName: String): Boolean =
    userName.length <= MAX_USER_NAME_LENGTH && userNameFormat.matches(userName)

fun isValidPassword(password: String): Boolean =
    password.toByteArray().size <= MAX_PASSWORD_BYTES &&
            (password.length >= MIN_LENGTH_OF_ANY_PASSWORD ||
                    password.length >= MIN_PASSWORD_LENGTH &&
                    password.any { it in '0'..'9' } &&
                    password.any { it in 'a'..'z' })

fun isCommonPassword(password: String): Boolean = password.lowercase() in commonPasswords
