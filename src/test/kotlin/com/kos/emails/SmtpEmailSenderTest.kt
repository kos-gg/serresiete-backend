package com.kos.emails

import arrow.core.Either
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.assertThrows
import java.net.ServerSocket
import java.util.Properties
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

class SmtpEmailSenderTest {
    private val mailServer = GreenMail(ServerSetup(0, "localhost", ServerSetup.PROTOCOL_SMTP))
    private val email = Email("sanxei@kos.gg", "Tu cuenta está lista", "Contraseña y más:\nhttps://kos.gg/#token=a_b-c")

    @BeforeEach
    fun start() = mailServer.start()

    @AfterEach
    fun stop() = mailServer.stop()

    private fun sender(port: Int = mailServer.smtp.port) = SmtpEmailSender(
        Session.getInstance(
            Properties().apply {
                putAll(mapOf("mail.smtp.host" to "localhost", "mail.smtp.port" to "$port", "mail.smtp.timeout" to "5000"))
            }
        ),
        "group@kos.gg"
    )

    @Test
    fun `an email arrives with its sender, recipient, subject and text`() {
        runBlocking {
            assertEquals(Either.Right(Unit), sender().send(email))

            val received: MimeMessage = mailServer.receivedMessages.single()
            assertEquals(listOf("Alcaland <group@kos.gg>"), received.from.map { it.toString() })
            assertEquals(listOf(email.to), received.allRecipients.map { it.toString() })
            assertEquals(email.subject, received.subject)
            assertEquals(email.body, received.content.toString().trim().replace("\r\n", "\n"))
        }
    }

    @Test
    fun `an address that can't be used is rejected without failing`() {
        runBlocking {
            assertEquals(Either.Left(RecipientRejected), sender().send(email.copy(to = "san..xei@")))
            assertEquals(0, mailServer.receivedMessages.size)
        }
    }

    @Test
    fun `a recipient the server refuses is rejected without failing`() {
        runBlocking {
            withServerAnswering(recipient = "550 5.1.1 No such user") {
                assertEquals(Either.Left(RecipientRejected), sender(it).send(email))
            }
        }
    }

    @Test
    fun `a temporary refusal of the server fails, so it can be retried`() {
        runBlocking {
            withServerAnswering(recipient = "451 4.3.0 Try again later") {
                assertThrows<MessagingException> { sender(it).send(email) }
            }
        }
    }

    @Test
    fun `an unreachable server fails, so it can be retried`() {
        runBlocking {
            val port = mailServer.smtp.port
            mailServer.stop()

            assertThrows<MessagingException> { sender(port).send(email) }
        }
    }

    private suspend fun withServerAnswering(recipient: String, test: suspend (Int) -> Unit) {
        ServerSocket(0).use { server ->
            thread(isDaemon = true) {
                server.accept().use { socket ->
                    val output = socket.getOutputStream()
                    fun answer(line: String) = output.run { write("$line\r\n".toByteArray()); flush() }
                    answer("220 ready")
                    socket.getInputStream().bufferedReader().lineSequence().forEach {
                        answer(if (it.startsWith("RCPT")) recipient else "250 ok")
                    }
                }
            }
            test(server.localPort)
        }
    }
}
