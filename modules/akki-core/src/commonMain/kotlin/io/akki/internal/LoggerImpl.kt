@file:OptIn(InternalAkkiApi::class)

package io.akki.internal

import io.akki.InternalAkkiApi
import io.akki.Level
import io.akki.Logger
import io.akki.backend.LogBackend
import io.akki.backend.LoggerBinding
import io.akki.backend.Sink
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
internal class LoggerImpl(override val name: String) : Logger() {
    private val binding = AtomicReference<Binding?>(null)

    override fun sink(level: Level): Sink? {
        val scope = LogScope.currentOrNull() ?: return backendBinding().resolve(level)
        return scope.binding(name).resolve(level)
    }

    override fun toString(): String = "Logger($name)"

    fun unbind(backend: LogBackend) {
        val current = binding.load()
        if (current?.backend === backend) binding.compareAndSet(current, null)
    }

    private fun backendBinding(): LoggerBinding {
        val backend = BackendRegistry.backend()
        val cached = binding.load()
        cached?.takeIf { it.backend === backend }?.let { return it }
        val delegate = bind(backend) ?: return FAILED
        val created = Binding(backend, delegate)
        var expected = cached
        while (!binding.compareAndSet(expected, created)) {
            val current = binding.load()
            if (current?.backend !== backend) return created
            if (!created.isFailed || current.isFailed) return current
            expected = current
        }
        unbindIfInactive(created)
        return created
    }

    private fun unbindIfInactive(current: Binding) {
        if (!BackendRegistry.isCurrent(current.backend)) binding.compareAndSet(current, null)
    }

    private fun bind(backend: LogBackend): LoggerBinding? =
        try {
            backend.bind(name)
        } catch (failure: Throwable) {
            if (failure.isFatal) throw failure
            report(backend, failure)
            if (failure.isPermanent) FAILED else null
        }

    private fun report(backend: LogBackend, failure: Throwable) {
        if (!BackendRegistry.claimFailureReport(backend)) return
        val consequence = if (failure.isPermanent) {
            "records of every logger it fails to resolve are dropped until another backend is installed"
        } else {
            "records are dropped while it keeps failing"
        }
        printlnToStdErr(
            "akki: the backend failed to resolve logger '$name'; $consequence. " +
                "Later failures of this backend are not reported.\n" +
                failure.stackTraceToString().trimEnd(),
        )
    }

    private inner class Binding(val backend: LogBackend, private val delegate: LoggerBinding) : LoggerBinding {
        val isFailed: Boolean get() = delegate === FAILED

        override fun resolve(level: Level): Sink? =
            try {
                delegate.resolve(level)
            } catch (failure: Throwable) {
                if (failure.isFatal) throw failure
                if (failure.isPermanent) {
                    val failed = Binding(backend, FAILED)
                    if (binding.compareAndSet(this, failed)) unbindIfInactive(failed)
                }
                report(backend, failure)
                null
            }
    }

    private companion object {
        val FAILED: LoggerBinding = LoggerBinding { null }
    }
}
