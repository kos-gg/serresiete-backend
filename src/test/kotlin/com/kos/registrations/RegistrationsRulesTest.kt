package com.kos.registrations

import kotlin.test.Test
import kotlin.test.assertEquals

class RegistrationsRulesTest {

    @Test
    fun `an email is a single address without anything that a mail client would split or interpret`() {
        val longestLocalPart = "a".repeat(254 - "@kos.gg".length)
        val emails = mapOf(
            "sanxei@kos.gg" to true,
            "san.xei+ladders@mail.kos.gg" to true,
            "$longestLocalPart@kos.gg" to true,
            "a$longestLocalPart@kos.gg" to false,
            "" to false,
            "sanxei" to false,
            "sanxei@" to false,
            "@kos.gg" to false,
            "sanxei@kos" to false,
            "sanxei@kos." to false,
            "sanxei@@kos.gg" to false,
            "sanxei@kos.gg,eric@kos.gg" to false,
            "eric,sanxei@kos.gg" to false,
            "eric;sanxei@kos.gg" to false,
            "san xei@kos.gg" to false,
            "sanxei@kos.gg\nbcc:eric" to false,
            "<sanxei@kos.gg>" to false
        )

        assertEquals(emails, emails.mapValues { (email, _) -> isValidEmail(email) })
    }
}
