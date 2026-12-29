package com.kos.emails

import jakarta.mail.Authenticator
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import java.util.Properties

private const val TIMEOUT_MILLIS = "20000"

fun gmailSession(user: String, appPassword: String): Session = Session.getInstance(
    Properties().apply {
        putAll(
            mapOf(
                "mail.transport.protocol" to "smtp",
                "mail.smtp.host" to "smtp.gmail.com",
                "mail.smtp.port" to "587",
                "mail.smtp.auth" to "true",
                "mail.smtp.starttls.enable" to "true",
                "mail.smtp.starttls.required" to "true",
                "mail.smtp.ssl.checkserveridentity" to "true",
                "mail.smtp.connectiontimeout" to TIMEOUT_MILLIS,
                "mail.smtp.timeout" to TIMEOUT_MILLIS,
                "mail.smtp.writetimeout" to TIMEOUT_MILLIS
            )
        )
    },
    object : Authenticator() {
        override fun getPasswordAuthentication() = PasswordAuthentication(user, appPassword)
    }
)
