@file:OptIn(ExperimentalAtomicApi::class)

package io.akki

import io.akki.backend.LogBackend
import io.akki.internal.akkiError
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A handle to a backend installed with [Log.install]. Closing it restores the previous backend.
 *
 * Installations nest like a stack and must be closed newest first. The easiest way to get that right is [use]:
 *
 * ```
 * Log.install(backend).use {
 *     // every logger in the process writes to `backend` here
 * }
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
     * Closing an already closed installation does nothing. Can be called from any thread.
     *
     * @throws IllegalStateException if a newer installation is still active. This one stays active and can be
     * closed once the newer one is.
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
