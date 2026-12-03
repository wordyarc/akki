package io.akki

import io.akki.backend.Sink
import kotlin.jvm.JvmOverloads

/**
 * Writes log records under a [name].
 *
 * Loggers are obtained from the [log] property or from the [Log] factory. Such loggers are thread-safe.
 *
 * Each level has two forms: a plain message, and a lambda that builds the message only if the level is enabled.
 *
 * ```
 * val log = Log.named("example")
 * val cause = IllegalStateException("boom")
 * val items = List(1_000) { it }
 *
 * log.info("started")
 * log.warn("retrying", cause)
 * log.info("accepted", fields = mapOf("requestId" to 7))
 * log.debug { "items: ${items.joinToString()}" } // The string is built only if DEBUG is enabled
 * log.error(cause) { "failed" }
 * ```
 *
 * Only the lambda is lazy. Every other argument, `fields` included, is evaluated even if the level is disabled
 * and the record is dropped. Fields that are expensive to compute can be added inside the lambda with [field].
 *
 * A logging call does not catch exceptions: if the message lambda throws, or the backend fails while writing the
 * record, the exception reaches the caller.
 *
 * With the compiler plugin's `minLevel` option, calls below that level are removed at compile time. Their
 * lambdas never run, but their other arguments are still evaluated.
 *
 * The lambda has the type `context(RecordScope) () -> String`, so a value of the type `() -> String` is not
 * accepted as a message and has to be called inside the lambda: `log.info { message() }`.
 *
 * A custom logger implements [name] and [sink]. The logging functions and [isEnabled] are final and go through
 * [sink]:
 *
 * ```
 * class AtLeast(private val delegate: Logger, private val minLevel: Level) : Logger() {
 *     override val name: String get() = delegate.name
 *
 *     override fun sink(level: Level): Sink? = if (level >= minLevel) delegate.sink(level) else null
 * }
 *
 * val log = AtLeast(Log.named("example"), Level.WARN)
 * log.info("first")                  // Dropped
 * log.warn("second")                 // Written by the logger "example"
 * println(log.isEnabled(Level.INFO)) // Prints "false"
 * ```
 */
public abstract class Logger {
    /**
     * The logger's name. Backends use it to route and filter records.
     */
    public abstract val name: String

    /**
     * Returns the sink that writes records at [level], or `null` if the level is disabled.
     *
     * Every logging call goes through this function: `log.info("x")` does `sink(Level.INFO)?.emit(...)`. An
     * implementation must be thread-safe and should be cheap: return a sink created in advance, not a new one per
     * call.
     *
     * A logger from [Log] asks the backend on every call. If the backend fails to answer, the logger does not
     * throw: it returns `null` and reports the failure to stderr, once per backend. Only fatal JVM errors such as
     * `OutOfMemoryError` are rethrown.
     */
    public abstract fun sink(level: Level): Sink?

    /**
     * Returns `true` if records at [level] are written, that is, if [sink] returns a sink for it.
     *
     * A logging call checks the level itself and does not run the message lambda when the level is disabled, so
     * there is no need to guard it. Use this function to skip work that goes beyond a single record:
     *
     * ```
     * val items = List(1_000) { it }
     *
     * if (log.isEnabled(Level.DEBUG)) {
     *     val stats = items.groupingBy { it % 2 == 0 }.eachCount() // Skipped when DEBUG is disabled
     *     log.debug("even: ${stats[true]}")
     *     log.debug("odd: ${stats[false]}")
     * }
     * ```
     *
     * With the compiler plugin's `minLevel` option, a call with a constant level below the threshold compiles to
     * `false`.
     */
    public fun isEnabled(level: Level): Boolean = sink(level) != null

    /**
     * Writes a record at the [TRACE][Level.TRACE] level, if that level is enabled.
     *
     * All arguments are evaluated either way. To build the message lazily, use the overload that takes a lambda.
     */
    @Suppress("NOTHING_TO_INLINE")
    @JvmOverloads
    public inline fun trace(
        message: String,
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        sink(Level.TRACE)?.emit(message, cause, fields)
    }

