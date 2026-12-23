package com.kos.plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.ratelimit.*
import java.net.InetAddress
import kotlin.time.Duration.Companion.minutes

fun Application.configureRateLimit(requestsPerMinute: Int) {
    install(RateLimit) {
        register {
            rateLimiter(limit = requestsPerMinute, refillPeriod = 1.minutes)
            requestKey { call -> networkOf(call.clientIp()) }
        }
    }
}

private fun ApplicationCall.clientIp(): String = request.headers["Fly-Client-IP"] ?: request.origin.remoteAddress

// An IPv6 connection is given a whole /64 network, so its client can change of address at will.
private fun networkOf(ip: String): Any = if (':' in ip) InetAddress.getByName(ip).address.take(8) else ip
