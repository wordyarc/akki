package io.akki.gradle

import org.gradle.api.Action
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Nested

/**
 * The lowest level the compiler plugin keeps in compiled code.
 *
 * Logging calls below it are removed from the bytecode, and no runtime configuration can restore them. A removed
 * call still evaluates its arguments, but not its message lambda, and `isEnabled` with a constant level below the
 * threshold compiles to `false`.
 */
public enum class MinLevel {
    /**
     * Keeps everything. Same as leaving the option unset.
     */
    TRACE,
    DEBUG,
    INFO,
    WARN,
    ERROR,

    /**
     * Removes every logging call.
     */
    OFF,
}

/**
 * How loggers of classes and files are named at run time. Names passed to `Log.named` are not affected.
 */
public enum class LoggerNameStyle {
    /**
     * Kotlin names: `com.example.Outer.Inner` for a nested class, `com.example.Jobs` for the file `Jobs.kt`.
     * The default.
     */
    SOURCE,

    /**
     * JVM class names: `com.example.Outer$Inner` and `com.example.JobsKt`.
     */
    JVM_CLASS,
}

/**
 * Where the `akki-slf4j` backend puts the log context and a record's fields.
 */
public enum class Slf4jContext {
    /**
     * SLF4J key-value pairs, printed by `%kvp` in a logback pattern. The default.
     */
    KEY_VALUE_PAIRS,

    /**
     * The SLF4J MDC, as strings, for `%X{key}` patterns.
     *
     * The values are in the MDC only while akki writes a record, so log lines that other code writes through
     * SLF4J do not get them.
     */
    MDC,
}

/**
 * The logging backend of a JVM application. It decides both which akki module the Gradle plugin adds to the
 * runtime classpath and which backend class akki uses at run time.
 *
 * Use one of the constants, or [fromClassName] for a custom backend.
 */
public class AkkiBackend private constructor(
    internal val className: String?,
    internal val module: String?,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is AkkiBackend && className == other.className && module == other.module)

    override fun hashCode(): Int = 31 * className.hashCode() + module.hashCode()

    override fun toString(): String = "AkkiBackend(${className ?: "none"})"

    public companion object {
        /**
         * SLF4J 2: adds `akki-slf4j` and selects its backend.
         */
        @JvmField
        public val SLF4J: AkkiBackend = AkkiBackend("io.akki.slf4j.Slf4jBackend", "akki-slf4j")

        /**
         * `System.Logger`: adds `akki-system` and selects its backend.
         */
        @JvmField
        public val SYSTEM_LOGGER: AkkiBackend = AkkiBackend("io.akki.system.SystemLoggerBackend", "akki-system")

        /**
         * Adds no module and selects nothing: akki chooses at run time among the backends on the classpath.
         *
         * It is intended for libraries, which should leave the choice to the application.
         */
        @JvmField
        public val NONE: AkkiBackend = AkkiBackend(null, null)

        private val builtIn: List<AkkiBackend> = listOf(SLF4J, SYSTEM_LOGGER)

        /**
         * Returns a backend that selects a custom `LogBackend` implementation by its class name.
         *
         * The plugin adds no module for it, so the class must come from the project's dependencies. It must also
         * be registered through `ServiceLoader` as a provider of `io.akki.backend.LogBackend`: akki looks the
         * name up among registered backends. For the class name of an akki backend, the function returns
         * [SLF4J] or [SYSTEM_LOGGER].
         *
         * @throws IllegalArgumentException if [className] is not a valid class name, for example `akki-slf4j`.
         */
        @JvmStatic
        public fun fromClassName(className: String): AkkiBackend {
            require(className.isClassName()) {
                "akki: '$className' is not a class name: expected the class name of a LogBackend, " +
                    "for example com.example.TenantBackend"
            }
            return builtIn.firstOrNull { it.className == className } ?: AkkiBackend(className, null)
        }

        private fun String.isClassName(): Boolean = split('.').all { segment ->
            segment.isNotEmpty() && segment.first().isJavaIdentifierStart() && segment.all { it.isJavaIdentifierPart() }
        }
    }
}

/**
 * Options of the akki compiler plugin. They affect the generated code.
 */
public abstract class AkkiCompilerOptions {

    /**
     * The lowest level to keep in compiled code. Not set by default: everything is kept.
     *
     * With any level above [MinLevel.TRACE], each compilation prints a notice that records are being removed.
     */
    public abstract val minLevel: Property<MinLevel>
}

/**
 * Settings of the `akki-slf4j` backend.
 */
public abstract class AkkiSlf4jOptions {

    /**
     * Where the backend puts the log context and a record's fields. Defaults to [Slf4jContext.KEY_VALUE_PAIRS].
     *
     * Setting it together with `backend = AkkiBackend.SYSTEM_LOGGER` fails the build.
     */
    public abstract val context: Property<Slf4jContext>
}

/**
 * Runtime settings of akki on the JVM.
 *
 * Configured settings are written to `META-INF/akki.properties` in the main source set's resources and ship with
 * the compiled classes. They then apply to every application that has those classes on its classpath, so they
 * are intended for applications. A library should leave them unset, or at most set [backend] to
 * [AkkiBackend.NONE]. At run time, a JVM system property with the same name overrides the resource.
 */
public abstract class AkkiJvmOptions {

    /**
     * How loggers of classes and files are named (`io.akki.loggerNameStyle`). Defaults to
     * [LoggerNameStyle.SOURCE].
     */
    public abstract val loggerNameStyle: Property<LoggerNameStyle>

    /**
     * The application's backend: which akki module goes on the runtime classpath, and which backend class akki
     * selects (`io.akki.backend`).
     *
     * When not set, the plugin adds `akki-slf4j` but selects nothing. akki then decides at run time and prefers
     * a `LogBackend` registered by the application over `akki-slf4j`.
     */
    public abstract val backend: Property<AkkiBackend>

    /**
     * Settings of the `akki-slf4j` backend.
     */
    @get:Nested
    public abstract val slf4j: AkkiSlf4jOptions

    /**
     * Configures the `akki-slf4j` backend.
     */
    public fun slf4j(action: Action<AkkiSlf4jOptions>) {
        action.execute(slf4j)
    }
}

/**
 * The `akki { }` block that the akki Gradle plugin adds to a project. Every setting is optional.
 *
 * ```
 * akki {
 *     compilerOptions {
 *         minLevel = MinLevel.INFO                    // Removes trace and debug calls from the bytecode
 *     }
 *     jvm {
 *         backend = AkkiBackend.SYSTEM_LOGGER         // Adds akki-system instead of akki-slf4j
 *         loggerNameStyle = LoggerNameStyle.JVM_CLASS // Names loggers com.example.Outer$Inner, not Outer.Inner
 *     }
 * }
 * ```
 */
public abstract class AkkiExtension {

    /**
     * Compiler plugin options. They affect the generated code.
     */
    @get:Nested
    public abstract val compilerOptions: AkkiCompilerOptions

    /**
     * JVM runtime settings. They ship with the compiled classes.
     */
    @get:Nested
    public abstract val jvm: AkkiJvmOptions

    /**
     * Configures the compiler plugin options.
     */
    public fun compilerOptions(action: Action<AkkiCompilerOptions>) {
        action.execute(compilerOptions)
    }

    /**
     * Configures the JVM runtime settings.
     */
    public fun jvm(action: Action<AkkiJvmOptions>) {
        action.execute(jvm)
    }
}
