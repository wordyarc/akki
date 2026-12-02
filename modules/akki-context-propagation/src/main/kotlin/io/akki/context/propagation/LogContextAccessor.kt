@file:OptIn(InternalAkkiApi::class)

package io.akki.context.propagation

import io.akki.InternalAkkiApi
import io.akki.LogContext
import io.akki.internal.currentContextEntry
import io.akki.internal.currentContextOrNull
import io.micrometer.context.ThreadLocalAccessor

/**
 * Connects [LogContext] to Micrometer context-propagation, so that the context survives thread hops in Reactor
 * and Spring.
 *
 * You do not call the accessor yourself. It is registered through `ServiceLoader`, and anything built on
 * Micrometer's `ContextRegistry` uses it to capture the current log context and make it current on the thread
 * where the work continues: Reactor with automatic context propagation, Spring's
 * `ContextPropagatingTaskDecorator`. The application has to add the Micrometer `context-propagation` library
 * itself.
 *
 * To give a reactive chain a log context, put it into the Reactor context under [KEY]:
 *
 * ```
 * chain.filter(exchange).contextWrite { it.put(LogContextAccessor.KEY, LogContext("requestId" to id)) }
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
