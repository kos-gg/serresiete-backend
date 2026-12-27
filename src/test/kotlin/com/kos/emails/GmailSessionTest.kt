package com.kos.emails

import kotlin.test.Test
import kotlin.test.assertEquals

class GmailSessionTest {

    @Test
    fun `the password never travels without encryption`() {
        val session = gmailSession("group@gmail.com", "app-password")

        assertEquals("true", session.getProperty("mail.smtp.starttls.required"))
        assertEquals("true", session.getProperty("mail.smtp.ssl.checkserveridentity"))
    }
}
