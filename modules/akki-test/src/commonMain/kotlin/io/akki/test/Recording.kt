@file:OptIn(ExperimentalContracts::class, InternalAkkiApi::class)

package io.akki.test

import io.akki.InternalAkkiApi
import io.akki.Level
import io.akki.internal.LogScope
import io.akki.internal.withLogScope
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

/**
 * Runs [block] and returns the records it wrote on the current thread, in order.
 *
 * Inside the block, records written on this thread go to the capture instead of the real backend. Other threads
 * are not affected: their records are not captured and still reach the backend, so tests can run in parallel. A
 * nested `recordLogs` call captures its records separately: the outer call does not get them.
 *
 * ```
 * val log = Log.named("example")
 *
 * val records = recordLogs {
 *     log.info("first")
 *     thread { log.info("second") }.join() // Another thread: not captured, goes to the real backend
 *     log.warn("third")
 * }
 * println(records.map { it.message })  // Prints "[first, third]"
 *
 * val warnings = recordLogs(minLevel = Level.WARN) {
 *     log.info("first")                // INFO is disabled inside this block
 *     log.warn("second")
 * }
 * println(warnings.map { it.message }) // Prints "[second]"
 * ```
 *
 * The block cannot suspend; for coroutines use `recordLogs` from `akki-test-coroutines`. To capture what other
 * threads write, install a [RecordingBackend] with [Log.install][io.akki.Log.install].
 *
 * @param minLevel the lowest level to capture. Lower levels are disabled inside the block, so their message
 * lambdas do not run.
 */
public fun recordLogs(
    minLevel: Level = Level.TRACE,
    block: () -> Unit,
): List<LogRecord> {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    val backend = RecordingBackend(minLevel)
    withLogScope(LogScope(backend), block)
    return backend.records
}
