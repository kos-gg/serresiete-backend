package com.kos.plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.ratelimit.*
import kotlin.time.Duration.Companion.minutes

fun Application.configureRateLimit(requestsPerMinute: Int) {
    install(RateLimit) {
        register {
            rateLimiter(limit = requestsPerMinute, refillPeriod = 1.minutes)
            requestKey { call -> call.clientIp() }
        }
    }
}

private fun ApplicationCall.clientIp(): String = request.headers["Fly-Client-IP"] ?: request.origin.remoteAddress
