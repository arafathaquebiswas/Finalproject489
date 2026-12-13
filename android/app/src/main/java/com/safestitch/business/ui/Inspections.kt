package com.safestitch.business.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.print.PrintHelper
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.CacheEntry
import com.safestitch.business.data.Cap
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.InspectionDraft
import com.safestitch.business.data.OutboxItem
import com.safestitch.business.data.asObj
import com.safestitch.business.data.asObjs
import com.safestitch.business.data.body
import com.safestitch.business.data.bool
import com.safestitch.business.data.int
import com.safestitch.business.data.intOrNull
import com.safestitch.business.data.obj
import com.safestitch.business.data.objOrNull
import com.safestitch.business.data.objs
import com.safestitch.business.data.parseJson
import com.safestitch.business.data.person
import com.safestitch.business.data.str
import com.safestitch.business.data.strOrNull
import com.safestitch.business.sync.QueuedFile
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// ========================================================================
// INSPECTIONS START
// Filling in an inspection checklist and viewing a submitted one.
// ========================================================================

// ---------- Inspection (filling in) screen start ----------
@Composable
fun InspectScreen(draftId: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    val dao = graph.account?.db?.drafts()
    var draft by remember { mutableStateOf<InspectionDraft?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val answers = remember { androidx.compose.runtime.mutableStateMapOf<String, JsonObject>() }
    var notes by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var photoFor by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(draftId) {
        val d = dao?.get(draftId)
        draft = d
        if (d != null) {
            parseJson(d.answersJson).asObj().forEach { (k, v) -> (v as? JsonObject)?.let { answers[k] = it } }
            notes = d.notes
        }
        loaded = true
    }

    fun save() {
        val d = draft ?: return
        val updated = d.copy(answersJson = JsonObject(answers.toMap()).toString(), notes = notes, updatedAt = System.currentTimeMillis())
        draft = updated
        scope.launch { dao?.upsert(updated) }
    }

    fun answer(key: String, change: (JsonObject) -> JsonObject) {
        answers[key] = change(answers[key] ?: JsonObject(emptyMap()))
        save()
    }

    fun JsonObject.with(k: String, v: String?): JsonObject = JsonObject(this.toMutableMap().apply { if (v == null) remove(k) else put(k, JsonPrimitive(v)) })

    val takePhoto = rememberTakePhoto { f -> photoFor?.let { key -> answer(key) { it.with("photo", f.path) } }; photoFor = null }

    val d = draft
    if (!loaded) return
    if (d == null) {
        Page("Inspection") { padding -> Body(padding) { EmptyState("This inspection is no longer on this phone. It may have been submitted or discarded.") } }
        return
    }
    val equipment = parseJson(d.equipmentJson).asObj()
    val checklist = parseJson(d.checklistJson).asObj()
    val items = checklist.objs("items")

    Page("${equipment.str("code")} · ${equipment.str("name")}", subtitle = equipment.str("location")) { padding ->
        Body(padding) {
            SectionCard {
                KV("Checklist", checklist.str("title"))
                KV("Checklist version", checklist.int("version").toString())
                KV("Started", Fmt.dateTime(d.startedAt))
                Note("Saved on this phone after every answer.")
            }
            items.forEachIndexed { index, item ->
                val key = item.str("key")
                val a = answers[key]
                val result = a?.strOrNull("result")
                SectionCard("${index + 1}. ${item.str("text")}") {
                    if (item.bool("critical")) Note("Critical: a failure here opens a critical hazard straight away.", tone = StatusColors.bad)
                    Choice(listOf<Pair<String?, String>>("PASS" to "Pass", "FAIL" to "Fail", "NA" to "N/A"), result) { r -> answer(key) { it.with("result", r) } }
                    if (result == "FAIL" || a?.strOrNull("note") != null) {
                        Field(a?.str("note") ?: "", { t -> answer(key) { it.with("note", t.ifEmpty { null }) } }, if (result == "FAIL") "What is wrong (a note or a photo is required)" else "Note", singleLine = false)
                    }
                    val photo = a?.strOrNull("photo")
                    if (photo != null && File(photo).exists()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Note("📷 Photo attached")
                            TextButton(onClick = { answer(key) { it.with("photo", null) } }) { Text("Remove photo") }
                        }
                    } else {
                        TextButton(onClick = { photoFor = key; takePhoto() }) { Text("Add photo") }
                    }
                }
            }
            Field(notes, { notes = it; save() }, "General notes (optional)", singleLine = false)
            problem?.let { Note(it, tone = StatusColors.bad) }
            androidx.compose.material3.Button(onClick = {
                val unanswered = items.filter { answers[it.str("key")]?.strOrNull("result") == null }
                val unexplained = items.filter { val a = answers[it.str("key")]; a?.strOrNull("result") == "FAIL" && a.strOrNull("note").isNullOrBlank() && a.strOrNull("photo") == null }
                problem = when {
                    unanswered.isNotEmpty() -> "Answer every item. Missing: " + unanswered.joinToString("; ") { it.str("text") }
                    unexplained.isNotEmpty() -> "Add a note or photo for each failed item: " + unexplained.joinToString("; ") { it.str("text") }
                    else -> null
                }
                if (problem != null) return@Button
                scope.launch {
                    val files = mutableListOf<QueuedFile>()
                    val itemsJson = items.mapIndexed { i, it ->
                        val a = answers.getValue(it.str("key"))
                        a.strOrNull("photo")?.takeIf { p -> File(p).exists() }?.let { p ->
                            files += QueuedFile(p, File(p).name, "image/jpeg", "INSPECTION", d.businessId, "items.$i.photo")
                        }
                        mapOf("key" to it.str("key"), "result" to a.str("result"), "note" to a.str("note"), "photo" to null)
                    }
                    try {
                        graph.outbox.enqueue(
                            kind = OutboxItem.INSPECTION,
                            path = "inspections/",
                            body = body(
                                "client_uuid" to d.clientUuid,
                                "equipment" to d.equipmentId,
                                "checklist" to checklist.int("id"),
                                "performed_at" to d.startedAt,
                                "items" to itemsJson,
                                "notes" to notes,
                            ),
                            label = "Inspection of ${equipment.str("code")} ${equipment.str("name")}",
                            clientKey = d.clientUuid,
                            files = files,
                        )
                        dao?.upsert(d.copy(submitted = true, answersJson = JsonObject(answers.toMap()).toString(), notes = notes))
                        nav.back()
                        graph.scope.launch { graph.outbox.flush() }
                        snack.showSnackbar("Inspection saved. It is sent now, or as soon as the phone is online.")
                    } catch (e: ApiException) {
                        problem = e.message
                    }
                }
            }, Modifier.fillMaxWidth()) { Text("Submit inspection") }
            TextButton(onClick = { discard = true }) { Text("Discard this inspection") }
        }
    }
    if (discard) ConfirmDialog("Discard this inspection?", "The answers saved on this phone are deleted.", "Discard", danger = true,
        onConfirm = { discard = false; scope.launch { dao?.delete(d.clientUuid); nav.back() } }, onDismiss = { discard = false })
}

