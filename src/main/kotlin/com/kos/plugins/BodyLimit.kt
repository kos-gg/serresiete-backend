package com.kos.plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.bodylimit.*

const val MAX_BODY_BYTES = 1024L * 1024

fun Application.configureBodyLimit() {
    install(RequestBodyLimit) { bodyLimit { MAX_BODY_BYTES } }
}
