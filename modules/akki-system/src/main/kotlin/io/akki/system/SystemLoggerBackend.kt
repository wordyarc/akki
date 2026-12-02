package io.akki.system

import io.akki.Level
import io.akki.backend.LogBackend
import io.akki.backend.LoggerBinding
import io.akki.backend.Sink
import java.lang.System.Logger.Level as SystemLevel

/**
 * The backend that writes records through [System.Logger], the JDK's built-in logging facade.
 *
 * It needs nothing but the JDK, which by default forwards records to `java.util.logging`; levels and output are
 * configured there. akki picks this backend up automatically when `akki-system` is on the classpath. If another
 * backend is available as well, select this one with `io.akki.backend=io.akki.system.SystemLoggerBackend`.
 *
 * Logger names and levels map one to one (`WARN` becomes `WARNING`). [System.Logger] has no structured fields,
 * so the log context and the record's fields are appended to the message as `{key=value, ...}`, context first.
 * The message is passed as is, not as a format string. The reported source is the Kotlin code that logs.
 */
public class SystemLoggerBackend : LogBackend {
    override fun bind(loggerName: String): LoggerBinding = SystemLoggerBinding(System.getLogger(loggerName))

    override fun toString(): String = "SystemLoggerBackend"
}

private class SystemLoggerBinding(private val logger: System.Logger) : LoggerBinding {
    private val sinks: Array<Sink> = Array(LEVELS.size) { SystemLoggerSink(logger, LEVELS[it]) }

    override fun resolve(level: Level): Sink? =
        if (logger.isLoggable(LEVELS[level.ordinal])) sinks[level.ordinal] else null
}

private val LEVELS: Array<SystemLevel> = Array(Level.entries.size) { ordinal ->
    when (Level.entries[ordinal]) {
        Level.TRACE -> SystemLevel.TRACE
        Level.DEBUG -> SystemLevel.DEBUG
        Level.INFO -> SystemLevel.INFO
        Level.WARN -> SystemLevel.WARNING
        Level.ERROR -> SystemLevel.ERROR
    }
}
