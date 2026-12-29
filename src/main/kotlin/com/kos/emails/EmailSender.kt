package com.kos.emails

import arrow.core.Either

data class Email(val to: String, val subject: String, val body: String)

data object RecipientRejected

interface EmailSender {
    suspend fun send(email: Email): Either<RecipientRejected, Unit>
}