// ---------- Inspection (submitted) screen start ----------
@Composable
fun InspectionScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val load = rememberLoad(id) { graph.api.get("inspections/$id/").asObj() }
    Page("Inspection", subtitle = load.data?.let { "${it.obj("equipment").str("code")} · ${Fmt.dateTime(it.str("performed_at"))}" }) { padding ->
        Body(padding) {
            LoadBox(load) { i ->
                SectionCard {
                    Row { StatusChip(i.str("result")) }
                    KV("Equipment", "${i.obj("equipment").str("code")} · ${i.obj("equipment").str("name")}")
                    KV("Location", i.obj("equipment").str("location"))
                    KV("Checklist", "${categoryLabel(i.obj("checklist").str("category"))}, version ${i.obj("checklist").int("version")}")
                    KV("Inspector", i.person("inspector"))
                    KV("Done at", Fmt.dateTime(i.str("performed_at")))
                    KV("Received", Fmt.dateTime(i.str("received_at")))
                    if (i.int("critical_failures") > 0) KV("Critical failures", i.int("critical_failures").toString(), strong = true)
                    if (i.str("notes").isNotBlank()) Note(i.str("notes"))
                }
                i.objs("hazards").takeIf { it.isNotEmpty() }?.let { hs ->
                    Heading("Hazards raised")
                    hs.forEach { h -> ListRow("${h.str("number")} · ${severityLabel(h.str("severity"))}", statusLabel(h.str("status")), onClick = { nav.go(Screen.Hazard(h.int("id"))) }) }
                }
                Heading("Answers")
                i.objs("items").forEach { it ->
                    SectionCard {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusChip(if (it.str("result") == "NA") "INFO" else it.str("result"), if (it.str("result") == "NA") "N/A" else null)
                            if (it.bool("critical")) StatusChip("WARN", "Critical item")
                        }
                        Text(it.str("text"))
                        if (it.str("note").isNotBlank()) Note(it.str("note"))
                        FileLink(it.objOrNull("photo"), "📷 Photo")
                    }
                }
            }
        }
    }
}

// ========================================================================
// INSPECTIONS END
// ========================================================================
