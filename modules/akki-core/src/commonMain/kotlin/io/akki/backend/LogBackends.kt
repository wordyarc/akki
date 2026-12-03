package io.akki.backend

import io.akki.Level

/**
 * Returns a backend that writes only the records [predicate] accepts.
 *
 * The predicate gets the logger name and the level before the message is built, so a rejected record costs as
 * little as a disabled level: its message lambda never runs. It runs on the thread that logs and can read
 * [LogContext.current][io.akki.LogContext.current]:
 *
 * ```
 * val console = LogBackend { name ->
 *     val sink = Sink { message, _, _ -> println("$name - $message") }
 *     LoggerBinding { sink }
 * }
 * // DEBUG and TRACE only for the tenant "acme", INFO and above for everyone
 * val filtered = console.filter { _, level ->
 *     level >= Level.INFO || LogContext.current()["tenant"] == "acme"
 * }
 *
 * Log.install(filtered).use {
 *     val log = Log.named("example")
 *     log.debug("first")                                        // Prints nothing
 *     withLogFields("tenant" to "acme") { log.debug("second") } // Prints "example - second"
 *     log.info("third")                                         // Prints "example - third"
 * }
 * ```
 *
 * A filter can only narrow: an accepted record is still written only if this backend has the level enabled. If
 * the predicate throws, the record is dropped, as with any failure in [LoggerBinding.resolve].
 */
public fun LogBackend.filter(predicate: (loggerName: String, level: Level) -> Boolean): LogBackend =
    FilteredBackend(this, predicate)

private class FilteredBackend(
    private val backend: LogBackend,
    private val predicate: (String, Level) -> Boolean,
) : LogBackend {
    override fun bind(loggerName: String): LoggerBinding {
        val delegate = backend.bind(loggerName)
        return LoggerBinding { level -> if (predicate(loggerName, level)) delegate.resolve(level) else null }
    }

    override fun toString(): String = "Filtered($backend)"
}
