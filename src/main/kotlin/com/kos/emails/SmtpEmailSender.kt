package com.kos.emails

import arrow.core.Either
import arrow.core.raise.catch
import arrow.core.raise.either
import jakarta.mail.Message
import jakarta.mail.SendFailedException
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.AddressException
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SmtpEmailSender(private val session: Session, private val from: String) : EmailSender {

    override suspend fun send(email: Email): Either<RecipientRejected, Unit> = either {
        val recipient = catch<AddressException, InternetAddress>({ InternetAddress(email.to) }) { raise(RecipientRejected) }
        val sender = InternetAddress(from, SENDER_NAME, CHARSET)
        val message = MimeMessage(session).apply {
            setFrom(sender)
            setRecipient(Message.RecipientType.TO, recipient)
            setSubject(email.subject, CHARSET)
            setText(email.body, CHARSET)
        }
        withContext(Dispatchers.IO) {
            catch<SendFailedException, Unit>({ Transport.send(message) }) {
                if (it.invalidAddresses.isNullOrEmpty()) throw it else raise(RecipientRejected)
            }
        }
    }

    private companion object {
        const val SENDER_NAME = "Alcaland"
        const val CHARSET = "UTF-8"
    }
}
