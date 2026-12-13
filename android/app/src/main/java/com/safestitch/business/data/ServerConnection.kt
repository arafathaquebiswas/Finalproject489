package com.safestitch.business.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

// ========================================================================
// SERVER CONNECTION START
// Sending requests to the server and reading its answers.
// ========================================================================

/** A failed API call. status 0 means the server could not be reached. */
class ApiException(
    val status: Int,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
    /** The whole error body, for responses that carry more than a message (meeting clashes). */
    val raw: JsonElement? = null,
) : Exception(message) {
    val isNetwork: Boolean get() = status == 0
    val isConflict: Boolean get() = status == 409

    /** Worth retrying later without the person changing anything. */
    val isTransient: Boolean get() = status == 0 || status == 408 || status == 429 || status >= 500
}

class Downloaded(val bytes: ByteArray, val fileName: String, val contentType: String)

/**
 * Talks to the SafeStitch server. Every call runs on the IO dispatcher and either returns the
 * parsed JSON body or throws [ApiException] with a message that can be shown to the person.
 */
class ApiClient(
    private val server: () -> String,
    private val token: () -> String?,
    private val onUnauthorized: () -> Unit,
) {
    constructor(session: SessionStore, onUnauthorized: () -> Unit) : this({ session.serverUrl }, { session.token }, onUnauthorized)

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun serverUrl(): String = server().trimEnd('/')

    fun url(path: String, query: Map<String, Any?> = emptyMap()): HttpUrl {
        val base = "${serverUrl()}/api/v1/${path.trimStart('/')}".toHttpUrlOrNull()
            ?: throw ApiException(0, "The server address is not valid. Change it in Server settings.")
        val builder = base.newBuilder()
        for ((k, v) in query) if (v != null && v.toString().isNotEmpty()) builder.addQueryParameter(k, v.toString())
        return builder.build()
    }

    suspend fun get(path: String, query: Map<String, Any?> = emptyMap()): JsonElement =
        call(Request.Builder().url(url(path, query)).get())

    suspend fun post(path: String, json: JsonElement = JsonObject(emptyMap())): JsonElement =
        call(Request.Builder().url(url(path)).post(json.toString().toRequestBody(jsonType)))

    suspend fun put(path: String, json: JsonElement): JsonElement =
        call(Request.Builder().url(url(path)).put(json.toString().toRequestBody(jsonType)))

    suspend fun patch(path: String, json: JsonElement): JsonElement =
        call(Request.Builder().url(url(path)).patch(json.toString().toRequestBody(jsonType)))

    suspend fun delete(path: String, json: JsonElement? = null): JsonElement =
        call(Request.Builder().url(url(path)).delete(json?.toString()?.toRequestBody(jsonType)))

    suspend fun send(method: String, path: String, json: JsonElement): JsonElement = when (method.uppercase()) {
        "PUT" -> put(path, json)
        "PATCH" -> patch(path, json)
        "DELETE" -> delete(path, json)
        else -> post(path, json)
    }

    /** Multipart upload: the file goes in the field "file", [fields] as text parts. */
    suspend fun upload(path: String, file: File, fileName: String, mime: String, fields: Map<String, Any?> = emptyMap()): JsonElement {
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((k, v) in fields) if (v != null) multipart.addFormDataPart(k, v.toString())
        val fileBody: RequestBody = file.asRequestBody(mime.toMediaType())
        multipart.addFormDataPart("file", fileName, fileBody)
        return call(Request.Builder().url(url(path)).post(multipart.build()))
    }

    suspend fun download(path: String, query: Map<String, Any?> = emptyMap()): Downloaded {
        val request = authorised(Request.Builder().url(url(path, query)).get()).build()
        return runInterruptible(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw errorFrom(response, response.body?.string().orEmpty())
                    val disposition = response.header("Content-Disposition").orEmpty()
                    val name = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?").find(disposition)?.groupValues?.get(1)
                        ?: path.substringAfterLast('/')
                    Downloaded(response.body?.bytes() ?: ByteArray(0), java.net.URLDecoder.decode(name, "UTF-8"),
                        response.header("Content-Type") ?: "application/octet-stream")
                }
            } catch (e: IOException) {
                throw ApiException(0, OFFLINE)
            }
        }
    }

    private fun authorised(builder: Request.Builder): Request.Builder {
        token()?.let { builder.header("Authorization", "Bearer $it") }
        return builder.header("Accept", "application/json")
    }

    private suspend fun call(builder: Request.Builder): JsonElement {
        val request = authorised(builder).build()
        return runInterruptible(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        if (text.isBlank()) JsonNull else parseJson(text)
                    } else {
                        if (response.code == 401 && !request.url.encodedPath.endsWith("/auth/login/")) onUnauthorized()
                        throw errorFrom(response, text)
                    }
                }
            } catch (e: IOException) {
                throw ApiException(0, OFFLINE)
            }
        }
    }

    companion object {
        const val OFFLINE = "Can't reach the server. Check the connection and try again."

        /** Turns a DRF error body ({"detail": ...} or {"field": ["message"]}) into an exception. */
        fun errorFrom(response: Response, text: String): ApiException = errorFrom(response.code, text)

        fun errorFrom(code: Int, text: String): ApiException {
            val parsed = runCatching { parseJson(text) }.getOrNull()
            val fields = linkedMapOf<String, String>()
            if (parsed is JsonObject) {
                for ((k, v) in parsed) {
                    val msg = when (v) {
                        is JsonPrimitive -> v.contentOrNull
                        is kotlinx.serialization.json.JsonArray -> v.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull ?: it.toString() }
                        is JsonObject -> v.values.firstOrNull()?.text()
                    }
                    if (!msg.isNullOrBlank()) fields[k] = msg
                }
            }
            val message = fields["detail"] ?: fields["non_field_errors"] ?: fields.values.firstOrNull() ?: when (code) {
                401 -> "Your session has ended. Sign in again."
                403 -> "Your role does not allow this."
                404 -> "This record was not found, or you do not have access to it."
                409 -> "Someone else changed this record first. Refresh and try again."
                413 -> "The file is too large."
                429 -> "Too many attempts. Wait a minute and try again."
                in 500..599 -> "The server had a problem ($code). Try again shortly."
                else -> "The request failed ($code)."
            }
            return ApiException(code, message, fields - "detail", parsed)
        }
    }
}

// ========================================================================
// SERVER CONNECTION END
// ========================================================================
