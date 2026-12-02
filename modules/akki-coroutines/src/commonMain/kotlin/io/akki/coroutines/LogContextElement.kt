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
 * runBlocking(LogContext.current().asContextElement()) { ... }          // bring the thread's context along
 * launch(Dispatchers.IO + LogContext.EMPTY.asContextElement()) { ... }  // start with no context
 * ```
 *
 * The coroutine gets exactly this context: nothing is merged in from the thread or from an outer element. To add
 * fields to the context of the running coroutine, use [withLogFields].
 *
 * Do not use [LogContext.enter] in such a coroutine: the entry is lost at the next suspension, and closing it
 * afterwards throws.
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
 * withLogFields("jobId" to job.id) {
 *     withContext(Dispatchers.IO) { log.info { "started" } } // carries jobId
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
