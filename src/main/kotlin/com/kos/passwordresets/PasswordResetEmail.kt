package com.kos.passwordresets

import com.kos.emails.Email

fun passwordResetEmail(to: String, userName: String, link: String): Email = Email(
    to = to,
    subject = "Alcaland Ranks - Reset your password",
    body = """
        |Hi $userName,
        |
        |Choose a new password for your Alcaland account here:
        |
        |$link
        |
        |The link expires in 1 hour and can only be used once.
        |If you didn't ask for it, please ignore this email: your password hasn't changed.
    """.trimMargin()
)
