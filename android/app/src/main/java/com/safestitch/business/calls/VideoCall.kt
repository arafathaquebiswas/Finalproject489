package com.safestitch.business.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.asObj
import com.safestitch.business.data.body
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objs
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.ui.LocalGraph
import com.safestitch.business.ui.LocalNav
import com.safestitch.business.ui.Note
import com.safestitch.business.ui.StatusColors
import com.safestitch.business.ui.currentMe
import io.livekit.android.LiveKit
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

// ========================================================================
// VIDEO CALL START
// The voice or video call screen (LiveKit).
// ========================================================================

internal val ENDED = setOf("ENDED", "MISSED", "DECLINED", "CANCELLED", "FAILED")

private enum class Phase { PREPARING, CONNECTING, CONNECTED, RECONNECTING, ENDED, FAILED }

// ---------- Video call screen start ----------
/**
 * A voice or video call over LiveKit. The server decides who may join: it hands out a
 * short-lived room token only to invited people of the right business, so a person who was
 * not invited never receives [connection] and cannot enter the room.
 */
@Composable
fun CallScreen(callId: Int, connection: String?) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var call by remember { mutableStateOf<JsonObject?>(null) }
    var conn by remember { mutableStateOf(connection?.let { runCatching { parseJson(it).asObj() }.getOrNull() }) }
    var phase by remember { mutableStateOf(Phase.PREPARING) }
    var message by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(false) }
    var cameraOn by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(true) }
    var remoteVideo by remember { mutableStateOf<VideoTrack?>(null) }
    var localVideo by remember { mutableStateOf<VideoTrack?>(null) }
    var others by remember { mutableStateOf(listOf<String>()) }
    var seconds by remember { mutableIntStateOf(0) }
    var permissionsAsked by remember { mutableStateOf(false) }
    var audioAllowed by remember { mutableStateOf(granted(context, Manifest.permission.RECORD_AUDIO)) }
    var cameraAllowed by remember { mutableStateOf(granted(context, Manifest.permission.CAMERA)) }
    val room: Room = remember { LiveKit.create(context.applicationContext) }
    var leaving by remember { mutableStateOf(false) }

    val video = call?.str("kind") == "VIDEO"

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        audioAllowed = result[Manifest.permission.RECORD_AUDIO] ?: audioAllowed
        cameraAllowed = result[Manifest.permission.CAMERA] ?: cameraAllowed
        permissionsAsked = true
    }

    // Keep the screen on during a call.
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            runCatching { room.disconnect() }
            runCatching { room.release() }
        }
    }

    fun refreshParticipants() {
        others = room.remoteParticipants.values.map { it.name?.ifBlank { null } ?: it.identity?.value ?: "Someone" }
        remoteVideo = room.remoteParticipants.values.firstNotNullOfOrNull { it.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack }
    }

    fun close(reason: String?) {
        if (phase == Phase.ENDED) return
        phase = Phase.ENDED
        message = reason
        runCatching { room.disconnect() }
        scope.launch {
            delay(1500)
            nav.back()
        }
    }

    suspend fun connect(c: JsonObject) {
        phase = if (phase == Phase.CONNECTED || phase == Phase.RECONNECTING) Phase.RECONNECTING else Phase.CONNECTING
        room.connect(c.str("url"), c.str("token"))
        room.localParticipant.setMicrophoneEnabled(!muted)
        if (video && cameraAllowed) {
            room.localParticipant.setCameraEnabled(true)
            cameraOn = true
            localVideo = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
        }
        phase = Phase.CONNECTED
        refreshParticipants()
    }

    // 1. Learn what call this is; join it if we were invited and have no room token yet.
    LaunchedEffect(callId) {
        try {
            val c = graph.api.get("calls/$callId/").asObj()
            call = c
            if (c.str("status") in ENDED) {
                close("This call has ended.")
                return@LaunchedEffect
            }
            if (conn == null) {
                val joined = graph.api.post("calls/$callId/accept/").asObj()
                call = joined
                conn = joined["connection"] as? JsonObject
                if (conn == null) throw ApiException(403, "You cannot join this call.")
            }
        } catch (e: ApiException) {
            phase = Phase.FAILED
            message = e.message
        }
    }

    // 2. Ask for the microphone (and camera for video) before connecting.
    LaunchedEffect(call?.str("kind")) {
        val c = call ?: return@LaunchedEffect
        val wanted = buildList {
            if (!audioAllowed) add(Manifest.permission.RECORD_AUDIO)
            if (c.str("kind") == "VIDEO" && !cameraAllowed) add(Manifest.permission.CAMERA)
            if (android.os.Build.VERSION.SDK_INT >= 31 && !granted(context, Manifest.permission.BLUETOOTH_CONNECT)) add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray()) else permissionsAsked = true
    }

    // 3. Connect once we have both a token and an answer about permissions.
    LaunchedEffect(conn, permissionsAsked) {
        val c = conn ?: return@LaunchedEffect
        if (!permissionsAsked || phase != Phase.PREPARING) return@LaunchedEffect
        if (!audioAllowed) {
            phase = Phase.FAILED
            message = "Calls need the microphone. Allow it in the phone's settings for SafeStitch, then try again."
            runCatching { graph.api.post("calls/$callId/leave/", body("end_for_all" to false)) }
            return@LaunchedEffect
        }
        try {
            connect(c)
        } catch (e: Exception) {
            phase = Phase.FAILED
            message = "Could not connect to the call: ${e.message ?: "network problem"}."
        }
    }

    // 4. Room events: video tracks, people joining and leaving, dropped connections.
    LaunchedEffect(room) {
        var retries = 0
        room.events.events.collect { ev ->
            when (ev) {
                is RoomEvent.TrackSubscribed, is RoomEvent.TrackUnsubscribed, is RoomEvent.ParticipantConnected, is RoomEvent.ParticipantDisconnected -> refreshParticipants()
                is RoomEvent.Reconnecting -> phase = Phase.RECONNECTING
                is RoomEvent.Reconnected -> { phase = Phase.CONNECTED; retries = 0; refreshParticipants() }
                is RoomEvent.Disconnected -> {
                    if (leaving || phase == Phase.ENDED) return@collect
                    when (ev.reason) {
                        DisconnectReason.CLIENT_INITIATED -> Unit
                        DisconnectReason.ROOM_DELETED, DisconnectReason.ROOM_CLOSED -> close("The call has ended.")
                        DisconnectReason.PARTICIPANT_REMOVED -> close("You were removed from the call.")
                        else -> if (retries < 3) {
                            retries++
                            phase = Phase.RECONNECTING
                            delay(1000L * retries)
                            try {
                                val fresh = graph.api.post("calls/$callId/token/").asObj()
                                conn = fresh
                                connect(fresh)
                            } catch (e: Exception) {
                                if (e is ApiException && !e.isTransient) close(e.message) else { phase = Phase.FAILED; message = "Connection lost. Check the network and join again." }
                            }
                        } else {
                            phase = Phase.FAILED
                            message = "Connection lost. Check the network and join again."
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    // 5. The server tells everyone when the call ends, is declined or is not answered.
    LaunchedEffect(callId) {
        graph.events.collect { ev ->
            if (ev.kind == "call.updated" && ev.payload.int("id") == callId) {
                call = ev.payload
                val status = ev.payload.str("status")
                if (status in ENDED && !leaving) close(
                    when (status) {
                        "DECLINED" -> "The call was declined."
                        "MISSED" -> "No answer."
                        else -> "The call has ended."
                    },
                )
            }
        }
    }

    LaunchedEffect(phase) {
        while (phase == Phase.CONNECTED || phase == Phase.RECONNECTING) {
            delay(1000)
            seconds++
        }
    }

    fun hangUp() {
        leaving = true
        val starter = call?.obj("started_by")?.int("id") == me.id
        scope.launch {
            runCatching { graph.api.post("calls/$callId/leave/", body("end_for_all" to starter)) }
            runCatching { room.disconnect() }
            phase = Phase.ENDED
            nav.back()
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
        if (video && remoteVideo != null) {
            VideoView(room, remoteVideo!!, mirror = false, modifier = Modifier.fillMaxSize())
        }
        if (video && cameraOn && localVideo != null) {
            VideoView(room, localVideo!!, mirror = front, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).size(120.dp, 180.dp))
        }
        Column(Modifier.fillMaxWidth().align(Alignment.TopStart).padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = call?.let { c ->
                val names = c.objs("participants").filter { it.obj("user").int("id") != me.id }.map { it.person("user") }
                names.joinToString(", ").ifEmpty { "Call" }
            } ?: "Call"
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(
                when (phase) {
                    Phase.PREPARING -> "Getting ready…"
                    Phase.CONNECTING -> "Connecting…"
                    Phase.CONNECTED -> if (others.isEmpty()) "Ringing… waiting for others to join" else "%d:%02d · %s".format(seconds / 60, seconds % 60, others.joinToString(", "))
                    Phase.RECONNECTING -> "Reconnecting…"
                    Phase.ENDED -> message ?: "Call ended"
                    Phase.FAILED -> "Not connected"
                },
                color = Color(0xFFB0BEC5),
            )
            if (video && !cameraAllowed && permissionsAsked) Note("Camera permission is off, so others hear you but do not see you.", tone = StatusColors.warn)
            if (phase == Phase.FAILED) message?.let { Note(it, tone = StatusColors.bad) }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (phase == Phase.CONNECTED || phase == Phase.RECONNECTING) {
                FilledTonalIconButton(onClick = {
                    muted = !muted
                    scope.launch { runCatching { room.localParticipant.setMicrophoneEnabled(!muted) } }
                }, modifier = Modifier.size(56.dp)) {
                    Icon(if (muted) Icons.Filled.Warning else Icons.Filled.Call, if (muted) "Unmute microphone" else "Mute microphone")
                }
                if (video && cameraAllowed) {
                    FilledTonalIconButton(onClick = {
                        cameraOn = !cameraOn
                        scope.launch {
                            runCatching {
                                room.localParticipant.setCameraEnabled(cameraOn)
                                localVideo = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                            }
                        }
                    }, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.Face, if (cameraOn) "Turn camera off" else "Turn camera on") }
                    if (cameraOn) FilledTonalIconButton(onClick = {
                        front = !front
                        (localVideo as? LocalVideoTrack)?.switchCamera(position = if (front) CameraPosition.FRONT else CameraPosition.BACK)
                    }, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.Refresh, "Switch camera") }
                }
            }
            if (phase == Phase.FAILED && conn != null) {
                Button(onClick = {
                    phase = Phase.PREPARING
                    message = null
                    scope.launch {
                        try {
                            val fresh = graph.api.post("calls/$callId/token/").asObj()
                            conn = fresh
                            connect(fresh)
                        } catch (e: Exception) {
                            phase = Phase.FAILED
                            message = (e as? ApiException)?.message ?: "Could not connect."
                        }
                    }
                }) { Text("Try again") }
            }
            FilledIconButton(
                onClick = { if (phase == Phase.ENDED || phase == Phase.FAILED) { if (!leaving) hangUp() } else hangUp() },
                modifier = Modifier.size(64.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFC62828)),
            ) { Icon(Icons.Filled.Close, "Hang up", tint = Color.White) }
        }
        if (muted) Text("Microphone muted", Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), color = Color(0xFFFFB74D))
    }
}

/** Shows one video track; attaches the renderer while on screen and detaches it after. */
@Composable
private fun VideoView(room: Room, track: VideoTrack, mirror: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val renderer = remember(track) { TextureViewRenderer(context).also { room.initVideoRenderer(it) } }
    DisposableEffect(track, renderer) {
        track.addRenderer(renderer)
        onDispose {
            runCatching { track.removeRenderer(renderer) }
            runCatching { renderer.release() }
        }
    }
    AndroidView(factory = { renderer }, modifier = modifier, update = { it.setMirror(mirror) })
}

internal fun granted(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

// ========================================================================
// VIDEO CALL END
// ========================================================================
