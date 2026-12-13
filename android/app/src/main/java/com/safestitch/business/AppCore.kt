package com.safestitch.business

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.safestitch.business.data.Account
import com.safestitch.business.data.ApiClient
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.Me
import com.safestitch.business.data.SessionStore
import com.safestitch.business.data.asObj
import com.safestitch.business.data.int
import com.safestitch.business.data.obj
import com.safestitch.business.data.objs
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.str
import com.safestitch.business.notify.Notifier
import com.safestitch.business.notify.Push
import com.safestitch.business.realtime.EventSocket
import com.safestitch.business.realtime.LiveEvent
import com.safestitch.business.sync.Outbox
import com.safestitch.business.ui.AppRoot
import com.safestitch.business.ui.SafeStitchTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

// ========================================================================
// APP START START
// Starts the app, keeps the signed-in person, opens the first screen.
// ========================================================================

class SafeStitchApp : Application(), Configuration.Provider {
    lateinit var graph: AppGraph
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        Push.init(this)
        graph = AppGraph(this)
    }
}

/** Where a notification asked the app to go: an order, thread, hazard, meeting, call... */
data class Target(val type: String, val id: String, val notificationId: Long?)

/**
 * The app's shared state and services. One instance for the process, created by
 * [SafeStitchApp]. The signed-in person's local data lives in [account].
 */
class AppGraph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val session = SessionStore(app)
    val api = ApiClient(session) { onUnauthorized() }
    val socket = EventSocket(this)
    val outbox = Outbox(app, this)

    @Volatile
    var account: Account? = null
        private set

    val me = MutableStateFlow<Me?>(null)
    /** The server no longer accepts the token (signed out elsewhere, password reset...). */
    val sessionEnded = MutableStateFlow(false)
    val unreadInbox = MutableStateFlow(0)
    val unreadChats = MutableStateFlow(0)
    val incomingCall = MutableStateFlow<JsonObject?>(null)
    val openTarget = MutableStateFlow<Target?>(null)
    val foreground = MutableStateFlow(false)
    private val _banner = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val banner: SharedFlow<String> = _banner
    val events: SharedFlow<LiveEvent> get() = socket.events

    private var countsJob: Job? = null

    init {
        val token = session.token
        val cached = session.meJson
        if (token != null && cached != null && session.userId != null) {
            runCatching { open(Me.from(parseJson(cached).asObj())) }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground.value = true
                if (me.value != null && !sessionEnded.value) {
                    socket.start()
                    outbox.schedule()
                    scope.launch {
                        runCatching { refreshMe() }
                        refreshCounts()
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                foreground.value = false
                socket.stop()
            }
        })
        scope.launch { socket.events.collect { handle(it) } }
    }

    private fun open(m: Me) {
        if (account?.userId != m.id) {
            account?.db?.close()
            account = Account.open(app, m.id)
        }
        Fmt.configure(m)
        me.value = m
    }

    fun signedIn(token: String, meJson: JsonObject) {
        val m = Me.from(meJson)
        session.save(token, m)
        open(m)
        sessionEnded.value = false
        if (foreground.value) socket.start()
        Push.register(this)
        outbox.schedule()
        scope.launch { refreshCounts() }
    }

    suspend fun refreshMe() {
        val o = api.get("me/").asObj()
        session.meJson = o.toString()
        open(Me.from(o))
    }

    suspend fun checkSession() {
        runCatching { refreshMe() }
    }

    /** Signs out on this phone. [wipe] also removes this account's drafts, queue and photos. */
    suspend fun signOut(wipe: Boolean) {
        Push.unregister(this)
        runCatching { api.post("auth/logout/") }
        socket.stop()
        outbox.cancel()
        val previous = account
        account = null
        me.value = null
        incomingCall.value = null
        unreadInbox.value = 0
        unreadChats.value = 0
        previous?.db?.close()
        if (wipe && previous != null) Account.wipe(app, previous.userId)
        session.clear()
        NotificationManagerCompat.from(app).cancelAll()
    }

    private fun onUnauthorized() {
        if (me.value != null && !sessionEnded.value) {
            sessionEnded.value = true
            socket.stop()
        }
    }

    /** Unread inbox entries and unread messages, for the badges on the home screen. */
    fun refreshCounts() {
        countsJob?.cancel()
        countsJob = scope.launch {
            delay(300)
            if (me.value == null) return@launch
            runCatching { unreadInbox.value = api.get("notifications/", mapOf("unread" to 1)).asObj().int("unread_count") }
            runCatching { unreadChats.value = api.get("threads/").asObj().int("unread_total") }
        }
    }

    private fun handle(event: LiveEvent) {
        val myId = me.value?.id ?: return
        val p = event.payload
        when (event.kind) {
            "notification" -> {
                refreshCounts()
                if (p.str("category") != "CALLS") _banner.tryEmit(p.str("title"))
            }
            "message.new" -> {
                val sender = p.obj("sender").int("id")
                if (sender != myId) {
                    // Tell the sender the message reached this phone.
                    socket.send("delivered", "thread" to p.int("thread"), "up_to" to p.int("id"))
                    refreshCounts()
                }
            }
            "call.invite" -> {
                if (p.obj("started_by").int("id") != myId && p.str("status") == "RINGING") incomingCall.value = p
            }
            "call.updated" -> {
                val current = incomingCall.value
                if (current != null && current.int("id") == p.int("id")) {
                    val mine = p.objs("participants").firstOrNull { it.obj("user").int("id") == myId }
                    if (p.str("status") != "RINGING" || mine?.str("state") != "INVITED") incomingCall.value = null
                }
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private val graph get() = (application as SafeStitchApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { SafeStitchTheme { AppRoot(graph) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val type = intent?.getStringExtra(EXTRA_TARGET_TYPE)?.takeIf { it.isNotBlank() } ?: return
        val id = intent.getStringExtra(EXTRA_TARGET_ID).orEmpty()
        val notification = intent.getLongExtra(EXTRA_NOTIFICATION_ID, -1L).takeIf { it > 0 }
            ?: intent.getStringExtra(EXTRA_NOTIFICATION_ID)?.toLongOrNull()
        graph.openTarget.value = Target(type, id, notification)
        intent.removeExtra(EXTRA_TARGET_TYPE)
    }

    companion object {
        // Same names as the FCM data fields, so a tapped background push opens the right record.
        const val EXTRA_TARGET_TYPE = "target_type"
        const val EXTRA_TARGET_ID = "target_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}

// ========================================================================
// APP START END
// ========================================================================
