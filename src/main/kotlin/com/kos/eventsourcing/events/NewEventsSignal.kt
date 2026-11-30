package com.kos.eventsourcing.events

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.concurrent.CopyOnWriteArrayList

class NewEventsSignal {
    private val listeners = CopyOnWriteArrayList<Channel<Unit>>()

    fun listen(): ReceiveChannel<Unit> = Channel<Unit>(Channel.CONFLATED).also { listeners += it }

    fun signal() = listeners.forEach { it.trySend(Unit) }
}
