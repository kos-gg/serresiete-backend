package com.kos.eventsourcing.events

import com.kos.common.WithLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.postgresql.PGConnection
import java.sql.Connection
import java.sql.SQLException
import java.time.Duration

// Wakes this instance's subscriptions up when any instance saves an event, through Postgres LISTEN/NOTIFY.
// While it can't listen, the subscriptions still notice new events by polling.
class NewEventsListener(
    // A connection of its own: LISTEN needs one kept open, outside the pool.
    private val connect: () -> Connection,
    private val newEvents: NewEventsSignal
) : WithLogger("newEventsListener") {

    suspend fun listen(): Unit = withContext(Dispatchers.IO) {
        while (isActive) {
            try {
                connect().use { connection ->
                    connection.createStatement().use { statement ->
                        statement.execute("LISTEN $CHANNEL")
                        logger.info("Listening for new events")
                        // Events saved while it wasn't listening.
                        newEvents.signal()
                        val notifications = connection.unwrap(PGConnection::class.java)
                        while (isActive) {
                            // A query instead of blocking on getNotifications(timeout): the pooler sends status
                            // messages that the driver only accepts while running one, and they'd break the connection.
                            statement.execute("select 1")
                            if (!notifications.notifications.isNullOrEmpty()) newEvents.signal()
                            delay(CHECK_EVERY.toMillis())
                        }
                    }
                }
            } catch (e: SQLException) {
                logger.warn("Can't listen for new events, retrying in {}s: {}", RETRY.seconds, e.message)
                delay(RETRY.toMillis())
            }
        }
    }

    companion object {
        // Notified by EventStoreDatabase when an event is saved.
        const val CHANNEL = "new_events"
        private val CHECK_EVERY = Duration.ofSeconds(1)
        private val RETRY = Duration.ofSeconds(5)
    }
}
