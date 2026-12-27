package com.kos.emails

import arrow.core.Either

class InMemoryEmailSender(private val answer: () -> Either<RecipientRejected, Unit> = { Either.Right(Unit) }) :
    EmailSender {
    private val emails = mutableListOf<Email>()

    val sent: List<Email> get() = emails.toList()

    override suspend fun send(email: Email): Either<RecipientRejected, Unit> =
        answer().onRight { emails.add(email) }
}
