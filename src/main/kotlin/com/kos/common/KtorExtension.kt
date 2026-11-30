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

fun Application.launchSubscription(subscription: EventSubscription, newEvents: NewEventsSignal) {
    val wakeUps = newEvents.listen()
    val backgroundJob = launch(Dispatchers.IO) {
        while (isActive) {
            Either.catch { subscription.processPendingEvents() }
                .onLeft { log.error("Error processing subscription: ${it.message}", it) }
            // Woken up as soon as any instance saves an event; the poll covers the listener being down.
            withTimeoutOrNull(Duration.ofSeconds(10).toMillis()) { wakeUps.receive() }
        }
    }

    environment.monitor.subscribe(ApplicationStopped) {
        // Waits for the event being persisted, so the JVM does not exit halfway through it,
        // then lets another instance take the subscription over right away.
        runBlocking {
            withTimeoutOrNull(Duration.ofSeconds(2).toMillis()) {
                backgroundJob.cancelAndJoin()
                subscription.release()
            }
        }
    }
}