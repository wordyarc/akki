@file:OptIn(InternalAkkiApi::class)

package io.akki.test.coroutines

import io.akki.InternalAkkiApi
import io.akki.Level
import io.akki.internal.LogScope
import io.akki.coroutines.asContextElement
import io.akki.test.LogRecord
import io.akki.test.RecordingBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * Runs [block] and returns the records written by it and by the coroutines it launches, in order.
 *
 * This is the suspending counterpart of `recordLogs` from `akki-test`. The capture follows the coroutine across
 * dispatchers and threads, and child coroutines inherit it:
 *
 * ```
 * val log = Log.named("example")
 *
 * val records = recordLogs {
 *     log.info("first")
 *     withContext(Dispatchers.Default) { log.info("second") } // Another thread, still captured
 *     launch { log.info("third") }                            // A child coroutine, still captured
 * }
 * println(records.map { it.message }) // Prints "[first, second, third]"
 * ```
 *
 * Returns once the block and all its children have completed. Coroutines started outside the block's scope are
 * not captured:
 *
 * ```
 * val records = recordLogs {
 *     GlobalScope.launch { log.info("lost") }.join() // Goes to the real backend
 * }
 * println(records) // Prints "[]"
 * ```
 *
 * Concurrent and nested captures do not see each other's records.
 *
 * @param minLevel the lowest level to capture. Lower levels are disabled inside the block, so their message
 * lambdas do not run.
 */
public suspend fun recordLogs(
    minLevel: Level = Level.TRACE,
    block: suspend CoroutineScope.() -> Unit,
): List<LogRecord> {
    val backend = RecordingBackend(minLevel)
    withContext(LogScope(backend).asContextElement(), block)
    return backend.records
}
