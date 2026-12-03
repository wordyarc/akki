package io.akki.backend

import io.akki.Level

/**
 * A destination of log records, such as a logging framework, a file or an in-memory list.
 *
 * akki uses a backend in three steps: [bind] once per logger, [LoggerBinding.resolve] for every record, and
 * [Sink.emit] if the level is enabled.
 *
 * ```
 * class ConsoleBackend : LogBackend {
 *     override fun bind(loggerName: String): LoggerBinding {
 *         val sink = Sink { message, _, _ -> println("$loggerName - $message") }
 *         return LoggerBinding { level -> if (level >= Level.INFO) sink else null }
 *     }
 * }
 *
 * // What akki does for `Log.named("example").info("hello")`:
 * val binding = ConsoleBackend().bind("example")               // Once per logger
 * binding.resolve(Level.INFO)?.emit("hello", null, emptyMap()) // Prints "example - hello"
 *
 * println(binding.resolve(Level.DEBUG))                        // Prints "null": a DEBUG message is never built
 * ```
 *
 * All three are called concurrently from the threads that log, so they must be thread-safe.
 *
 * On the JVM, akki chooses the backend on the first logging call:
 *
 * 1. the class named by the `io.akki.backend` setting, if it is set and the backend is available. The setting is
 *    a JVM system property or an entry in a `META-INF/akki.properties` resource;
 * 2. otherwise, a `LogBackend` registered through `ServiceLoader` in
 *    `META-INF/services/io.akki.backend.LogBackend`;
 * 3. otherwise, the backend of an akki module on the classpath, such as `akki-slf4j`;
 * 4. otherwise, a built-in fallback that prints records at `INFO` and above to stderr, after a one-time notice.
 *
 * If a step finds several backends, akki takes the first by class name and lists them all on stderr.
 */
public fun interface LogBackend {
    /**
     * Returns the binding for the logger named [loggerName].
     *
     * This function is normally called once per logger, so the lookup by name in the underlying framework belongs
     * here. It can be called again for the same name: when several threads write the first record of a logger
     * concurrently, and after a failure.
     *
     * If this function throws, the code that logs is not affected: the record is dropped, and the failure is
     * reported to stderr once per backend. The next record tries again. Two cases differ on the JVM: after a
     * `LinkageError` the logger stays disabled until another backend is installed, and a `VirtualMachineError`
     * is rethrown to the code that logs.
     */
    public fun bind(loggerName: String): LoggerBinding
}

/**
 * A backend's handle to one logger, returned by [LogBackend.bind].
 */
public fun interface LoggerBinding {
    /**
     * Returns the sink for records at [level], or `null` if the level is disabled for this logger.
     *
     * This function is called for every record and every [Logger.isEnabled][io.akki.Logger.isEnabled] check,
     * before the message is built: if it returns `null`, the message lambda never runs. It should be fast and
     * return sinks created in advance. The result is not cached, so it can change between calls, for example
     * after the logging configuration is reloaded.
     *
     * If this function throws, the record is dropped, as with a failure in [LogBackend.bind].
     */
    public fun resolve(level: Level): Sink?
}

/**
 * Writes the records of one logger at one level. Returned by [LoggerBinding.resolve].
 */
public fun interface Sink {
    /**
     * Writes one record.
     *
     * This function is called on the thread that logs. For Kotlin callers the logging functions are inlined, so
     * the direct caller of `emit` is the user's code, and a backend can report it as the source location.
     *
     * [fields] are the record's own fields, possibly none. The map can be the very instance the caller passed,
     * not a copy. The log context is not included: read it with
     * [LogContext.current][io.akki.LogContext.current]. The backends that ship with akki write context fields
     * first, and a record field overrides a context field with the same key.
     *
     * An exception thrown here is not caught and reaches the code that logs.
     */
    public fun emit(message: String, cause: Throwable?, fields: Map<String, Any?>)
}
