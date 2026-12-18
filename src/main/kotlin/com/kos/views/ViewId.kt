package com.kos.views

import java.security.SecureRandom

const val VIEW_ID_LENGTH = 8

private val viewIdAlphabet = ('a'..'z') + ('A'..'Z') + ('0'..'9')

private val secureRandom = SecureRandom()

fun newViewId(): String =
    (1..VIEW_ID_LENGTH).map { viewIdAlphabet[secureRandom.nextInt(viewIdAlphabet.size)] }.joinToString("")
