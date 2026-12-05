package io.akki.internal

import io.akki.BackendInstallation
import io.akki.backend.LogBackend
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
internal object BackendRegistry {
    private val initial = BackendState(
        DefaultBackend("akki: backend discovery is in progress, writing INFO and higher to stderr."),
    )
    private val current = AtomicReference(initial)
    private val reportedBackend = AtomicReference<WeakReference<LogBackend>?>(null)

    fun backend(): LogBackend {
        val state = current.load()
        if (state !== initial) return state.backend
        val discovered = discoverPlatformBackend() ?: return state.backend
        current.compareAndSet(initial, BackendState(discovered))
        return current.load().backend
    }

    fun isCurrent(backend: LogBackend): Boolean = current.load().backend === backend

    fun install(backend: LogBackend): BackendInstallation {
        val installed = BackendState(backend)
        val previous = current.exchange(installed)
        return BackendInstallation(backend) {
            if (!current.compareAndSet(installed, previous)) {
                false
            } else {
                unbindLoggers(backend)
                val reported = reportedBackend.load()
                if (reported?.get() === backend) reportedBackend.compareAndSet(reported, null)
                true
            }
        }
    }

    fun claimFailureReport(backend: LogBackend): Boolean {
        val reported = reportedBackend.load()
        return reported?.get() !== backend && reportedBackend.compareAndSet(reported, WeakReference(backend))
    }

    private class BackendState(val backend: LogBackend)
}
