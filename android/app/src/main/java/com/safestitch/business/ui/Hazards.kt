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
// HAZARDS START
// Hazard list, report, assign, resolve, verify, overdue and critical.
// ========================================================================

// ---------- Hazards list screen start ----------
@Composable
fun HazardsScreen(filter: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    var f by rememberSaveable { mutableStateOf(filter) }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    val query: Map<String, Any?> = mapOf("business" to business) + when (f) {
        "mine" -> mapOf("mine" to 1, "open" to 1)
        "reported" -> mapOf("reported_by_me" to 1)
        "overdue" -> mapOf("overdue" to 1, "open" to 1)
        "critical" -> mapOf("severity" to "CRITICAL", "open" to 1)
        "awaiting" -> mapOf("status" to "RESOLVED")
        "verified" -> mapOf("status" to "VERIFIED")
        "all" -> emptyMap()
        else -> mapOf("open" to 1)
    }
    val list = rememberLoad(f, business) { graph.api.get("hazards/", query).asObjs() }
    ReloadOn(list, "hazard.updated")
    LaunchedEffect(Unit) { graph.outbox.sent.collect { if (it.item.kind == OutboxItem.HAZARD) list.reload() } }
    Page(
        "Hazards",
        fab = { if (me.can(Cap.SAFETY_REPORT)) ExtendedFloatingActionButton(onClick = { nav.go(Screen.ReportHazard(business)) }, icon = { Icon(Icons.Filled.Warning, null) }, text = { Text("Report") }) },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(null, business, { business = it }) }
            item {
                Choice(
                    listOf("open" to "Open", "mine" to "Assigned to me", "reported" to "Reported by me", "overdue" to "Overdue", "critical" to "Critical", "awaiting" to "To verify", "verified" to "Closed", "all" to "All"),
                    f,
                ) { f = it }
            }
            item { LoadBox(list) { if (it.isEmpty()) EmptyState("No hazards here.") } }
            items(list.data ?: emptyList(), key = { it.int("id") }) { h -> HazardRow(h) }
        }
    }
}

@Composable
private fun HazardRow(h: JsonObject) {
    val nav = LocalNav.current
    val me = currentMe()
    ListRow(
        "${h.str("number")} · ${h.str("title")}",
        listOfNotNull(
            me.biz(h.int("business"))?.code,
            statusLabel(h.str("status")),
            h.str("location"),
            h.objOrNull("owner")?.let { "owner ${h.person("owner")}" },
            h.strOrNull("due_date")?.let { "due ${Fmt.date(it)}" + if (h.bool("overdue")) " — OVERDUE" else "" },
        ).joinToString(" · "),
        trailing = { StatusChip(if (h.str("severity") in setOf("CRITICAL", "HIGH")) "FAIL" else "WARN", severityLabel(h.str("severity"))) },
        onClick = { nav.go(Screen.Hazard(h.int("id"))) },
    )
}

// ---------- Hazard photos start ----------
@Composable
private fun PhotoPicker(photos: MutableList<File>) {
    val take = rememberTakePhoto { photos += it }
    val pick = rememberPickPhoto { photos += it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = take) { Text("Take photo") }
        OutlinedButton(onClick = pick) { Text("Choose photo") }
    }
    photos.toList().forEach { f ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Note("📷 ${f.name}")
            TextButton(onClick = { photos.remove(f) }) { Text("Remove") }
        }
    }
}

