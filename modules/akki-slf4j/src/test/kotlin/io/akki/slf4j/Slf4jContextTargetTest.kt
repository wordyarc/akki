package io.akki.slf4j

import ch.qos.logback.classic.Level as LogbackLevel
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.akki.DelicateAkkiApi
import io.akki.Log
import io.akki.withLogFields
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.slf4j.LoggerFactory
import org.slf4j.MDC

@OptIn(DelicateAkkiApi::class)
class Slf4jContextTargetTest {
    private lateinit var appender: MdcCapturingAppender

    @BeforeTest
    fun configure() {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        context.reset()
        appender = MdcCapturingAppender().apply { start() }
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).apply {
            level = LogbackLevel.TRACE
            addAppender(appender)
        }
    }

    @AfterTest
    fun clearMdc() {
        MDC.clear()
    }

    @Test
    fun `the mdc target writes the context and the fields to MDC instead of key value pairs`() {
        MDC.put("traceId", "t-1")
        MDC.put("tenant", "before")

        withTarget(ContextTarget.MDC) {
            withLogFields("requestId" to 7, "tenant" to "acme") {
                Log.named("mdc").info("record", fields = mapOf("orderId" to 42, "tenant" to "other", "user" to null))
            }
        }

        val event = appender.list.single()
        assertEquals(
            mapOf("traceId" to "t-1", "requestId" to "7", "orderId" to "42", "tenant" to "other", "user" to "null"),
            event.mdcPropertyMap,
        )
        assertNull(event.keyValuePairs)
        assertEquals(mapOf("traceId" to "t-1", "tenant" to "before"), MDC.getCopyOfContextMap())
    }

    @Test
    fun `the mdc target leaves MDC untouched for a record without context and fields`() {
        withTarget(ContextTarget.MDC) { Log.named("mdc.plain").info("record") }

        assertEquals(emptyMap<String, String>(), appender.list.single().mdcPropertyMap)
        assertNull(MDC.getCopyOfContextMap())
    }

    @Test
    fun `the mdc target restores keys whose previous values were null`() {
        MDC.put("requestId", null)
        MDC.put("tenant", null)
        MDC.put("traceId", "t-1")
        val previous = MDC.getCopyOfContextMap()

        withTarget(ContextTarget.MDC) {
            withLogFields("requestId" to 7) {
                Log.named("mdc.null").info("record", fields = mapOf("tenant" to "acme", "orderId" to 42))
            }
        }

        assertEquals(
            mapOf("requestId" to "7", "tenant" to "acme", "traceId" to "t-1", "orderId" to "42"),
            appender.list.single().mdcPropertyMap,
        )
        assertEquals(previous, MDC.getCopyOfContextMap())
    }

    @Test
    fun `the mdc target restores null values when a field fails to render`() {
        MDC.put("requestId", null)
        val previous = MDC.getCopyOfContextMap()
        val broken = object {
            override fun toString(): String = error("broken field")
        }

        withTarget(ContextTarget.MDC) {
            withLogFields("requestId" to 7) {
                assertFailsWith<IllegalStateException> {
                    Log.named("mdc.null.failure").info("record", fields = mapOf("broken" to broken))
                }
            }
        }

        assertEquals(emptyList(), appender.list)
        assertEquals(previous, MDC.getCopyOfContextMap())
    }

    @Test
    fun `the default target leaves MDC alone`() {
        withTarget(ContextTarget.KEY_VALUE_PAIRS) {
            withLogFields("requestId" to 7) { Log.named("kvp").info("record") }
        }

        val event = appender.list.single()
        assertEquals(emptyMap<String, String>(), event.mdcPropertyMap)
        assertEquals(listOf("requestId" to 7), event.keyValuePairs.map { it.key to it.value })
    }

    private fun withTarget(target: ContextTarget, block: () -> Unit) {
        Log.install(Slf4jBackend(target)).use { block() }
    }
}

private class MdcCapturingAppender : ListAppender<ILoggingEvent>() {
    override fun append(event: ILoggingEvent) {
        event.prepareForDeferredProcessing()
        super.append(event)
    }
}
