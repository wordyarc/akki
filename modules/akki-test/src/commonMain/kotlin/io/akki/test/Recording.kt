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
 * ```
 * val records = recordLogs { processor.run(Job("nightly-report")) }
 * assertEquals("started nightly-report", records.single().message)
 * ```
 *
 * Inside the block, records written on this thread go to the capture instead of the real backend. Other threads
 * are not affected: their records are not captured and still reach the backend, so tests can run in parallel. A
 * nested `recordLogs` keeps its records to itself.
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