    /**
     * Writes a record at the [TRACE][Level.TRACE] level, building the message only if that level is enabled.
     *
     * [message] runs at most once, on the calling thread, and can add fields to the record with [field]. [cause]
     * and [fields] are evaluated either way.
     */
    @JvmOverloads
    public inline fun trace(
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
        message: context(RecordScope) () -> String,
    ) {
        val sink = sink(Level.TRACE) ?: return
        val scope = RecordScope(fields)
        sink.emit(message(scope), cause, scope.fields)
    }

    /**
     * Writes a record at the [DEBUG][Level.DEBUG] level, if that level is enabled.
     *
     * All arguments are evaluated either way. To build the message lazily, use the overload that takes a lambda.
     */
    @Suppress("NOTHING_TO_INLINE")
    @JvmOverloads
    public inline fun debug(
        message: String,
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        sink(Level.DEBUG)?.emit(message, cause, fields)
    }

    /**
     * Writes a record at the [DEBUG][Level.DEBUG] level, building the message only if that level is enabled.
     *
     * [message] runs at most once, on the calling thread, and can add fields to the record with [field]. [cause]
     * and [fields] are evaluated either way.
     */
    @JvmOverloads
    public inline fun debug(
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
        message: context(RecordScope) () -> String,
    ) {
        val sink = sink(Level.DEBUG) ?: return
        val scope = RecordScope(fields)
        sink.emit(message(scope), cause, scope.fields)
    }

    /**
     * Writes a record at the [INFO][Level.INFO] level, if that level is enabled.
     *
     * All arguments are evaluated either way. To build the message lazily, use the overload that takes a lambda.
     */
    @Suppress("NOTHING_TO_INLINE")
    @JvmOverloads
    public inline fun info(
        message: String,
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        sink(Level.INFO)?.emit(message, cause, fields)
    }

    /**
     * Writes a record at the [INFO][Level.INFO] level, building the message only if that level is enabled.
     *
     * [message] runs at most once, on the calling thread, and can add fields to the record with [field]. [cause]
     * and [fields] are evaluated either way.
     */
    @JvmOverloads
    public inline fun info(
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
        message: context(RecordScope) () -> String,
    ) {
        val sink = sink(Level.INFO) ?: return
        val scope = RecordScope(fields)
        sink.emit(message(scope), cause, scope.fields)
    }

    /**
     * Writes a record at the [WARN][Level.WARN] level, if that level is enabled.
     *
     * All arguments are evaluated either way. To build the message lazily, use the overload that takes a lambda.
     */
    @Suppress("NOTHING_TO_INLINE")
    @JvmOverloads
    public inline fun warn(
        message: String,
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        sink(Level.WARN)?.emit(message, cause, fields)
    }

    /**
     * Writes a record at the [WARN][Level.WARN] level, building the message only if that level is enabled.
     *
     * [message] runs at most once, on the calling thread, and can add fields to the record with [field]. [cause]
     * and [fields] are evaluated either way.
     */
    @JvmOverloads
    public inline fun warn(
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
        message: context(RecordScope) () -> String,
    ) {
        val sink = sink(Level.WARN) ?: return
        val scope = RecordScope(fields)
        sink.emit(message(scope), cause, scope.fields)
    }

    /**
     * Writes a record at the [ERROR][Level.ERROR] level, if that level is enabled.
     *
     * All arguments are evaluated either way. To build the message lazily, use the overload that takes a lambda.
     */
    @Suppress("NOTHING_TO_INLINE")
    @JvmOverloads
    public inline fun error(
        message: String,
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        sink(Level.ERROR)?.emit(message, cause, fields)
    }

    /**
     * Writes a record at the [ERROR][Level.ERROR] level, building the message only if that level is enabled.
     *
     * [message] runs at most once, on the calling thread, and can add fields to the record with [field]. [cause]
     * and [fields] are evaluated either way.
     */
    @JvmOverloads
    public inline fun error(
        cause: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
        message: context(RecordScope) () -> String,
    ) {
        val sink = sink(Level.ERROR) ?: return
        val scope = RecordScope(fields)
        sink.emit(message(scope), cause, scope.fields)
    }
}
