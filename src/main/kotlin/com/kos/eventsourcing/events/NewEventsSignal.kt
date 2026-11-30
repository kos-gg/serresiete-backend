package com.kos.eventsourcing.events

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.concurrent.CopyOnWriteArrayList

// Wakes this instance's subscriptions up when it saves an event, instead of waiting for their next poll.
// Events saved by other instances are still only noticed by polling.
class NewEventsSignal {
    private val listeners = CopyOnWriteArrayList<Channel<Unit>>()

    fun listen(): ReceiveChannel<Unit> = Channel<Unit>(Channel.CONFLATED).also { listeners += it }

    fun signal() = listeners.forEach { it.trySend(Unit) }
}
