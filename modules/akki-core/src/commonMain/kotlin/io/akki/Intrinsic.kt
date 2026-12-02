package io.akki

import io.akki.internal.CallSite
import io.akki.internal.akkiError
import kotlin.jvm.JvmSynthetic

/**
 * The logger of the enclosing class or file.
 *
 * There is nothing to declare: the akki compiler plugin resolves every use of `log` at compile time.
 *
 * ```
 * import io.akki.log
 *
 * class JobProcessor {
 *     fun run(job: Job) {
 *         log.info { "started ${job.id}" } // logger "com.example.JobProcessor"
 *     }
 * }
 * ```
 *
 * Which logger you get depends on where the code is written, not on the runtime class of `this`:
 *
 * - in a class or an object, the logger of that class, the same instance as [Log.of] returns for it;
 * - in a companion object or an enum entry, the logger of the class it belongs to;
 * - in a lambda, a local class or an anonymous object, the logger of the class or file around it;
 * - at the top level of `Jobs.kt`, the logger of the file, named `com.example.Jobs` by default.
 *
 * If subclasses should log under their own names, declare `protected val log = Log.of(javaClass)` in the base
 * class: a member takes precedence over this property.
 *
 * `log` needs the compiler plugin. Without it the code still compiles, but reading the property throws
 * [IllegalStateException]; use [Log.of] or [Log.named] instead. Not available from Java.
 */
@CallSite
public val log: Logger
    @JvmSynthetic get() = pluginNotApplied()

/**
 * Returns the logger of the enclosing class or file, the same one [log] refers to at this point in the code.
 *
 * Use it to keep the logger in a property. Whoever reads the property gets the logger of the class or file that
 * declares it, whereas [log] is resolved anew wherever it is used:
 *
 * ```
 * class Outer {
 *     private val journal = logger()
 *
 *     inner class Inner {
 *         fun run() {
 *             journal.info("goes to the logger of Outer")
 *             log.info("goes to the logger of Outer.Inner")
 *         }
 *     }
 * }
 * ```
 *
 * Like [log], it needs the compiler plugin and is not available from Java.
 *
 * @throws IllegalStateException if the calling code was compiled without the compiler plugin.
 */
@CallSite
@JvmSynthetic
public fun logger(): Logger = pluginNotApplied()

private fun pluginNotApplied(): Nothing = akkiError(
    "the compiler plugin is not applied to this source set, so 'log' and 'logger()' cannot resolve " +
        "a name. Apply the akki Gradle plugin, or use 'Log.of<T>()' or 'Log.named(\"...\")' instead.",
)
