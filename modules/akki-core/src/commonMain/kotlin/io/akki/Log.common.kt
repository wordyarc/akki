package io.akki

import io.akki.backend.LogBackend
import kotlin.reflect.KClass

/**
 * Creates loggers by class or by name.
 *
 * Unlike the [log] property, `Log` works without the compiler plugin and from Java:
 *
 * ```
 * private val log = Log.of<JobProcessor>()
 * private val history = Log.named("jobs.history")
 * ```
 *
 * Asking for the same class or name again returns the same logger. All functions are thread-safe.
 *
 * A logger can be created at any time, even before logging is configured: it looks for the backend when a record
 * is written, not when it is created. [LogBackend] explains how the backend is chosen. If there is none, records
 * at `INFO` and above go to stderr.
 *
 * The logger of a class is named by the class's Kotlin qualified name, for example `com.example.Outer.Inner`. On
 * the JVM, the setting `io.akki.loggerNameStyle=jvm-class` switches to JVM class names: `com.example.Outer$Inner`.
 */
public expect object Log {
    /**
     * Returns the logger of the given class.
     *
     * A class without a qualified name (a local class, an anonymous object, a lambda) shares the logger of the
     * class or file around it. A companion object and an enum entry share the logger of the class they belong to.
     */
    public fun of(kClass: KClass<*>): Logger

    /**
     * Returns the logger of [T]. Same as `Log.of(T::class)`.
     */
    public inline fun <reified T : Any> of(): Logger

    /**
     * Returns the logger with the given [name], for logs that do not belong to one class, such as an audit log.
     *
     * Loggers are never removed, so keep the set of names bounded: do not build names from user input or ids.
     *
     * @throws IllegalArgumentException if [name] is blank.
     */
    public fun named(name: String): Logger

    /**
     * Replaces the backend for the whole process until the returned installation is closed.
     *
     * All loggers switch to [backend] right away, including those created earlier. Closing the installation
     * restores the previous backend. A record that is being written at the moment of the switch may still go to
     * the old backend.
     *
     * Applications normally do not need this function: the backend is found automatically. In tests, prefer
     * `recordLogs` from `akki-test`, which captures the records of the current thread only and leaves the
     * process backend alone.
     */
    @DelicateAkkiApi
    public fun install(backend: LogBackend): BackendInstallation
}
