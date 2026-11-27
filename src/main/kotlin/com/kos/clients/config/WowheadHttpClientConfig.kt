package com.kos.clients.config

import io.ktor.client.*
import io.ktor.client.plugins.*
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("wowheadClient")

fun HttpClientConfig<*>.wowheadHttpClientConfig(retryConfig: RetryConfig) {
    install(HttpRequestRetry) { defaultRetry(retryConfig, logger) { it } }
    install(HttpTimeout) { requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS }
}
