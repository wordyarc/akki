package io.akki

import io.akki.backend.LogBackend
import io.akki.backend.LoggerBinding
import io.akki.backend.Sink
import io.akki.testing.captureStderr
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@OptIn(DelicateAkkiApi::class)
class JvmBackendReleaseTest {
    @Test
    fun `close releases a cached backend without another lookup`(): Unit = releasedAfterClose(Failure.NONE)

    @Test
    fun `close releases a failed bind and its report marker`(): Unit = releasedAfterClose(Failure.BIND)

    @Test
    fun `close releases a failed resolve and its report marker`(): Unit = releasedAfterClose(Failure.RESOLVE)

    @Test
    fun `close releases a backend whose bind completes after closing`(): Unit = releasedAfterLateCall(Failure.NONE)

    @Test
    fun `close releases a backend whose bind fails after closing`(): Unit = releasedAfterLateCall(Failure.BIND)

    @Test
    fun `close releases a backend whose bind loses linkage after closing`(): Unit =
        releasedAfterLateCall(Failure.LINKAGE_BIND)

    @Test
    fun `close releases a backend whose resolve fails after closing`(): Unit = releasedAfterLateCall(Failure.RESOLVE)

    @Test
    fun `close releases a backend whose resolve loses linkage after closing`(): Unit =
        releasedAfterLateCall(Failure.LINKAGE_RESOLVE)

    private fun releasedAfterClose(failure: Failure) {
        val collected = ReferenceQueue<LogBackend>()
        val reference = cachedBackend(failure, collected)
        assertReleased(reference, collected)
    }

    private fun releasedAfterLateCall(failure: Failure) {
        val collected = ReferenceQueue<LogBackend>()
        val reference = lateBackend(failure, collected)
        assertReleased(reference, collected)
    }

    private fun assertReleased(reference: WeakReference<LogBackend>, collected: ReferenceQueue<LogBackend>) {
        val started = TimeSource.Monotonic.markNow()
        var released = collected.poll()
        while (released == null && started.elapsedNow() < 10.seconds) {
            System.gc()
            released = collected.remove(100)
        }
        assertSame(reference, released, "the closed backend is still reachable")
    }

    private fun cachedBackend(failure: Failure, collected: ReferenceQueue<LogBackend>): WeakReference<LogBackend> {
        val backend = TemporaryBackend(failure)
        val reference = WeakReference<LogBackend>(backend, collected)
        captureStderr {
            Log.install(backend).use { Log.named("release.$failure").info("temporary") }
        }
        return reference
    }

    private fun lateBackend(failure: Failure, collected: ReferenceQueue<LogBackend>): WeakReference<LogBackend> {
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val delegate = TemporaryBackend(failure)
        val backend = LogBackend { name ->
            if (failure != Failure.RESOLVE && failure != Failure.LINKAGE_RESOLVE) {
                entered.countDown()
                check(released.await(10, SECONDS))
            }
            val binding = delegate.bind(name)
            LoggerBinding { level ->
                if (failure == Failure.RESOLVE || failure == Failure.LINKAGE_RESOLVE) {
                    entered.countDown()
                    check(released.await(10, SECONDS))
                }
                binding.resolve(level)
            }
        }
        val reference = WeakReference(backend, collected)
        val executor = Executors.newSingleThreadExecutor()
        try {
            captureStderr {
                Log.install(backend).use { installation ->
                    val task = executor.submit { Log.named("release.late.$failure").info("in flight") }
                    try {
                        assertTrue(entered.await(10, SECONDS), "backend did not reach the pause")
                        installation.close()
                    } finally {
                        released.countDown()
                    }
                    task.get(10, SECONDS)
                }
            }
        } finally {
            released.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(10, SECONDS), "backend task did not finish")
        }
        return reference
    }

    private enum class Failure {
        NONE,
        BIND,
        RESOLVE,
        LINKAGE_BIND,
        LINKAGE_RESOLVE,
    }

    private class TemporaryBackend(private val failure: Failure) : LogBackend {
        override fun bind(loggerName: String): LoggerBinding {
            check(failure != Failure.BIND) { "failed bind" }
            if (failure == Failure.LINKAGE_BIND) throw LinkageError("failed bind")
            return LoggerBinding {
                check(failure != Failure.RESOLVE) { "failed resolve" }
                if (failure == Failure.LINKAGE_RESOLVE) throw LinkageError("failed resolve")
                Sink { _, _, _ -> }
            }
        }
    }
}
