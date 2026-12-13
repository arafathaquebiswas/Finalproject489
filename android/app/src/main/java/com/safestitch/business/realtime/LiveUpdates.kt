package com.safestitch.business.realtime

import com.safestitch.business.AppGraph
import com.safestitch.business.data.asObj
import com.safestitch.business.data.body
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.str
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

// ========================================================================
// LIVE UPDATES START
// Live connection for new messages, calls and notifications.
// ========================================================================

/** One server push: {"kind": "message.new", "payload": {...}}. */
data class LiveEvent(val kind: String, val payload: JsonObject)

/**
 * The live connection used while the app is open: new messages, receipts, typing, call
 * invitations, order and job changes, notifications. The token is sent in the
 * Authorization header, never in the address. Lost connections retry with growing delays.
 */
class EventSocket(private val graph: AppGraph) {
    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<LiveEvent> = _events

    val connected: StateFlow<Connection> get() = state
    private val state = MutableStateFlow(Connection.OFFLINE)

    private var socket: WebSocket? = null
    private var wanted = false
    private var attempt = 0
    private var retryJob: Job? = null
    private var generation = 0

    @Synchronized
    fun start() {
        wanted = true
        if (socket == null) connect()
    }

    @Synchronized
    fun stop() {
        wanted = false
        retryJob?.cancel()
        generation++
        socket?.close(1000, "closed")
        socket = null
        state.value = Connection.OFFLINE
    }

    /** Sends a client frame such as {"type": "typing", "thread": 4}. Returns false when offline. */
    fun send(type: String, vararg fields: Pair<String, Any?>): Boolean =
        socket?.send(body("type" to type, *fields).toString()) ?: false

    @Synchronized
    private fun connect() {
        val token = graph.session.token ?: return
        val base = graph.api.serverUrl()
        val wsUrl = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> return
        } + "/ws/events/"
        val request = runCatching {
            Request.Builder().url(wsUrl).header("Authorization", "Bearer $token").build()
        }.getOrNull() ?: return
        val myGeneration = ++generation
        state.value = Connection.CONNECTING
        socket = graph.api.http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (myGeneration != generation) return
                attempt = 0
                state.value = Connection.ONLINE
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (myGeneration != generation) return
                val frame = runCatching { parseJson(text).asObj() }.getOrNull() ?: return
                val payload = frame["payload"] as? JsonObject ?: JsonObject(emptyMap())
                _events.tryEmit(LiveEvent(frame.str("kind"), payload))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(myGeneration, code)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                lost(myGeneration, if (response?.code == 403 || response?.code == 401) 4401 else 0)
        })
    }

    @Synchronized
    private fun lost(myGeneration: Int, code: Int) {
        if (myGeneration != generation) return
        socket = null
        state.value = Connection.OFFLINE
        if (!wanted) return
        if (code == 4401) {
            // The server refused the token: the REST calls will report the ended session.
            graph.scope.launch { graph.checkSession() }
            return
        }
        val wait = (1000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L)
        attempt++
        retryJob?.cancel()
        retryJob = graph.scope.launch {
            delay(wait)
            synchronized(this@EventSocket) { if (wanted && socket == null) connect() }
        }
    }

    enum class Connection { OFFLINE, CONNECTING, ONLINE }
}

// ========================================================================
// LIVE UPDATES END
// ========================================================================