// ---------- Hazard page (assign, resolve, verify) start ----------
@Composable
fun HazardScreen(id: Int) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val action = rememberAction()
    val load = rememberLoad(id) { graph.api.get("hazards/$id/").asObj() }
    ReloadOn(load, "hazard.updated") { it.int("id") == id }
    var owner by rememberSaveable { mutableStateOf<Int?>(null) }
    var due by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val photos = remember { mutableStateListOf<File>() }
    val key = rememberSaveable(id) { Fmt.newKey() }
    val h = load.data
    val bid = h?.int("business")
    val people = rememberPeople(if (h != null && me.can(Cap.SAFETY_ASSIGN, bid) && h.str("status") in setOf("REPORTED", "ASSIGNED")) bid else null, Cap.VIEW)

    suspend fun uploadPhotos(): List<String> = photos.mapIndexed { i, f -> uploadFile(graph, f, f.name, "image/jpeg", "HAZARD", bid, "$key:${h?.str("status")}:$i") }

    fun done() {
        note = ""
        photos.clear()
        load.reload()
    }

    Page(h?.str("number") ?: "Hazard", subtitle = h?.let { statusLabel(it.str("status")) }) { padding ->
        Body(padding) {
            LoadBox(load) { h ->
                if (action.status == 409) Note("Someone changed this hazard first. The latest state is shown.", tone = StatusColors.warn)
                SectionCard(h.str("title")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusChip(if (h.str("severity") in setOf("CRITICAL", "HIGH")) "FAIL" else "WARN", severityLabel(h.str("severity")))
                        StatusChip(h.str("status"), statusLabel(h.str("status")))
                        if (h.bool("overdue")) StatusChip("FAIL", "Overdue")
                    }
                    KV("Business", me.biz(h.int("business"))?.name ?: "")
                    KV("Where", h.str("location"))
                    if (h.str("description").isNotBlank()) Note(h.str("description"))
                    KV("Reported by", "${h.person("reported_by")}, ${Fmt.dateTime(h.str("reported_at"))}")
                    h.objOrNull("owner")?.let { KV("Assigned to", h.person("owner")) }
                    h.strOrNull("due_date")?.let { KV("Due", Fmt.date(it), strong = h.bool("overdue")) }
                    if (h.int("times_returned") > 0) KV("Fix returned", "${h.int("times_returned")} times")
                    h.objOrNull("equipment")?.let { e -> TextButton(onClick = { nav.go(Screen.EquipmentDetail(e.int("id"))) }) { Text("Equipment ${e.str("code")} · ${e.str("name")}") } }
                    h.intOrNull("inspection")?.let { iid -> TextButton(onClick = { nav.go(Screen.Inspection(iid)) }) { Text("Raised by an inspection") } }
                    if (h.str("resolution_note").isNotBlank()) KV("Fix", "${h.str("resolution_note")} — ${h.person("resolved_by")}")
                    if (h.str("status") == "VERIFIED") KV("Verified", "${h.person("verified_by")}, ${Fmt.dateTime(h.str("verified_at"))}${h.str("verification_note").let { if (it.isBlank()) "" else ": $it" }}")
                }

                val status = h.str("status")
                val canAssign = me.can(Cap.SAFETY_ASSIGN, h.int("business"))
                val isOwner = h.objOrNull("owner")?.int("id") == me.id
                if (canAssign && status in setOf("REPORTED", "ASSIGNED")) SectionCard(if (status == "REPORTED") "Assign" else "Reassign") {
                    LoadBox(people) { list ->
                        Dropdown("Person responsible", list.map { it.int("id") }, owner ?: h.objOrNull("owner")?.int("id"), { pid -> list.firstOrNull { it.int("id") == pid }?.str("name") ?: "" }, { owner = it }, error = action.field("owner"))
                    }
                    DateField(due.ifEmpty { h.str("due_date") }, { due = it }, "Due date", error = action.field("due_date"))
                    ActionButton(if (status == "REPORTED") "Assign" else "Reassign", action, enabled = (owner ?: h.objOrNull("owner")?.int("id")) != null && due.ifEmpty { h.str("due_date") }.isNotBlank()) {
                        action.run("Assigned") {
                            graph.api.post("hazards/$id/assign/", body("owner" to (owner ?: h.obj("owner").int("id")), "due_date" to due.ifEmpty { h.str("due_date") }))
                            done()
                        }
                    }
                }
                if (status == "ASSIGNED" && (isOwner || canAssign)) SectionCard("Resolve") {
                    Field(note, { note = it }, "What was done to fix it", singleLine = false, error = action.field("note"))
                    PhotoPicker(photos)
                    val needsPhoto = h.str("severity") in setOf("HIGH", "CRITICAL")
                    if (needsPhoto) Note("A photo of the fix is required for high and critical hazards.", tone = if (photos.isEmpty()) StatusColors.warn else StatusColors.good)
                    action.field("photos")?.let { Note(it, tone = StatusColors.bad) }
                    ActionButton("Mark resolved", action, enabled = note.isNotBlank() && (!needsPhoto || photos.isNotEmpty())) {
                        action.run("Sent for verification") {
                            graph.api.post("hazards/$id/resolve/", body("note" to note.trim(), "photos" to uploadPhotos()))
                            done()
                        }
                    }
                }
                if (status == "RESOLVED" && me.can(Cap.SAFETY_VERIFY, h.int("business"))) {
                    if (h.objOrNull("resolved_by")?.int("id") == me.id) {
                        Note("You resolved this hazard, so someone else must verify the fix.", tone = StatusColors.warn)
                    } else SectionCard("Verify the fix") {
                        Field(note, { note = it }, "Note (required to return it)", singleLine = false, error = action.field("note"))
                        PhotoPicker(photos)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("Verify and close", action) {
                                action.run("Hazard closed") { graph.api.post("hazards/$id/verify/", body("note" to note.trim(), "photos" to uploadPhotos())); done() }
                            }
                            OutlinedButton(enabled = note.isNotBlank() && !action.busy, onClick = {
                                action.run("Returned to ${h.person("owner")}") { graph.api.post("hazards/$id/return/", body("note" to note.trim(), "photos" to uploadPhotos())); done() }
                            }) { Text("Return: not fixed") }
                        }
                    }
                }

                Heading("History")
                h.objs("history").forEach { e ->
                    SectionCard {
                        Text("${Fmt.label(e.str("kind"))} · ${e.person("actor")} · ${Fmt.dateTime(e.str("at"))}")
                        if (e.str("note").isNotBlank()) Note(e.str("note"))
                        e.objs("evidence").forEach { FileLink(it, "📷 ${it.str("name")}") }
                    }
                }
            }
        }
    }
}

