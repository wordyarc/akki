package io.akki

/**
 * The severity of a log record.
 *
 * Levels are declared in order of increasing severity, so they can be compared: `level >= Level.WARN` matches
 * [WARN] and [ERROR].
 */
public enum class Level {
    TRACE,
    DEBUG,
    INFO,
    WARN,
    ERROR,
}
