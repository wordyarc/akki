@file:JvmName("LogContexts")

package io.akki

import java.util.concurrent.Callable

/**
 * Wraps [task] so that it runs in this context, whichever thread executes it.
 *
 * While the task runs, this context replaces the worker thread's own context, which is restored afterwards. From
 * Java: `LogContexts.wrap(context, task)`.
 */
public fun LogContext.wrap(task: Runnable): Runnable = Runnable { withLogContext(this) { task.run() } }

/**
 * Wraps [task] so that it runs in this context, whichever thread executes it.
 *
 * While the task runs, this context replaces the worker thread's own context, which is restored afterwards. From
 * Java: `LogContexts.wrap(context, task)`.
 */
public fun <T> LogContext.wrap(task: Callable<T>): Callable<T> = Callable { withLogContext(this) { task.call() } }
