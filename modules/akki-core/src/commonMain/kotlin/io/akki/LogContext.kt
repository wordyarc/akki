@file:OptIn(ExperimentalContracts::class, ExperimentalAtomicApi::class)

package io.akki

import io.akki.internal.contextEntries
import io.akki.internal.exit
import io.akki.internal.plusFields
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic
import kotlin.jvm.JvmSynthetic

private val anyContextEntered = AtomicBoolean(false)

/**
 * Runs [block] with [context] as the current thread's log context and returns the block's result.
 *
 * [context] replaces the current context instead of merging with it, so
 * `withLogContext(LogContext.EMPTY) { ... }` runs the block with no context at all. To add fields on top of the
 * current context, use [withLogFields]. The previous context is restored when the block finishes, even if it
 * throws.
 *
 * A context belongs to its thread. The block cannot suspend, and threads or coroutines started inside it do not
 * inherit the context: hand it over with [wrap], or with `asContextElement` from `akki-coroutines`.
 */
public inline fun <T> withLogContext(context: LogContext, crossinline block: () -> T): T {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    return context.enter().use { block() }
}

/**
 * Runs [block] with [fields] added to the current thread's log context and returns the block's result.
 *
 * Every record the block writes on this thread carries the fields. They are merged into the current context; if
 * a key is already there, the new value wins.
 *
 * ```
 * withLogFields("requestId" to request.id, "tenant" to tenant) {
 *     log.info { "accepted" }                                 // requestId, tenant
 *     withLogFields("step" to "validate") { log.debug("ok") } // requestId, tenant, step
 * }
 * ```
 *
 * The previous context is restored when the block finishes, even if it throws. The block cannot suspend; in
 * coroutines use `withLogFields` from `akki-coroutines`.
 *
 * @throws IllegalArgumentException if a key is blank. The block is not run.
 */
public inline fun <T> withLogFields(vararg fields: Pair<String, Any?>, crossinline block: () -> T): T {
    contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
    return withLogContext(LogContext.current().plusFields(fields), block)
}

/**
 * Wraps [task] so that it runs in this context, whichever thread calls it.
 *
 * A new thread starts with an empty context. To carry the current one into a thread pool, capture it when you
 * submit the task:
 *
 * ```
 * executor.submit(LogContext.current().wrap { handle(request) })
 * ```
 *
 * While the task runs, this context replaces the worker thread's own context, which is restored afterwards.
 */
@JvmSynthetic
public fun <T> LogContext.wrap(task: () -> T): () -> T = { withLogContext(this) { task() } }

/**
 * Fields attached to every record written on a thread, such as a request id.
 *
 * ```
 * withLogFields("requestId" to request.id) {
 *     log.info { "accepted" } // carries requestId
 * }
 * ```
 *
 * A context is an immutable value: [plus] and [minus] return new contexts, two contexts with equal fields are
 * equal, and an instance is safe to share between threads. It does nothing until it is made current on a thread
 * with [withLogContext], [withLogFields] or [enter]; [current] returns the context in effect.
 *
 * The context stays separate from a record's own fields. The backends that ship with akki write context fields
 * first, and a record field overrides a context field with the same key.
 *
 * @property fields the fields in the order they were added. The map is read-only.
 */
public class LogContext internal constructor(public val fields: Map<String, Any?>, validated: Boolean) {
    init {
        if (!validated) fields.keys.forEach(::checkLogContextKey)
    }

    /**
     * Creates a context from a copy of [fields].
     *
     * @throws IllegalArgumentException if a key is blank.
     */
    public constructor(fields: Map<String, Any?>) : this(buildMap<String, Any?> { putAll(fields) }, false)

    /**
     * Creates a context from the given [fields].
     *
     * @throws IllegalArgumentException if a key is blank.
     */
    public constructor(vararg fields: Pair<String, Any?>) : this(buildMap<String, Any?> { putAll(fields) }, false)

    /**
     * Returns the value of the field [key], or `null` if there is no such field.
     *
     * A field's value can itself be `null`; use [contains] to tell the two cases apart.
     */
    public operator fun get(key: String): Any? = fields[key]

    /**
     * Returns `true` if this context has the field [key], even if its value is `null`.
     */
    public operator fun contains(key: String): Boolean = key in fields

    /**
     * Returns a context with the fields of both. If both have a key, the value from [other] wins.
     */
    public operator fun plus(other: LogContext): LogContext = when {
        other.fields.isEmpty() -> this
        fields.isEmpty() -> other
        else -> LogContext(buildMap { putAll(fields); putAll(other.fields) }, true)
    }

    /**
     * Returns a context with [field] added, replacing an existing field with the same key.
     *
     * @throws IllegalArgumentException if the key is blank.
     */
    public operator fun plus(field: Pair<String, Any?>): LogContext {
        checkLogContextKey(field.first)
        return LogContext(buildMap { putAll(fields); put(field.first, field.second) }, true)
    }

    /**
     * Returns a context without the field [key], or this context if it has no such field.
     */
    public operator fun minus(key: String): LogContext =
        if (key in fields) LogContext(buildMap { putAll(fields); remove(key) }, true) else this

    /**
     * Makes this context current on the calling thread until the returned entry is closed.
     *
     * Like [withLogContext], it replaces the current context. Prefer [withLogContext], which closes the entry for
     * you; use `enter` where a block does not fit, such as a Java try-with-resources statement. Close entries on
     * the thread that opened them, innermost first.
     */
    public fun enter(): Entry = Entry(this, contextEntries.get()).also(contextEntries::set)

    override fun equals(other: Any?): Boolean = this === other || (other is LogContext && fields == other.fields)

    override fun hashCode(): Int = fields.hashCode()

    override fun toString(): String =
        fields.entries.joinToString(prefix = "LogContext(", postfix = ")") { (key, value) -> "$key=$value" }

    /**
     * A context made current on a thread by [enter]. Closing it restores the previous context.
     */
    public class Entry internal constructor(
        internal val context: LogContext,
        private val previous: Entry?,
    ) : AutoCloseable {
        private var closed = false

        init {
            if (!anyContextEntered.load()) anyContextEntered.store(true)
        }

        /**
         * Restores the context that was current before this entry.
         *
         * Closing an already closed entry does nothing.
         *
         * @throws IllegalStateException if called on another thread or while an inner entry is still open. The
         * entry stays open.
         */
        override fun close() {
            if (closed) return
            contextEntries.exit(this, previous, "context")
            closed = true
        }

        override fun toString(): String = "LogContext.Entry($context)"
    }

    public companion object {
        /**
         * A context with no fields: what [current] returns on a thread where no context was entered.
         *
         * Use it to hide the current context: `withLogContext(LogContext.EMPTY) { ... }`.
         */
        @JvmField
        public val EMPTY: LogContext = LogContext(emptyMap(), true)

        /**
         * Returns the current thread's context, or [EMPTY] if there is none.
         *
         * A backend calls this while writing a record to get the record's context.
         */
        @JvmStatic
        public fun current(): LogContext =
            if (anyContextEntered.load()) contextEntries.get()?.context ?: EMPTY else EMPTY
    }
}

internal fun checkLogContextKey(key: String) {
    require(key.isNotBlank()) { "akki: a log context key must not be blank: every backend writes it as a field name" }
}
