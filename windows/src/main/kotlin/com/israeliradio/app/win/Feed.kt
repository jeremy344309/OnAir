package com.israeliradio.app.win

import java.util.ArrayDeque

/**
 * One station or file: a thread reads it into memory, up to [mostMs] ahead, so that a weak moment of the connection isn't heard.
 * [ready], [needMs]: enough is there to begin, or to go on after a gap.
 */
class Feed(val link: String, private val live: Boolean, private val options: Map<String, String>, private val firstMs: Int, private val againMs: Int, private val mostMs: Int, private val changed: () -> Unit) {
    private class Piece(val x: ShortArray, val rate: Int, val ch: Int, val at: Long)
    private val lock = Object(); private val q = ArrayDeque<Piece>(); private var heldMs = 0.0
    private var input: AvInput? = null; private var thread: Thread? = null
    @Volatile var error: Exception? = null; private set
    @Volatile var ended = false; private set
    @Volatile var closed = false; private set
    @Volatile var facts: SoundFacts? = null; private set
    @Volatile var headers: Map<String, String> = emptyMap(); private set
    @Volatile var mime: String? = null; private set
    @Volatile var tags: Map<String, String> = emptyMap(); private set
    @Volatile var durationMs = 0L; private set
    @Volatile var title: ((String) -> Unit)? = null
    private val speed = ArrayDeque<Pair<Long, Long>>()
    @Volatile private var seekTo = -1L; @Volatile private var turn = 0
    private var begun = false; private var openedAt = 0L

    fun start(atMs: Long = 0): Feed { if (atMs > 0) seekTo = atMs; thread = Thread({ run() }, "feed").apply { isDaemon = true; start() }; return this }
    private fun run() {
        try {
            val a = AvInput(link, options, if (live) 15_000_000_000L else 60_000_000_000L); synchronized(lock) { if (closed) { a.close(); return }; input = a }
            a.open(); durationMs = (a.seconds * 1000).toLong(); if (!live) tags = a.tags(); a.sound(); facts = a.facts; headers = a.headers(); mime = a.mime(); openedAt = System.currentTimeMillis(); a.title = { title?.invoke(it) }; changed()
            var last = 0L
            while (!closed) {
                val s = seekTo; if (s >= 0) { seekTo = -1; a.seek(s); synchronized(lock) { q.clear(); heldMs = 0.0; ended = false; begun = false; turn++ }; changed() }
                val x = a.next()
                if (x == null) { if (seekTo >= 0) continue; synchronized(lock) { ended = true; lock.notifyAll() }; changed(); synchronized(lock) { while (!closed && seekTo < 0) lock.wait(1_000) }; continue }
                if (seekTo >= 0) continue
                val p = Piece(x, a.rate, a.channels, a.at); val was: Boolean; synchronized(lock) { was = begun; q.add(p); heldMs += ms(p); lock.notifyAll(); while (!closed && seekTo < 0 && heldMs > mostMs) lock.wait(500) }
                val now = System.currentTimeMillis(); if (a.read != last) synchronized(speed) { speed.addLast(now / 1000 to a.read - last); last = a.read; while (speed.isNotEmpty() && now / 1000 - speed.first().first > 90) speed.removeFirst() }
                if (!was && enough()) changed()
            }
        } catch (e: Exception) { if (!closed) { error = e; ended = true; changed() } } catch (e: Error) { if (!closed) { error = java.io.IOException("the sound library doesn't work here: $e"); ended = true; changed() } }
        finally { synchronized(lock) { input?.close(); input = null; lock.notifyAll() } }
    }
    private fun ms(p: Piece) = p.x.size * 1000.0 / (p.rate * p.ch)
    fun seek(ms: Long) { synchronized(lock) { seekTo = ms; q.clear(); heldMs = 0.0; ended = false; begun = false; lock.notifyAll() } }
    val aheadMs: Int get() = synchronized(lock) { heldMs.toInt() }
    /** Enough to begin with. Once begun, it goes on until nothing is left. */
    fun enough(): Boolean = synchronized(lock) { seekTo < 0 && ((ended || begun) && q.isNotEmpty() || heldMs >= (if (again) againMs else firstMs)) }
    private var again = false
    /** It ran dry: more has to be there before it goes on. */
    fun dry() = synchronized(lock) { begun = false; again = true }
    /** The next piece: sound, its rate, its channels, its place; null: nothing there. */
    fun <T> take(use: (ShortArray, Int, Int, Long) -> T): T? { val p = synchronized(lock) { q.poll()?.also { heldMs = if (q.isEmpty()) 0.0 else heldMs - ms(it); begun = true; lock.notifyAll() } } ?: return null; return use(p.x, p.rate, p.ch, p.at) }
    val empty: Boolean get() = synchronized(lock) { q.isEmpty() }
    val bytes: Long get() = input?.read ?: 0
    /** What arrived a second over the last minute, without the burst at the beginning. */
    fun measuredKbps(): Int? { val now = System.currentTimeMillis() / 1000; val from = maxOf(now - 60, openedAt / 1000 + 15); val span = now - from; if (openedAt == 0L || span < 20) return null; val sum = synchronized(speed) { speed.filter { it.first in from until now }.sumOf { it.second } }; return if (sum <= 0) null else (sum * 8 / span / 1000).toInt() }
    fun close() { closed = true; synchronized(lock) { input?.stop(); q.clear(); heldMs = 0.0; lock.notifyAll() } }
}
