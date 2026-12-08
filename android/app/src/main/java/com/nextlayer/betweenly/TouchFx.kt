package com.nextlayer.betweenly

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Lets the Touch screen show a partner's heartbeat as a pulse while it is open. Nothing is stored:
 * the rhythm (up to 40 numbers) is handed to whoever is collecting right now, and dropped if the
 * Touch screen is closed.
 *
 * DATA-FLOW: none. In-memory only, never sent anywhere. Call [push] from Touch.onIncoming.
 */
object TouchFx {
    private val flow = MutableSharedFlow<List<Long>>(extraBufferCapacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Gaps and presses in milliseconds, in the order they were sent. */
    val incoming: SharedFlow<List<Long>> = flow

    /** Until when my partner's live kiss is on (epoch ms). 0 or in the past means not kissing. */
    val kissUntil = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /** Where my partner's kiss is on their screen, as 0..1 of the touch area. Null when not kissing. */
    data class KissPos(val x: Float, val y: Float)

    val kissPos = kotlinx.coroutines.flow.MutableStateFlow<KissPos?>(null)

    fun push(timings: List<Long>) {
        flow.tryEmit(timings)
    }
}
