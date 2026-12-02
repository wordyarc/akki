package io.akki

/**
 * Marks API that changes logging for the whole process.
 *
 * Its effect is not limited to the calling code or thread and lasts until it is undone, so read the documentation
 * of the marked declaration before opting in.
 */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
)
@RequiresOptIn(
    level = RequiresOptIn.Level.WARNING,
    message = "This API changes process-wide akki state and requires careful lifecycle management.",
)
public annotation class DelicateAkkiApi

/**
 * Marks experimental API: it can change or be removed in any release.
 */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
)
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "This API is experimental: its shape can change, and it can be removed, in any release.",
)
public annotation class ExperimentalAkkiApi

/**
 * Marks API that akki modules use to talk to each other.
 *
 * It is public for technical reasons only. Do not use it outside akki: it can change or disappear in any release
 * without notice.
 */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
)
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "This API is shared between akki modules and can change without notice.",
)
public annotation class InternalAkkiApi
