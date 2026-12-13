package com.safestitch.business.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// ========================================================================
// JSON HELPERS START
// Reading and building the data sent to and from the server.
// ========================================================================

/**
 * The API returns plain JSON. Screens read it through these small helpers instead of a
 * data class per response, so a new field on the server never breaks an older app.
 */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

fun parseJson(text: String): JsonElement = if (text.isBlank()) JsonNull else AppJson.parseToJsonElement(text)

private fun JsonElement?.prim(): JsonPrimitive? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }

fun JsonObject.str(key: String): String = this[key].prim()?.contentOrNull ?: ""

fun JsonObject.strOrNull(key: String): String? = this[key].prim()?.contentOrNull

fun JsonObject.int(key: String): Int = this[key].prim()?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0

fun JsonObject.intOrNull(key: String): Int? = this[key].prim()?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

fun JsonObject.long(key: String): Long = this[key].prim()?.longOrNull ?: 0L

fun JsonObject.longOrNull(key: String): Long? = this[key].prim()?.longOrNull

fun JsonObject.bool(key: String): Boolean = this[key].prim()?.booleanOrNull ?: false

fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())

fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray) ?: emptyList()

fun JsonObject.objs(key: String): List<JsonObject> = arr(key).filterIsInstance<JsonObject>()

fun JsonObject.strings(key: String): List<String> = arr(key).mapNotNull { it.prim()?.contentOrNull }

fun JsonObject.has(key: String): Boolean = this[key] != null && this[key] !is JsonNull

fun JsonElement.asObj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

fun JsonElement.asObjs(): List<JsonObject> = (this as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()

/** Display text of a JSON value (numbers and strings exactly as the server wrote them). */
fun JsonElement?.text(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> contentOrNull ?: ""
    else -> toString()
}

/** The display name in a {id, username, name} block. */
fun JsonObject.person(key: String): String = objOrNull(key)?.let { it.str("name").ifEmpty { it.str("username") } } ?: ""

/** Builds a request body: values may be String, Number, Boolean, null, List, Map or JsonElement. */
fun body(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((k, v) in pairs) put(k, toJson(v))
}

fun toJson(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> buildJsonObject { v.forEach { (k, value) -> put(k.toString(), toJson(value)) } }
    is Iterable<*> -> buildJsonArray { v.forEach { add(toJson(it)) } }
    else -> JsonPrimitive(v.toString())
}

/**
 * A copy of [obj] with the value at a dotted path set. "items.2.photo" walks objects and
 * array indices; a final "[]" segment appends to an array. The outbox uses this to put the
 * ids of files it has just uploaded into the request it is about to send.
 */
fun setPath(obj: JsonElement, path: List<String>, value: JsonElement): JsonElement {
    if (path.isEmpty()) return value
    val head = path.first()
    val rest = path.drop(1)
    return when {
        head == "[]" -> JsonArray(((obj as? JsonArray) ?: JsonArray(emptyList())) + value)
        obj is JsonArray -> {
            val i = head.toInt()
            JsonArray(obj.mapIndexed { idx, e -> if (idx == i) setPath(e, rest, value) else e })
        }
        else -> {
            val o = obj as? JsonObject ?: JsonObject(emptyMap())
            val child = o[head] ?: if (rest.firstOrNull() == "[]") JsonArray(emptyList()) else JsonObject(emptyMap())
            JsonObject(o + (head to setPath(child, rest, value)))
        }
    }
}

fun setPath(obj: JsonElement, dotted: String, value: JsonElement): JsonElement = setPath(obj, dotted.split('.'), value)

// ========================================================================
// JSON HELPERS END
// ========================================================================
