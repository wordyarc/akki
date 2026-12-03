@file:OptIn(InternalAkkiApi::class)

package io.akki.coroutines

import io.akki.InternalAkkiApi
import io.akki.LogContext
import io.akki.internal.detachedEntry
import io.akki.internal.exchangeCurrentContextEntry
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.withContext

/**
 * Returns a coroutine context element that keeps this log context attached to a coroutine.
 *
 * The context is made current whenever the coroutine runs on a thread and removed when it suspends, so it follows
 * the coroutine across dispatchers. Child coroutines inherit it.
 *
 * ```
 * val context = LogContext("requestId" to 7)
 *
 * runBlocking(context.asContextElement()) {
 *     println(LogContext.current())         // Prints "LogContext(requestId=7)"
 *     withContext(Dispatchers.Default) {
 *         println(LogContext.current())     // Prints "LogContext(requestId=7)", but it's on another thread
 *     }
 *     launch(LogContext.EMPTY.asContextElement()) {
 *         println(LogContext.current())     // Prints "LogContext()": this coroutine runs without the context
 *     }
 * }
 * println(LogContext.current())             // Prints "LogContext()"
 * ```
 *
 * Without the element, a context stays on the thread where it was made current:
 *
 * ```
 * withLogContext(context) {
 *     runBlocking {
 *         println(LogContext.current())     // Prints "LogContext(requestId=7)": still the same thread
 *         withContext(Dispatchers.Default) {
 *             println(LogContext.current()) // Prints "LogContext()": the context did not follow the coroutine
 *         }
 *     }
 * }
 * ```
 *
 * To fix this, use `runBlocking(LogContext.current().asContextElement())`.
 *
 * The coroutine gets exactly this context: nothing is merged in from the thread or from an outer element. To add
 * fields to the context of the running coroutine, use [withLogFields].
 *
 * Do not use [LogContext.enter] in such a coroutine. The entry is lost at the next suspension, and closing it
 * afterwards throws:
 *
 * ```
 * runBlocking(LogContext("a" to 1).asContextElement()) {
 *     val entry = LogContext("b" to 2).enter() // WRONG: an entry belongs to a thread, not to a coroutine
 *     println(LogContext.current())            // Prints "LogContext(b=2)"
 *     yield()
 *     println(LogContext.current())            // Prints "LogContext(a=1)": the entry is gone
 *     entry.close()                            // Throws IllegalStateException
 * }
 * ```
 */
public fun LogContext.asContextElement(): CoroutineContext.Element = LogContextElement(this)

/**
 * Runs [block] with [fields] added to the current log context and returns the block's result.
 *
 * This is the suspending counterpart of [io.akki.withLogFields]. The fields stay with the coroutine across
 * suspension points and dispatchers, and child coroutines inherit them. If a key is already in the current
 * context, the new value wins.
 *
 * ```
 * runBlocking {
 *     withLogFields("requestId" to 7) {
 *         withContext(Dispatchers.Default) {
 *             println(LogContext.current()) // Prints "LogContext(requestId=7)"
 *         }
 *         withLogFields("step" to "validate") {
 *             println(LogContext.current()) // Prints "LogContext(requestId=7, step=validate)"
 *         }
 *     }
 *     println(LogContext.current())         // Prints "LogContext()"
 * }
 * ```
 *
 * @throws IllegalArgumentException if a key is blank.
 */
public suspend fun <T> withLogFields(vararg fields: Pair<String, Any?>, block: suspend CoroutineScope.() -> T): T =
    withContext((LogContext.current() + LogContext(*fields)).asContextElement(), block)

private class LogContextElement(private val logContext: LogContext) :
    ThreadContextElement<LogContext.Entry?>,
    AbstractCoroutineContextElement(LogContextElement) {
    private val entry = logContext.detachedEntry()

    override fun updateThreadContext(context: CoroutineContext): LogContext.Entry? = exchangeCurrentContextEntry(entry)

    override fun restoreThreadContext(context: CoroutineContext, oldState: LogContext.Entry?) {
        exchangeCurrentContextEntry(oldState)
    }

    override fun toString(): String = "LogContextElement($logContext)"

    companion object Key : CoroutineContext.Key<LogContextElement>
}
