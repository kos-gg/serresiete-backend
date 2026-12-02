package com.kos.clients.config

import io.github.resilience4j.kotlin.ratelimiter.RateLimiterConfig
import io.github.resilience4j.kotlin.ratelimiter.executeSuspendFunction
import io.github.resilience4j.ratelimiter.RateLimiter
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.api.*
import org.slf4j.LoggerFactory
import java.time.Duration

private val logger = LoggerFactory.getLogger("wowheadClient")

fun HttpClientConfig<*>.wowheadHttpClientConfig(retryConfig: RetryConfig) {
    val rateLimiter = RateLimiter.of(
        "wowheadRateLimiter",
        RateLimiterConfig {
            this.limitForPeriod(5)
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ofSeconds(30))
                .build()
        }
    )

    val WowheadRateLimitPlugin = createClientPlugin("WowheadRateLimit") {
        on(Send) { request -> rateLimiter.executeSuspendFunction { proceed(request) } }
    }

    install(HttpRequestRetry) { defaultRetry(retryConfig, logger) { it } }
    install(WowheadRateLimitPlugin)
    install(HttpTimeout) { requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS }
}
