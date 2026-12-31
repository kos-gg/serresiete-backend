package com.kos.plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.ratelimit.*
import java.net.InetAddress
import kotlin.time.Duration.Companion.minutes

val logins = RateLimitName("logins")
val externalLookups = RateLimitName("external-lookups")
val entitySearches = RateLimitName("entity-searches")
val syncTriggers = RateLimitName("sync-triggers")
val viewData = RateLimitName("view-data")
val registrations = RateLimitName("registrations")
val passwordResets = RateLimitName("password-resets")

fun Application.configureRateLimit(
    requestsPerMinute: Int,
    loginsPerMinute: Int,
    externalLookupsPerMinute: Int,
    syncTriggersPerMinute: Int,
    viewDataPerMinute: Int,
    registrationsPerMinute: Int,
    passwordResetsPerMinute: Int,
    entitySearchesPerMinute: Int
) {
    install(RateLimit) {
        register { perMinuteAndIp(requestsPerMinute) }
        register(logins) { perMinuteAndIp(loginsPerMinute) }
        register(externalLookups) { perMinuteAndIp(externalLookupsPerMinute) }
        register(syncTriggers) { perMinuteAndIp(syncTriggersPerMinute) }
        register(viewData) { perMinuteAndIp(viewDataPerMinute) }
        register(registrations) { perMinuteAndIp(registrationsPerMinute) }
        register(passwordResets) { perMinuteAndIp(passwordResetsPerMinute) }
        register(entitySearches) { perMinuteAndIp(entitySearchesPerMinute) }
    }
}

private fun RateLimitProviderConfig.perMinuteAndIp(limit: Int) {
    rateLimiter(limit = limit, refillPeriod = 1.minutes)
    requestKey { call -> networkOf(call.clientIp()) }
}

fun ApplicationCall.clientIp(): String = request.headers["Fly-Client-IP"] ?: request.origin.remoteAddress

private fun networkOf(ip: String): Any = if (':' in ip) InetAddress.getByName(ip).address.take(8) else ip
