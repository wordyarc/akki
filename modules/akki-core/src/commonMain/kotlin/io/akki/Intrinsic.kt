package io.akki

import io.akki.internal.CallSite
import io.akki.internal.akkiError
import kotlin.jvm.JvmSynthetic

/**
 * The logger of the enclosing class or file.
 *
 * No declaration is needed: the akki compiler plugin resolves every use of `log` at compile time, based on where
 * the code is written:
 *
 * ```
 * package com.example
 *
 * import io.akki.log
 *
 * class Outer {
 *     fun run() {
 *         log.info("in a class")                        // Logger "com.example.Outer"
 *         listOf(1).forEach { log.info("in a lambda") } // Logger "com.example.Outer"
 *     }
 *
 *     class Nested {
 *         fun run() = log.info("in a nested class")     // Logger "com.example.Outer.Nested"
 *     }
 *
 *     companion object {
 *         fun create() = log.info("in a companion")     // Logger "com.example.Outer"
 *     }
 * }
 *
 * fun main() = log.info("at the top level of Main.kt")  // Logger "com.example.Main"
 * ```
 *
 * In general, `log` is the logger of the nearest enclosing class or object, or of the file for top-level code. A
 * companion object, an enum entry, a local class, an anonymous object and a lambda have no logger of their own
 * and use the one around them. It is the same instance as [Log.of] returns for that class.
 *
 * The runtime class of `this` does not matter, so code in a base class logs under the name of the base class:
 *
 * ```
 * abstract class Base {
 *     fun start() = log.info("started") // Logger "com.example.Base", also when called on a subclass
 * }
 * ```
 *
 * To log under the name of the subclass, declare `protected val log = Log.of(javaClass)` in the base class: a
 * member takes precedence over this property.
 *
 * `log` requires the compiler plugin. Without it the code still compiles, but reading the property throws
 * [IllegalStateException]; [Log.of] and [Log.named] work without the plugin. `log` is not available from Java.
 */
@CallSite
public val log: Logger
    @JvmSynthetic get() = pluginNotApplied()

/**
 * Returns the logger of the enclosing class or file, the same one [log] refers to at this point in the code.
 *
 * Use it to keep the logger in a property. The property holds the logger of the class or file that declares it,
 * while [log] is resolved separately at each use:
 *
 * ```
 * class Outer {
 *     private val journal = logger()
 *
 *     inner class Inner {
 *         fun run() {
 *             journal.info("first") // Logger "com.example.Outer"
 *             log.info("second")    // Logger "com.example.Outer.Inner"
 *         }
 *     }
 * }
 * ```
 *
 * Like [log], this function requires the compiler plugin and is not available from Java.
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
