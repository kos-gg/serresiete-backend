package com.kos.credentials

import kotlin.test.Test
import kotlin.test.assertEquals

class CredentialsRulesTest {

    @Test
    fun `a user name has lowercase letters, numbers and single hyphens between them`() {
        val userNames = mapOf(
            "sanxei" to true,
            "sanxei95" to true,
            "san-xei-95" to true,
            "a" to true,
            "a".repeat(39) to true,
            "a".repeat(40) to false,
            "" to false,
            "Sanxei" to false,
            "-sanxei" to false,
            "sanxei-" to false,
            "san--xei" to false,
            "san_xei" to false,
            "san xei" to false,
            "san:xei" to false,
            "san/xei" to false,
            "señor" to false
        )

        assertEquals(userNames, userNames.mapValues { (userName, _) -> isValidUserName(userName) })
    }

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

    @Test
    fun `the passwords most people use are common, however they are capitalized`() {
        val passwords = mapOf(
            "password1" to true,
            "PassWord1" to true,
            "qwerty123" to true,
            "sanxei-password1" to false
        )

        assertEquals(passwords, passwords.mapValues { (password, _) -> isCommonPassword(password) })
    }
}
