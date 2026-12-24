package com.ta7weel.testing

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * Tries inputs that nobody thought of, many at a time.
 *
 * Every input has a number, and the same number always gives the same input. So one that fails can be tried again alone,
 * with `-PrandomInputs=1 -PrandomStart=` and its number. A normal build tries the same few every time, and
 * `-PrandomInputs=2000000` tries as many as it says.
 */
object RandomInputs {
    private const val COUNT = "randomInputs"
    private const val START = "randomStart"

    /** No honest input takes this long, also when the computer is busy. */
    private const val PATIENCE_MS = 30_000L

    private class Place(@Volatile var number: Long = -1, @Volatile var since: Long = 0) {
        @Volatile var slowest = 0L

        @Volatile var slowestNumber = -1L
    }

    /**
     * Calls what [newWorker] returns once for each input. Every thread gets a worker of its own.
     *
     * [usual] is the number of inputs in a normal build. [share] makes the large number smaller, for something slow.
     */
    fun tryAll(name: String, usual: Int, share: Int = 1, newWorker: () -> (Random) -> Unit) {
        val count = System.getProperty(COUNT)?.toLong()?.let { (it / share).coerceAtLeast(1) } ?: usual.toLong()
        val first = System.getProperty(START)?.toLong() ?: 0
        val next = AtomicLong(first)
        val failure = AtomicReference<Throwable>()
        val begun = System.nanoTime()
        val workers = List(Runtime.getRuntime().availableProcessors().coerceAtMost(count.toInt())) {
            val place = Place()
            place to Thread { work(name, newWorker, place, next, first + count, failure) }.apply { isDaemon = true }
        }
        workers.forEach { (_, thread) -> thread.start() }
        while (failure.get() == null && workers.any { (_, thread) -> thread.isAlive }) {
            workers.forEach { (_, thread) -> thread.join(100) }
            workers.forEach { (place, thread) -> watch(name, place, thread, failure) }
        }
        failure.get()?.let { throw it }
        val slowest = workers.map { (place, _) -> place }.maxBy { it.slowest }
        println(
            "$name: $count inputs from number $first in ${(System.nanoTime() - begun) / 1_000_000_000} s. " +
                "The slowest was ${slowest.slowestNumber} with ${slowest.slowest / 1_000_000} ms."
        )
    }

    private fun work(
        name: String,
        newWorker: () -> (Random) -> Unit,
        place: Place,
        next: AtomicLong,
        end: Long,
        failure: AtomicReference<Throwable>
    ) {
        var number = -1L
        try {
            val worker = newWorker()
            while (failure.get() == null) {
                number = next.getAndIncrement()
                if (number >= end) break
                val start = System.nanoTime()
                place.since = start
                place.number = number
                worker(Random(number))
                place.number = -1
                val time = System.nanoTime() - start
                if (time > place.slowest) {
                    place.slowest = time
                    place.slowestNumber = number
                }
            }
        } catch (e: Throwable) {
            failure.compareAndSet(null, AssertionError("$name, input number $number: $e", e))
        }
    }

    private fun watch(name: String, place: Place, thread: Thread, failure: AtomicReference<Throwable>) {
        val number = place.number
        if (number < 0 || (System.nanoTime() - place.since) / 1_000_000 < PATIENCE_MS) return
        val stuck = AssertionError("$name, input number $number does not come to an end")
        stuck.stackTrace = thread.stackTrace
        failure.compareAndSet(null, stuck)
    }
}
