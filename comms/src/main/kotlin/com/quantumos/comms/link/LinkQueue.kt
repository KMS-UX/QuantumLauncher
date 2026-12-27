package com.quantumos.comms.link

/*
 * One Bluetooth operation at a time, and an honest answer for each piece of work.
 *
 * No Android in here. The radio hands in the steps, reports what the phone's callbacks say, and runs
 * the timer; this decides what may go next and what failed. Everything is called on one thread.
 */

enum class LinkOp { MTU, DISCOVER, SUBSCRIBE, READ, WRITE, NOTIFY }

/**
 * @param armTimeout start a timer that calls [timeout] with this number. A late one is ignored.
 */
class LinkQueue(private val armTimeout: (Int) -> Unit) {

    /** Steps that only mean something together, such as the pieces of one message to one unit. */
    private class Job(
        val address: String,
        val op: LinkOp,
        val steps: List<() -> Boolean>,
        val onDone: (Boolean) -> Unit,
    ) {
        var next = 0
    }

    private val waiting = ArrayDeque<Job>()
    private var active: Job? = null
    private var token = 0
    private var draining = false

    val waitingCount: Int get() = waiting.size
    val inFlight: Boolean get() = active != null

    /**
     * Run [steps] in order, each after the one before was answered.
     *
     * A step returns false if the phone refuses it. [onDone] is called once: true after the last
     * step was answered with success, false as soon as one is refused, fails, times out or loses its
     * link. The remaining steps are not run then, since a message with a hole in it is no message.
     */
    fun add(address: String, op: LinkOp, steps: List<() -> Boolean>, onDone: (Boolean) -> Unit) {
        val isMessage = op == LinkOp.WRITE || op == LinkOp.NOTIFY
        if (isMessage && waiting.size >= MAX_WAITING) {
            onDone(false)
            return
        }
        waiting.addLast(Job(address, op, steps, onDone))
        drain()
    }

    /** The phone answered. An answer that isn't for the operation in progress is ignored. */
    fun complete(address: String, op: LinkOp, ok: Boolean) {
        val job = active ?: return
        if (job.address != address || job.op != op) return
        job.next += 1
        when {
            !ok -> finish(job, false)
            job.next < job.steps.size -> issue(job)
            else -> finish(job, true)
        }
        drain()
    }

    /** True if this ended an operation that never got its answer. */
    fun timeout(armed: Int): Boolean {
        val job = active ?: return false
        if (armed != token) return false
        finish(job, false)
        drain()
        return true
    }

    /** The link for these kinds of work to [address] is gone, and so is all work waiting on it. */
    fun drop(address: String, ops: Set<LinkOp>) {
        val gone = (listOfNotNull(active) + waiting).filter { it.address == address && it.op in ops }
        waiting.removeAll(gone)
        if (active in gone) active = null
        gone.forEach { it.onDone(false) }
        drain()
    }

    /** The net closed. */
    fun clear() {
        val gone = listOfNotNull(active) + waiting
        waiting.clear()
        active = null
        gone.forEach { it.onDone(false) }
    }

    private fun drain() {
        if (draining) return
        draining = true
        while (active == null) {
            val job = waiting.removeFirstOrNull() ?: break
            active = job
            issue(job)
        }
        draining = false
    }

    private fun issue(job: Job) {
        // A new number for each step, so the timer of an earlier one can't end this one.
        token += 1
        val armed = token
        val accepted = job.steps.getOrNull(job.next)?.let { step -> runCatching { step() }.getOrDefault(false) }
        if (accepted == true) armTimeout(armed) else finish(job, accepted == null)
    }

    private fun finish(job: Job, ok: Boolean) {
        active = null
        job.onDone(ok)
    }

    private companion object {
        /** Far above what an Operator types. A net this far behind isn't delivering anything. */
        const val MAX_WAITING = 64
    }
}
