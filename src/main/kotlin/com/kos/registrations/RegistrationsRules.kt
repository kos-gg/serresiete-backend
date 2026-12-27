package com.kos.registrations

private const val MAX_EMAIL_LENGTH = 254

private val emailFormat = Regex("[a-z0-9.!#\$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\\.[a-z0-9-]+)+")

fun isValidEmail(email: String): Boolean = email.length <= MAX_EMAIL_LENGTH && emailFormat.matches(email)
