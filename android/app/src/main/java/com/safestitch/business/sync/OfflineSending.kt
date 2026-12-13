package com.safestitch.business.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.safestitch.business.AppGraph
import com.safestitch.business.SafeStitchApp
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.AppJson
import com.safestitch.business.data.OutboxItem
import com.safestitch.business.data.asObj
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.setPath
import com.safestitch.business.data.str
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.concurrent.TimeUnit

// ========================================================================
// OFFLINE SENDING START
// Sends saved work to the server when the internet comes back.
// ========================================================================

/** A file to upload before the queued request is sent; its id is written at [target] in the body. */
@Serializable
data class QueuedFile(
    val path: String,
    val name: String,
    val mime: String,
    val purpose: String,
    val business: Int? = null,
    val target: String,
)

class Sent(val item: OutboxItem, val response: JsonElement)

/**
 * Sends queued requests in order. Each request carries its own idempotency key and each
 * photo its own client_ref, so a request that reached the server before the connection
 * dropped is recognised and not applied twice.
 */
class Outbox(private val context: Context, private val graph: AppGraph) {
    private val mutex = Mutex()
    private val _sent = MutableSharedFlow<Sent>(extraBufferCapacity = 32)
    val sent: SharedFlow<Sent> = _sent

    suspend fun enqueue(
        kind: String,
        path: String,
        body: JsonObject,
        label: String,
        clientKey: String,
        files: List<QueuedFile> = emptyList(),
        threadId: Long? = null,
    ) {
        val account = graph.account ?: throw ApiException(401, "Sign in first.")
        account.db.outbox().insert(
            OutboxItem(
                clientKey = clientKey,
                kind = kind,
                path = path,
                body = body.toString(),
                files = AppJson.encodeToString(ListSerializer(QueuedFile.serializer()), files),
                label = label,
                threadId = threadId,
            ),
        )
        schedule()
    }

    fun schedule() {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    /** Try to send everything now. Returns true when nothing is left that should be retried. */
    suspend fun flush(): Boolean = mutex.withLock {
        val account = graph.account ?: return true
        if (graph.session.token == null) return true
        val dao = account.db.outbox()
        for (item in dao.pending()) {
            if (graph.account?.userId != account.userId) return true // signed out meanwhile
            try {
                var payload: JsonElement = parseJson(item.body)
                val files = AppJson.decodeFromString(ListSerializer(QueuedFile.serializer()), item.files)
                files.forEachIndexed { index, f ->
                    val file = File(f.path)
                    if (!file.isFile) throw ApiException(400, "A photo for this item is missing from the phone.")
                    val uploaded = graph.api.upload(
                        "files/", file, f.name, f.mime,
                        mapOf("purpose" to f.purpose, "business" to f.business, "client_ref" to "${item.clientKey}:$index"),
                    ).asObj()
                    payload = setPath(payload, f.target, JsonPrimitive(uploaded.str("id")))
                }
                val response = graph.api.send(item.method, item.path, payload)
                dao.delete(item.id)
                _sent.tryEmit(Sent(item, response))
            } catch (e: ApiException) {
                if (e.isTransient || e.status == 401) {
                    dao.update(item.copy(attempts = item.attempts + 1, lastError = e.message))
                    return false
                }
                // The server refused it: keep it, marked, so the person can read why and retry or discard.
                dao.update(item.copy(state = OutboxItem.FAILED, attempts = item.attempts + 1, lastError = e.message))
            }
        }
        true
    }

    suspend fun retry(id: Long) {
        graph.account?.db?.outbox()?.retry(id)
        schedule()
    }

    suspend fun discard(id: Long) {
        graph.account?.db?.outbox()?.delete(id)
    }

    companion object {
        const val WORK = "safestitch-outbox"
    }
}

class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as SafeStitchApp).graph
        return if (graph.outbox.flush()) Result.success() else Result.retry()
    }
}

// ========================================================================
// OFFLINE SENDING END
// ========================================================================