// ---------- Report a hazard screen start ----------
@Composable
fun ReportHazardScreen(business: Int?, equipment: Int?) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    val clientUuid = rememberSaveable { Fmt.newKey() }
    var biz by rememberSaveable { mutableStateOf(business) }
    var title by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var severity by rememberSaveable { mutableStateOf("MEDIUM") }
    var description by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val photos = remember { mutableStateListOf<File>() }
    val equipmentInfo = rememberLoad(equipment) { equipment?.let { graph.api.get("equipment/$it/").asObj() } }
    LaunchedEffect(equipmentInfo.data) {
        equipmentInfo.data?.let { e ->
            if (location.isBlank()) location = e.str("location")
            if (biz == null) biz = e.int("business")
        }
    }
    Page("Report a hazard") { padding ->
        Body(padding) {
            if (me.with(Cap.SAFETY_REPORT).isEmpty()) {
                EmptyState("Your role does not include reporting hazards.")
                return@Body
            }
            BusinessPicker(Cap.SAFETY_REPORT, biz, { biz = it }, allowAll = false)
            equipmentInfo.data?.let { e -> Note("Equipment: ${e.str("code")} · ${e.str("name")}") }
            Field(title, { title = it }, "What is the hazard, in a few words")
            Field(location, { location = it }, "Where is it")
            Heading("How serious")
            Choice(listOf("LOW" to "Low", "MEDIUM" to "Medium", "HIGH" to "High", "CRITICAL" to "Critical"), severity) { severity = it }
            if (severity == "CRITICAL") Note("Critical hazards notify the managers immediately.", tone = StatusColors.bad)
            Field(description, { description = it }, "Details (optional)", singleLine = false)
            PhotoPicker(photos)
            problem?.let { Note(it, tone = StatusColors.bad) }
            androidx.compose.material3.Button(
                enabled = biz != null && title.isNotBlank() && location.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        try {
                            graph.outbox.enqueue(
                                kind = OutboxItem.HAZARD,
                                path = "hazards/",
                                body = body(
                                    "client_uuid" to clientUuid,
                                    "business" to biz,
                                    "title" to title.trim(),
                                    "location" to location.trim(),
                                    "severity" to severity,
                                    "description" to description.trim(),
                                    "equipment" to equipment,
                                    "photos" to emptyList<String>(),
                                ),
                                label = "Hazard report: ${title.trim()}",
                                clientKey = clientUuid,
                                files = photos.map { QueuedFile(it.path, it.name, "image/jpeg", "HAZARD", biz, "photos.[]") },
                            )
                            nav.back()
                            graph.scope.launch { graph.outbox.flush() }
                            snack.showSnackbar("Hazard report saved. It is sent now, or as soon as the phone is online.")
                        } catch (e: ApiException) {
                            problem = e.message
                        }
                    }
                },
            ) { Text("Report hazard") }
        }
    }
}

// ---------- Overdue and critical screen start ----------
@Composable
fun AttentionScreen() {
    val graph = LocalGraph.current
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    val load = rememberLoad(business) { graph.api.get("hazards/attention/", mapOf("business" to business)).asObj() }
    ReloadOn(load, "hazard.updated")
    Page("Overdue and critical") { padding ->
        ListBody(padding) {
            item { BusinessPicker(Cap.SAFETY_VIEW, business, { business = it }) }
            item {
                LoadBox(load) { a ->
                    val c = a.obj("counts")
                    SectionCard {
                        KV("Open", c.int("open").toString())
                        KV("Overdue", c.int("overdue").toString(), strong = c.int("overdue") > 0)
                        KV("Critical and open", c.int("critical_open").toString(), strong = c.int("critical_open") > 0)
                        KV("Waiting for verification", c.int("awaiting_verification").toString())
                        KV("Not yet assigned", c.int("unassigned").toString())
                    }
                }
            }
            item { Heading("Overdue") }
            val overdue = load.data?.objs("overdue") ?: emptyList()
            if (load.data != null && overdue.isEmpty()) item { EmptyState("Nothing overdue.") }
            items(overdue, key = { "o" + it.int("id") }) { HazardRow(it) }
            item { Heading("Critical and still open") }
            val critical = load.data?.objs("critical_open") ?: emptyList()
            if (load.data != null && critical.isEmpty()) item { EmptyState("No open critical hazards.") }
            items(critical, key = { "c" + it.int("id") }) { HazardRow(it) }
        }
    }
}

// ========================================================================
// HAZARDS END
// ========================================================================
