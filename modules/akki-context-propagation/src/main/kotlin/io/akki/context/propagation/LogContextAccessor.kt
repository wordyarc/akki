@file:OptIn(InternalAkkiApi::class)

package io.akki.context.propagation

import io.akki.InternalAkkiApi
import io.akki.LogContext
import io.akki.internal.currentContextEntry
import io.akki.internal.currentContextOrNull
import io.micrometer.context.ThreadLocalAccessor

/**
 * Connects [LogContext] to Micrometer context-propagation, so that Reactor and Spring carry the context between
 * threads.
 *
 * The accessor is not called directly. It is registered through `ServiceLoader`, and libraries built on
 * Micrometer's `ContextRegistry` use it to capture the current log context and to make it current on the thread
 * where the work continues: Reactor with automatic context propagation, Spring's
 * `ContextPropagatingTaskDecorator`. The Micrometer `context-propagation` library must be added by the
 * application.
 *
 * To give a reactive chain a log context, put it into the Reactor context under [KEY]:
 *
 * ```
 * Hooks.enableAutomaticContextPropagation()
 *
 * val seen = Mono.just("value")
 *     .subscribeOn(Schedulers.boundedElastic())
 *     .handle<LogContext> { _, sink -> sink.next(LogContext.current()) } // Runs on a Reactor thread
 *     .contextWrite { it.put(LogContextAccessor.KEY, LogContext("requestId" to 7)) }
 *     .block()
 *
 * println(seen) // Prints "LogContext(requestId=7)"
 * ```
 */
public class LogContextAccessor : ThreadLocalAccessor<LogContext> {
    override fun key(): Any = KEY

    override fun getValue(): LogContext? = currentContextOrNull()

    override fun setValue(value: LogContext) {
        value.enter()
    }

    override fun setValue() {
        LogContext.EMPTY.enter()
    }

    override fun restore(previousValue: LogContext): Unit = restore()

    override fun restore() {
        currentContextEntry()?.close()
    }

    override fun toString(): String = "LogContextAccessor($KEY)"

    public companion object {
        /**
         * The accessor's key in Micrometer's `ContextRegistry`, and the key of a [LogContext] in a Reactor
         * context.
         */
        public const val KEY: String = "io.akki.LogContext"
    }
}
