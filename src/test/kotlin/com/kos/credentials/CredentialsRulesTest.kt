package com.kos.credentials

import kotlin.test.Test
import kotlin.test.assertEquals

class CredentialsRulesTest {

    @Test
    fun `a password needs 8 characters with a number and a lowercase letter, or 15 of any kind`() {
        val passwords = mapOf(
            "abcdef12" to true,
            "ABCDEFGHIJKLMNO" to true,
            "una frase con ñ" to true,
            "abcde12" to false,
            "abcdefgh" to false,
            "12345678" to false,
            "ABCDEF12" to false,
            "ABCDEFGHIJKLMN" to false,
            "" to false
        )

        assertEquals(passwords, passwords.mapValues { (password, _) -> isValidPassword(password) })
    }

    @Test
    fun `a password can't take more than the 72 bytes bcrypt reads`() {
        assertEquals(true, isValidPassword("a".repeat(72)))
        assertEquals(false, isValidPassword("a".repeat(73)))
        assertEquals(false, isValidPassword("ñ".repeat(37)))
    }
}
