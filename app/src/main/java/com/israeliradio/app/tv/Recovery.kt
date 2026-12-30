package com.israeliradio.app.tv

/** Why the picture stopped. */
enum class Trouble {
    SEGMENT, BEHIND_LIVE, ENDED, FROZEN, STALLED,
    /** The website says no (401, 403, 451): that is an answer, not a fault. */
    REFUSED,
    /** It isn't there, or not just now (404, 410, 429). */
    NOT_THERE, UNREADABLE, OTHER,
}

/** Answers that mean "you may not have this". */
val REFUSALS = setOf(401, 403, 451)

/** What to do about it, mildest first. */
enum class Step {
    /** Load the piece that failed again. */
    RETRY,
    /** Go to the live broadcast again. */
    REJOIN,
    /** Close the link and open it again. */
    RELOAD,
    /** Take a smaller picture. */
    LOWER,
    /** Use the channel's next link. */
    BACKUP,
    /** Nothing helped: say so and wait for the viewer. */
    GIVE_UP,
    /** No internet: wait for it, then go on. */
    WAIT_FOR_INTERNET,
    /** The channel refused: say so and stop. Only the viewer may try again or take another link. */
    REFUSED,
}

/**
 * Decides what to try next when a channel has trouble. Pure logic: time and state are passed in.
 * Each step is tried once per link; a channel that then plays steadily for [steadyMs] starts afresh.
 * At most [maxRestarts] tries in a minute, so it can never go round and round.
 */
class Recovery(private val steadyMs: Long = 30_000, private val maxRestarts: Int = 6) {
    private val tried = LinkedHashSet<Step>()
    private val times = ArrayDeque<Long>()
    private var steadySince = 0L
    private var linksLeft = 0
    /** The state right now, for the words on the screen; null while all is well. */
    var current: Step? = null
        private set

    /** A channel was opened (or a link picked by hand): [spares] more links may be tried by themselves. */
    fun opened(spares: Int) { tried.clear(); times.clear(); steadySince = 0; linksLeft = spares; current = null }

    /** The picture is moving. Called about once a second. */
    fun playing(now: Long) {
        if (steadySince == 0L) steadySince = now
        if (current != null && now - steadySince >= SHOWN_MS) current = null
        if (now - steadySince >= steadyMs) { tried.clear(); times.clear() }
    }

    fun trouble(why: Trouble, now: Long, online: Boolean, canLower: Boolean): Step {
        steadySince = 0
        if (!online) return Step.WAIT_FOR_INTERNET.also { current = it }
        if (why == Trouble.REFUSED) return Step.REFUSED.also { current = it }
        while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst()
        if (times.size >= maxRestarts) return Step.GIVE_UP.also { current = it }
        // A link that isn't there or can't be read isn't mended by milder steps.
        val order = when (why) {
            Trouble.BEHIND_LIVE, Trouble.ENDED -> listOf(Step.REJOIN, Step.RELOAD, Step.BACKUP)
            Trouble.NOT_THERE -> listOf(Step.RELOAD, Step.BACKUP)
            Trouble.UNREADABLE -> listOf(Step.RELOAD, Step.LOWER, Step.BACKUP)
            Trouble.STALLED -> listOf(Step.REJOIN, Step.RELOAD, Step.LOWER, Step.BACKUP)
            else -> listOf(Step.RETRY, Step.REJOIN, Step.RELOAD, Step.LOWER, Step.BACKUP)
        }
        val next = order.firstOrNull { s ->
            when (s) {
                Step.BACKUP -> linksLeft > 0
                Step.LOWER -> canLower && s !in tried
                else -> s !in tried
            }
        } ?: Step.GIVE_UP
        if (next == Step.GIVE_UP) return next.also { current = it }
        times.addLast(now)
        if (next == Step.BACKUP) { linksLeft--; tried.clear() } else tried += next
        // Once a stronger step was needed, the milder ones before it aren't tried again.
        Step.entries.takeWhile { it != next }.forEach { if (next != Step.BACKUP) tried += it }
        current = next
        return next
    }

    /** The internet is back after [Step.WAIT_FOR_INTERNET]. */
    fun online() { if (current == Step.WAIT_FOR_INTERNET) current = Step.RELOAD }

    private companion object { const val SHOWN_MS = 2_000L }
}

/**
 * Notices a picture that stands still although it should be moving: neither the position nor the
 * count of shown pictures went on for [limitMs].
 */
class FreezeGuard(private val limitMs: Long = 8_000) {
    private var position = -1L; private var frames = -1; private var movedAt = 0L

    fun reset() { position = -1; frames = -1; movedAt = 0 }

    /** @param frames pictures shown so far, or null when there is no picture to watch (sound only) */
    fun frozen(now: Long, shouldPlay: Boolean, position: Long, frames: Int?): Boolean {
        if (!shouldPlay) { reset(); return false }
        val moved = position != this.position && (frames == null || frames != this.frames)
        if (movedAt == 0L || moved) { this.position = position; this.frames = frames ?: -1; movedAt = now; return false }
        if (now - movedAt < limitMs) return false
        reset()
        return true
    }
}

/** The order in which a channel's links are tried by themselves: [first], then the ordinary ones, special versions last. [dead]: links that didn't answer in the last check, tried after those that may. The better picture first ([height]). */
fun fallbackOrder(sources: List<TvSource>, first: Int, height: (Int) -> Int? = { sources[it].quality }, dead: (Int) -> Boolean = { false }): List<Int> {
    if (sources.isEmpty()) return emptyList()
    val f = first.coerceIn(0, sources.lastIndex)
    return listOf(f) + sources.indices.filter { it != f }.sortedWith(compareBy({ sources[it].special }, { dead(it) }, { -LinkBook.worth(sources[it], height(it)) }))
}
