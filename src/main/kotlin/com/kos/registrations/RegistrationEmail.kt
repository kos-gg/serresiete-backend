package com.kos.registrations

import com.kos.emails.Email

fun registrationEmail(to: String, link: String): Email = Email(
    to = to,
    subject = "Alcaland Ranks - Create an account",
    body = """
        |Hi,
        |
        |Your Alcaland account has been approved. Choose your username and password here:
        |
        |$link
        |
        |The link expires in 7 days and can only be used once.
        |If you didn't request an account, please ignore this email.
    """.trimMargin()
)
