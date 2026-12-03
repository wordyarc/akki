package io.akki.test

import io.akki.Level
import io.akki.LogContext
import io.akki.backend.LogBackend
import io.akki.backend.LoggerBinding
import io.akki.backend.Sink
import io.akki.test.internal.LockFreeAppendList

/**
 * A thread-safe backend that keeps every record it receives in memory.
 *
 * [recordLogs] uses it to capture one thread. To capture the whole process, for example when the code under test
 * logs from a thread pool, install it with [Log.install][io.akki.Log.install]:
 *
 * ```
 * val backend = RecordingBackend()
 * val log = Log.named("example")
 *
 * Log.install(backend).use {
 *     val threads = List(3) { number -> thread { log.info("from thread $number") } }
 *     threads.forEach { it.join() }
 * }
 * println(backend.records.size) // Prints "3"
 * ```
 *
 * @param minLevel the lowest level to record. Lower levels are disabled.
 */
public class RecordingBackend(
    private val minLevel: Level = Level.TRACE,
) : LogBackend {
    private val recorded: LockFreeAppendList<LogRecord> = LockFreeAppendList()

    /**
     * A snapshot of the records received so far, in order. Records written later do not appear in a list returned
     * earlier.
     */
    public val records: List<LogRecord>
        get() = recorded.toList()

    override fun bind(loggerName: String): LoggerBinding {
        val sinks = Array(Level.entries.size) { ordinal ->
            val level = Level.entries[ordinal]
            Sink { message, cause, fields ->
                recorded.add(LogRecord(loggerName, level, message, cause, fields, LogContext.current()))
            }
        }
        return LoggerBinding { level -> if (level >= minLevel) sinks[level.ordinal] else null }
    }

    override fun toString(): String = "RecordingBackend(minLevel=$minLevel, records=${records.size})"
}
