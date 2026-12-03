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
 * akki selects it automatically when `akki-slf4j` and an SLF4J 2 provider, such as logback-classic, are on the
 * classpath. An instance is created directly only to build another backend on top of it:
 *
 * ```
 * // Drops everything below WARN from the loggers of one package.
 * // The parentheses are required: in a class header, a trailing lambda after `by` does not compile.
 * class QuietBackend : LogBackend by Slf4jBackend().filter({ loggerName, level ->
 *     level >= Level.WARN || !loggerName.startsWith("org.noisy.")
 * })
 * ```
 *
 * A record maps to an SLF4J event as follows:
 *
 * - logger names and levels map one to one, and the provider decides for every record whether its level is
 *   enabled;
 * - the cause becomes the throwable of the event;
 * - the log context and the record's fields become key-value pairs, context first. With
 *   `io.akki.slf4j.context=mdc` they go to the MDC as strings instead, only while the record is written;
 * - the caller location is the Kotlin code that logs, if the provider supports caller boundaries, as logback
 *   does. A call from Java is reported as `io.akki.Logger`, unless that class is added to logback's
 *   `frameworkPackages`.
 *
 * For example, with logback:
 *
 * ```
 * withLogFields("requestId" to 7) {
 *     Log.named("orders").info("placed", fields = mapOf("id" to 1))
 * }
 * // With the pattern "%level %logger - %msg %kvp", logback prints:
 * // INFO orders - placed requestId="7" id="1"
 * ```
 */
public class Slf4jBackend : LogBackend {
    private val target: ContextTarget

    /**
     * Creates a backend configured by the `io.akki.slf4j.context` setting.
     *
     * The setting is read once, when `akki-slf4j` is first used: changing the system property afterwards has no
     * effect. An unknown value is reported to stderr once, and every backend falls back to key-value pairs.
     */
    public constructor() : this(configuredContextTarget)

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
