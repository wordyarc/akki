package io.akki.test

import io.akki.Level
import io.akki.LogContext

/**
 * A log record captured by [recordLogs], [RecordingBackend] or [RecordingLogger].
 *
 * Records compare by value, so a test can assert on a whole record:
 *
 * ```
 * val records = recordLogs {
 *     withLogFields("requestId" to 7) {
 *         Log.named("orders").info("placed", fields = mapOf("id" to 1))
 *     }
 * }
 * val record = records.single()
 *
 * println(record.fields)  // Prints "{id=1}"
 * println(record.context) // Prints "LogContext(requestId=7)"
 *
 * val expected = LogRecord(
 *     "orders",
 *     Level.INFO,
 *     "placed",
 *     fields = mapOf("id" to 1),
 *     context = LogContext("requestId" to 7),
 * )
 * println(record == expected) // Prints "true"
 * ```
 *
 * Note that [cause] is equal only to the same exception instance, because exceptions do not compare by value.
 *
 * @property context the log context that was current on the logging thread when the record was written.
 */
public class LogRecord(
    public val loggerName: String,
    public val level: Level,
    public val message: String,
    public val cause: Throwable? = null,
    fields: Map<String, Any?> = emptyMap(),
    public val context: LogContext = LogContext.EMPTY,
) {
    /**
     * The record's own fields. Context fields are not included; they are in [context].
     */
    public val fields: Map<String, Any?> = fields.toMap()

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is LogRecord &&
                loggerName == other.loggerName &&
                level == other.level &&
                message == other.message &&
                cause == other.cause &&
                fields == other.fields &&
                context == other.context
            )

    override fun hashCode(): Int {
        var result = loggerName.hashCode()
        result = 31 * result + level.hashCode()
        result = 31 * result + message.hashCode()
        result = 31 * result + (cause?.hashCode() ?: 0)
        result = 31 * result + fields.hashCode()
        result = 31 * result + context.hashCode()
        return result
    }

    override fun toString(): String =
        "LogRecord(loggerName=$loggerName, level=$level, message=$message, cause=$cause, fields=$fields, context=$context)"
}
