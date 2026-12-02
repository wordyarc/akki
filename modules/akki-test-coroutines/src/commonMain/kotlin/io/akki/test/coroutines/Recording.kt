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
 * This is the suspending counterpart of `recordLogs` from `akki-test`. The capture travels with the coroutine
 * across dispatchers and threads, and child coroutines inherit it:
 *
 * ```
 * val records = recordLogs { withContext(Dispatchers.IO) { service.handle() } }
 * assertEquals(1, records.size)
 * ```
 *
 * Returns once the block and all its children have completed. Coroutines started outside the block's scope, for
 * example in `GlobalScope`, are not captured. Concurrent and nested captures do not see each other's records.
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
