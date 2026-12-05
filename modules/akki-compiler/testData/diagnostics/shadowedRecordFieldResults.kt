// RENDER_DIAGNOSTICS_FULL_TEXT
package fixture

import io.akki.Logger

class Form(private val logger: Logger) {
    fun field(key: String, value: Any?): String = "$key=$value"

    fun fields(fields: Map<String, Any?>): String = fields.toString()

    fun used(condition: Boolean) {
        logger.info { field("id", 1) }
        logger.info { if (condition) field("id", 1) else field("id", 2) }
        logger.info { when { condition -> fields(mapOf("id" to 1)); else -> "none" } }
        logger.info { try { field("id", 1) } catch (_: Exception) { field("id", 2) } }
        logger.info { run { field("id", 1) } }
        logger.info {
            val text = if (condition) field("id", 1) else "none"
            text
        }
        logger.info {
            if (condition) {
                <!RECORD_FIELD_SHADOWED!>field<!>("discarded", 1)
                field("id", 1)
            } else {
                "none"
            }
        }
    }

    fun discarded(condition: Boolean) {
        logger.info {
            if (condition) <!RECORD_FIELD_SHADOWED!>field<!>("id", 1) else <!RECORD_FIELD_SHADOWED!>field<!>("id", 2)
            "message"
        }
        logger.info {
            when {
                condition -> <!RECORD_FIELD_SHADOWED!>fields<!>(mapOf("id" to 1))
                else -> <!RECORD_FIELD_SHADOWED!>fields<!>(mapOf("id" to 2))
            }
            "message"
        }
        logger.info {
            try { <!RECORD_FIELD_SHADOWED!>field<!>("id", 1) } catch (_: Exception) { <!RECORD_FIELD_SHADOWED!>field<!>("id", 2) }
            "message"
        }
        logger.info {
            try { "message" } finally { <!RECORD_FIELD_SHADOWED!>field<!>("id", 1) }
        }
        logger.info {
            while (condition) { <!RECORD_FIELD_SHADOWED!>field<!>("id", 1) }
            "message"
        }
    }
}

class Condition(private val logger: Logger) {
    fun field(key: String, value: Any?): Boolean = false

    fun used() {
        logger.info {
            while (field("continue", false)) {}
            if (field("accepted", true)) "accepted" else "rejected"
        }
    }
}
