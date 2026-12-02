package io.akki.test

import io.akki.Level
import io.akki.LogContext
import io.akki.Logger
import io.akki.backend.Sink
import io.akki.test.internal.LockFreeAppendList

/**
 * A thread-safe logger that keeps every record written to it in memory.
 *
 * Pass it to code that takes a [Logger] as a parameter. It works on its own, with no backend and no
 * [recordLogs]:
 *
 * ```
 * val logger = RecordingLogger(minLevel = Level.INFO)
 * Processor(logger).run(Job("nightly-report"))
 * assertEquals("started nightly-report", logger.records.single().message)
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
     * A snapshot of the records written so far, in order. Later records do not show up in a list you already
     * hold.
     */
    public val records: List<LogRecord>
        get() = recorded.toList()

    override fun sink(level: Level): Sink? = if (level >= minLevel) sinks[level.ordinal] else null

    override fun toString(): String = "RecordingLogger($name)"
}
