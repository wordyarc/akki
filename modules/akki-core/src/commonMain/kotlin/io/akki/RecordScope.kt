package io.akki

import kotlin.jvm.JvmSynthetic

/**
 * Adds a field to the record being written. Call it inside the message lambda of a [Logger] call.
 *
 * Unlike the `fields` argument, the value is computed only if the level is enabled:
 *
 * ```
 * log.debug { field("queue", queue.dump()); "polled" }
 * ```
 *
 * If the key is already set, by the `fields` argument or by an earlier call, the new value wins. The map passed
 * as the `fields` argument is never modified.
 *
 * Watch out for name clashes. In a class that has its own `field(String, Any?)` function, a plain `field(...)`
 * call goes to that function, and the record silently gets nothing. Write `io.akki.field(...)` there. The
 * compiler plugin reports such calls with the `RECORD_FIELD_SHADOWED` warning.
 */
@ExperimentalAkkiApi
@JvmSynthetic
context(scope: RecordScope)
public fun field(key: String, value: Any?) {
    scope.put(key, value)
}

/**
 * Adds several fields to the record being written. Same as calling [field] for each pair, in order.
 *
 * ```
 * log.debug { fields("jobId" to job.id, "queue" to queue.dump()); "polled" }
 * ```
 */
@ExperimentalAkkiApi
@JvmSynthetic
context(scope: RecordScope)
public fun fields(vararg fields: Pair<String, Any?>) {
    for ((key, value) in fields) scope.put(key, value)
}

/**
 * Adds every entry of [fields] to the record being written. Same as calling [field] for each entry, in the map's
 * iteration order.
 */
@ExperimentalAkkiApi
@JvmSynthetic
context(scope: RecordScope)
public fun fields(fields: Map<String, Any?>) {
    for ((key, value) in fields) scope.put(key, value)
}

/**
 * The record being written by a [Logger] call, available as a context parameter inside its message lambda.
 *
 * You do not use the scope directly: [field] and [fields] write to it. Name it in your own code only to move a
 * reusable set of fields into a function:
 *
 * ```
 * context(_: RecordScope)
 * fun requestFields(request: Request) {
 *     fields("requestId" to request.id, "tenant" to request.tenant)
 * }
 *
 * log.info { requestFields(request); "accepted" }
 * ```
 *
 * A scope belongs to a single record and is not thread-safe. In Java the scope is the lambda's parameter and can
 * be ignored, `log.info(record -> "message")`; pass fields through the `fields` argument there.
 */
public class RecordScope @PublishedApi internal constructor(private val initial: Map<String, Any?>) {
    private var written: MutableMap<String, Any?>? = null

    @PublishedApi
    internal val fields: Map<String, Any?>
        get() = written ?: initial

    internal fun put(key: String, value: Any?) {
        val fields = written ?: LinkedHashMap(initial).also { written = it }
        fields[key] = value
    }

    override fun toString(): String =
        fields.entries.joinToString(prefix = "RecordScope(", postfix = ")") { (key, value) -> "$key=$value" }
}
