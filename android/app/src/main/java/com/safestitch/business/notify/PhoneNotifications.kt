package com.safestitch.business.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.safestitch.business.AppGraph
import com.safestitch.business.BuildConfig
import com.safestitch.business.MainActivity
import com.safestitch.business.R
import com.safestitch.business.SafeStitchApp
import com.safestitch.business.data.body
import kotlinx.coroutines.launch

// ========================================================================
// PHONE NOTIFICATIONS START
// Notifications on the phone and optional push.
// ========================================================================

/** Phone notifications. The in-app inbox always has the same entries, with or without them. */
object Notifier {
    val categories = listOf(
        "ORDERS" to "New orders",
        "DECISIONS" to "Order decisions and revisions",
        "MESSAGES" to "Messages",
        "CALLS" to "Calls",
        "MEETINGS" to "Meetings",
        "DELIVERIES" to "Deliveries",
        "HAZARDS" to "Critical hazards and safety",
    )

    fun channelId(category: String) = "cat_" + category.lowercase()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        for ((category, label) in categories) {
            val importance = if (category == "CALLS" || category == "HAZARDS") NotificationManager.IMPORTANCE_HIGH
            else NotificationManager.IMPORTANCE_DEFAULT
            manager.createNotificationChannel(NotificationChannel(channelId(category), label, importance))
        }
    }

    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Shows one notification; does nothing when the person has not allowed notifications. */
    fun show(context: Context, id: Long, category: String, title: String, text: String, targetType: String, targetId: String) {
        if (!allowed(context)) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TARGET_TYPE, targetType)
            .putExtra(MainActivity.EXTRA_TARGET_ID, targetId)
            .putExtra(MainActivity.EXTRA_NOTIFICATION_ID, id)
        val pending = PendingIntent.getActivity(
            context, id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId(category))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setCategory(if (category == "CALLS") NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (category == "CALLS" || category == "HAZARDS") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission withdrawn between the check and the call: the inbox still has the entry.
        }
    }
}

/**
 * Optional Firebase Cloud Messaging. It is switched on only when this build was given an FCM
 * project (fcm.local.properties); otherwise the app relies on the live connection and inbox.
 */
object Push {
    fun configured(): Boolean = BuildConfig.FCM_APP_ID.isNotBlank() && BuildConfig.FCM_API_KEY.isNotBlank() &&
        BuildConfig.FCM_PROJECT_ID.isNotBlank() && BuildConfig.FCM_SENDER_ID.isNotBlank()

    fun init(context: Context) {
        if (!configured() || FirebaseApp.getApps(context).isNotEmpty()) return
        FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FCM_APP_ID)
                .setApiKey(BuildConfig.FCM_API_KEY)
                .setProjectId(BuildConfig.FCM_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FCM_SENDER_ID)
                .build(),
        )
    }

    /** Sends this phone's push token to the server for the signed-in person. */
    fun register(graph: AppGraph) {
        if (!configured()) return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token -> upload(graph, token) }
        }
    }

    fun upload(graph: AppGraph, token: String) {
        if (graph.session.token == null) return
        graph.scope.launch {
            runCatching { graph.api.post("devices/", body("token" to token)) }
                .onSuccess { graph.session.pushToken = token }
        }
    }

    /** Before signing out: this phone stops receiving pushes for the account. */
    suspend fun unregister(graph: AppGraph) {
        val token = graph.session.pushToken ?: return
        runCatching { graph.api.delete("devices/", body("token" to token)) }
        graph.session.pushToken = null
    }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push.upload((application as SafeStitchApp).graph, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val graph = (application as SafeStitchApp).graph
        if (graph.me.value == null) return // signed out on this phone: show nothing
        val data = message.data
        val id = data["notification_id"]?.toLongOrNull() ?: System.currentTimeMillis()
        Notifier.show(
            this, id,
            data["category"] ?: "MESSAGES",
            message.notification?.title ?: "SafeStitch",
            message.notification?.body ?: "",
            data["target_type"] ?: "",
            data["target_id"] ?: "",
        )
        graph.scope.launch { graph.refreshCounts() }
    }
}

// ========================================================================
// PHONE NOTIFICATIONS END
// ========================================================================
