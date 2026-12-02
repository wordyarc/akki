package io.akki.slf4j

import io.akki.Level
import io.akki.backend.LogBackend
import io.akki.backend.LoggerBinding
import io.akki.backend.Sink
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.slf4j.event.Level as Slf4jLevel

/**
 * The backend that writes records through SLF4J 2.
 *
 * akki picks it up automatically when `akki-slf4j` and an SLF4J 2 provider, such as logback-classic, are on the
 * classpath. Create an instance yourself only to build your own backend on top of it:
 *
 * ```
 * class TenantBackend : LogBackend by Slf4jBackend().filter { _, level ->
 *     level >= Level.INFO || LogContext.current()["tenant"] == "acme"
 * }
 * ```
 *
 * How a record maps to SLF4J:
 *
 * - logger names and levels map one to one, and the provider decides for every record whether its level is
 *   enabled;
 * - the cause becomes the throwable of the event;
 * - the log context and the record's fields become key-value pairs, context first. With
 *   `io.akki.slf4j.context=mdc` they go to the MDC as strings instead, only while the record is written;
 * - the caller location is the Kotlin code that logs, if the provider supports caller boundaries, as logback
 *   does. A call from Java is reported as `io.akki.Logger`, unless that class is added to logback's
 *   `frameworkPackages`.
 */
public class Slf4jBackend : LogBackend {
    private val target: ContextTarget

    /**
     * Creates a backend configured by the `io.akki.slf4j.context` setting, which is read at this point.
     *
     * An unknown value is reported to stderr, and the backend falls back to key-value pairs.
     */
    public constructor() : this(configuredContextTarget())

    internal constructor(target: ContextTarget) {
        this.target = target
    }

    override fun bind(loggerName: String): LoggerBinding = Slf4jBinding(loggerName, target)

    override fun toString(): String = "Slf4jBackend"
}

private class Slf4jBinding(name: String, target: ContextTarget) : LoggerBinding {
    private val logger: Logger = LoggerFactory.getLogger(name)
    private val sinks: Array<Sink> = Array(LEVELS.size) { Slf4jSink(logger, LEVELS[it], target) }

    override fun resolve(level: Level): Sink? =
        if (logger.isEnabledForLevel(LEVELS[level.ordinal])) sinks[level.ordinal] else null
}

private val LEVELS: Array<Slf4jLevel> = Array(Level.entries.size) { ordinal ->
    when (Level.entries[ordinal]) {
        Level.TRACE -> Slf4jLevel.TRACE
        Level.DEBUG -> Slf4jLevel.DEBUG
        Level.INFO -> Slf4jLevel.INFO
        Level.WARN -> Slf4jLevel.WARN
        Level.ERROR -> Slf4jLevel.ERROR
    }
}

internal fun createSlf4jBackend(target: ContextTarget): Slf4jBackend {
    LoggerFactory.getILoggerFactory()
    return Slf4jBackend(target)
}
