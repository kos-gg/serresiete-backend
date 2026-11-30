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

class NewEventsListener(
    private val openUnpooledConnection: () -> Connection,
    private val newEvents: NewEventsSignal
) : WithLogger("newEventsListener") {

    suspend fun listen(): Unit = withContext(Dispatchers.IO) {
        while (isActive) {
            try {
                openUnpooledConnection().use { connection ->
                    connection.createStatement().use { statement ->
                        statement.execute("LISTEN $CHANNEL")
                        logger.info("Listening for new events")
                        catchUpOnEventsSavedWhileNotListening()
                        val pgConnection = connection.unwrap(PGConnection::class.java)
                        while (isActive) {
                            // Not a blocking getNotifications(timeout): Supavisor's periodic ParameterStatus messages
                            // break it, while a query handles them.
                            statement.execute("select 1")
                            if (!pgConnection.notifications.isNullOrEmpty()) newEvents.signal()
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

    private fun catchUpOnEventsSavedWhileNotListening() = newEvents.signal()

    companion object {
        const val CHANNEL = "new_events"
        private val CHECK_EVERY = Duration.ofSeconds(1)
        private val RETRY = Duration.ofSeconds(5)
    }
}
