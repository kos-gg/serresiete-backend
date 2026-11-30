package com.kos.common

import arrow.core.Either
import com.kos.credentials.Credentials
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.subscriptions.EventSubscription
import io.ktor.server.application.*
import io.ktor.server.auth.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

fun UserPasswordCredential.toCredentials() = Credentials(this.name, this.password)

private val FALLBACK_POLL_INTERVAL = Duration.ofSeconds(10)

fun Application.launchSubscription(subscription: EventSubscription, newEvents: NewEventsSignal) {
    val eventsSaved = newEvents.listen()
    val backgroundJob = launch(Dispatchers.IO) {
        while (isActive) {
            Either.catch { subscription.processPendingEvents() }
                .onLeft { log.error("Error processing subscription: ${it.message}", it) }
            withTimeoutOrNull(FALLBACK_POLL_INTERVAL.toMillis()) { eventsSaved.receive() }
        }
    }

    environment.monitor.subscribe(ApplicationStopped) {
        // Joins so the JVM doesn't exit while an event's outcome is being saved.
        runBlocking {
            withTimeoutOrNull(Duration.ofSeconds(2).toMillis()) {
                backgroundJob.cancelAndJoin()
                subscription.release()
            }
        }
    }
}