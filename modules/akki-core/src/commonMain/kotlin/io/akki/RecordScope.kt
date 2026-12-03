package io.akki

import kotlin.jvm.JvmSynthetic

/**
 * Adds a field to the record being written. Call it inside the message lambda of a [Logger] call.
 *
 * Unlike the `fields` argument, the value is computed only if the level is enabled. If the key is already set, by
 * the `fields` argument or by an earlier call, the new value wins:
 *
 * ```
 * log.info(fields = mapOf("attempt" to 1)) {
 *     field("attempt", 2)    // Replaces the value from the `fields` argument
 *     field("elapsedMs", 15)
 *     "retried"
 * }
 * // The record has the message "retried" and the fields {attempt=2, elapsedMs=15}
 * ```
 *
 * The map passed as the `fields` argument is never modified.
 *
 * A member function takes precedence over this one. In a class that declares its own `field(String, Any?)`, an
 * unqualified `field(...)` call resolves to the member, and the record gets no field:
 *
 * ```
 * class Form {
 *     fun field(name: String, value: Any?) {}
 *
 *     fun submit() {
 *         log.info { field("id", 1); "submitted" }         // WRONG: calls Form.field, the record has no fields
 *         log.info { io.akki.field("id", 1); "submitted" } // The record has the field id=1
 *     }
 * }
 * ```
 *
 * The compiler plugin reports such calls with the `RECORD_FIELD_SHADOWED` warning.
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
 * log.info { fields("attempt" to 2, "elapsedMs" to 15); "retried" }
 * // The record has the fields {attempt=2, elapsedMs=15}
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
 * The scope is not used directly: [field] and [fields] write to it. User code names it only as the context
 * parameter of a function that adds a reusable set of fields:
 *
 * ```
 * context(_: RecordScope)
 * fun attempt(number: Int, max: Int) {
 *     fields("attempt" to number, "attemptsLeft" to max - number)
 * }
 *
 * log.warn { attempt(2, max = 5); "retrying" }
 * // The record has the fields {attempt=2, attemptsLeft=3}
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
