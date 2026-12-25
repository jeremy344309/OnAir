package com.israeliradio.app.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import java.io.InterruptedIOException

/** The requests of one piece of work, so that all of them really end when nobody wants the result any more. */
class Calls {
    private val open = ArrayList<Call>()
    @Volatile var stopped = false
        private set
    /** The answer led to a website that is left alone just now: this is no failure. */
    @Volatile var held = false

    @Synchronized fun add(c: Call): Call { if (stopped) c.cancel() else open += c; return c }
    @Synchronized fun stop() { stopped = true; open.forEach { it.cancel() }; open.clear() }
    fun check() { if (stopped) throw InterruptedIOException("stopped") }
}

/**
 * Runs blocking web work away from the main thread. Cancelled, it closes its connections at once and
 * throws the cancellation, never an ordinary failure (that would count against the channel).
 */
suspend fun <T> withCalls(work: (Calls) -> T): T = suspendCancellableCoroutine { k ->
    val calls = Calls()
    k.invokeOnCancellation { calls.stop() }
    Dispatchers.IO.asExecutor().execute { if (!calls.stopped) k.resumeWith(runCatching { work(calls) }) }
}
