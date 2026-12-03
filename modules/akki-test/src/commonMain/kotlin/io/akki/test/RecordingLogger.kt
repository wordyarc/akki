package io.akki.test

import io.akki.Level
import io.akki.LogContext
import io.akki.Logger
import io.akki.backend.Sink
import io.akki.test.internal.LockFreeAppendList

/**
 * A thread-safe logger that keeps every record written to it in memory.
 *
 * It can be passed to code that takes a [Logger] as a parameter. It needs neither a backend nor [recordLogs]:
 *
 * ```
 * class Greeter(private val log: Logger) {
 *     fun greet(name: String) = log.info("hello, $name")
 * }
 *
 * val logger = RecordingLogger(minLevel = Level.INFO)
 * Greeter(logger).greet("world")
 *
 * println(logger.records.single().message) // Prints "hello, world"
 * ```
 *
 * @param minLevel the lowest level to record. Lower levels are disabled.
 */
public class RecordingLogger(
    override val name: String = "recording",
    private val minLevel: Level = Level.TRACE,
) : Logger() {
    private val recorded: LockFreeAppendList<LogRecord> = LockFreeAppendList()

    private val sinks: Array<Sink> = Array(Level.entries.size) { ordinal ->
        val level = Level.entries[ordinal]
        Sink { message, cause, fields -> recorded.add(LogRecord(name, level, message, cause, fields, LogContext.current())) }
    }

    /**
     * A snapshot of the records written so far, in order. Records written later do not appear in a list returned
     * earlier.
     */
    public val records: List<LogRecord>
        get() = recorded.toList()

    override fun sink(level: Level): Sink? = if (level >= minLevel) sinks[level.ordinal] else null

    override fun toString(): String = "RecordingLogger($name)"
}
