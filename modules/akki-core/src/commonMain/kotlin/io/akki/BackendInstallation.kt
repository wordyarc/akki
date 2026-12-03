@file:OptIn(ExperimentalAtomicApi::class)

package io.akki

import io.akki.backend.LogBackend
import io.akki.internal.akkiError
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A handle to a backend installed with [Log.install]. Closing it restores the previous backend.
 *
 * Installations form a stack: the most recent one must be closed first, which [use] ensures for a block. Closing
 * out of order fails:
 *
 * ```
 * val first = Log.install(backendA)
 * val second = Log.install(backendB)
 *
 * first.close()  // Throws IllegalStateException: `second` is newer and still active
 * second.close() // `backendA` is in effect again
 * first.close()  // The backend from before `first` is in effect again
 * ```
 */
public class BackendInstallation internal constructor(
    private val backend: LogBackend,
    private val restore: () -> Boolean,
) : AutoCloseable {
    private val active = AtomicBoolean(true)

    /**
     * Restores the backend that was in effect before this installation.
     *
     * Closing an already closed installation does nothing. This function can be called from any thread.
     *
     * @throws IllegalStateException if a newer installation is still active. This installation then stays active
     * and can be closed after the newer one.
     */
    override fun close() {
        if (!active.compareAndSet(expectedValue = true, newValue = false)) return
        if (restore()) return
        active.store(true)
        akkiError("backend installations must be closed newest first")
    }

    override fun toString(): String =
        "BackendInstallation(${if (active.load()) "active" else "closed"}, backend=$backend)"
}
