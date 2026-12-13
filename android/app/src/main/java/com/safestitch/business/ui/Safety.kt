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
// SAFETY START
// Safety screen with its tabs, and adding equipment.
// ========================================================================

private const val EQUIPMENT_CACHE = "equipment:all"

internal fun severityLabel(s: String) = Fmt.label(s)

internal fun statusLabel(s: String) = when (s) {
    "REPORTED" -> "Reported"
    "ASSIGNED" -> "Assigned"
    "RESOLVED" -> "Resolved, waiting for verification"
    "VERIFIED" -> "Verified and closed"
    else -> Fmt.label(s)
}

internal fun categoryLabel(c: String) = if (c == "FIRE") "Fire safety" else if (c == "ELECTRICAL") "Electrical" else Fmt.label(c)

// ---------- Safety screen (tabs, scan, add equipment) start ----------
@Composable
fun SafetyScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    var tab by rememberSaveable { mutableStateOf(if (me.can(Cap.SAFETY_INSPECT)) "inspect" else "hazards") }
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var cameraRefused by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var offlineList by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val drafts by (graph.account?.db?.drafts()?.observeOpen() ?: emptyFlow()).collectAsState(emptyList())
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraRefused = !granted
        if (granted) scanning = true else action.error = "Camera permission is off. Type the code from the label instead, or allow the camera in Settings."
    }
    val equipment = rememberLoad(business) {
        val cache = graph.account?.db?.cache()
        try {
            val list = graph.api.get("equipment/", mapOf("business" to business)).asObjs()
            if (business == null) cache?.put(CacheEntry(EQUIPMENT_CACHE, JsonArray(list).toString()))
            offlineList = false
            list
        } catch (e: ApiException) {
            val cached = if (e.isNetwork) cache?.get(EQUIPMENT_CACHE) else null
            if (cached == null) throw e
            offlineList = true
            parseJson(cached.json).asObjs().filter { business == null || it.int("business") == business }
        }
    }
    val inspections = rememberLoad(business, tab) { if (tab == "inspections") graph.api.get("inspections/", mapOf("business" to business)).asObjs() else emptyList() }
    LaunchedEffect(Unit) { graph.outbox.sent.collect { if (it.item.kind == OutboxItem.INSPECTION) { inspections.reload(); equipment.reload() } } }

    suspend fun startInspection(e: JsonObject) {
        val dao = graph.account?.db?.drafts() ?: return
        val open = dao.openFor(e.int("id"))
        if (open != null) {
            nav.go(Screen.Inspect(open.clientUuid))
            return
        }
        if (!me.can(Cap.SAFETY_INSPECT, e.int("business"))) throw ApiException(403, "You are not an inspector in this business.")
        val uuid = Fmt.newKey()
        dao.upsert(
            InspectionDraft(
                clientUuid = uuid,
                equipmentId = e.int("id"),
                businessId = e.int("business"),
                equipmentJson = e.toString(),
                checklistJson = e.obj("checklist").toString(),
                startedAt = Fmt.isoNow(),
            ),
        )
        nav.go(Screen.Inspect(uuid))
    }

    fun lookup(text: String) = action.run {
        val found = try {
            graph.api.get("equipment/lookup/", mapOf("code" to text.trim())).asObj()
        } catch (e: ApiException) {
            if (!e.isNetwork) throw e
            if (isForeignCode(text)) throw ApiException(400, "This is not a SafeStitch equipment label or code.")
            val cached = graph.account?.db?.cache()?.get(EQUIPMENT_CACHE) ?: throw ApiException(0, "No connection, and the equipment list has not been saved on this phone yet. Open Safety once while online.")
            val matches = matchCached(parseJson(cached.json).asObjs(), text) { id -> me.biz(id)?.code }
            when (matches.size) {
                1 -> matches.first()
                0 -> throw ApiException(404, "No equipment with this code in the list saved on this phone.")
                else -> throw ApiException(400, "This code exists in more than one business. Scan the QR label instead.")
            }
        }
        code = ""
        startInspection(found)
    }

    Page(
        "Safety",
        fab = {
            if (me.can(Cap.SAFETY_REPORT)) ExtendedFloatingActionButton(onClick = { nav.go(Screen.ReportHazard(business)) }, icon = { Icon(Icons.Filled.Warning, null) }, text = { Text("Report hazard") })
        },
    ) { padding ->
        ListBody(padding) {
            item { BusinessPicker(null, business, { business = it }) }
            item {
                Choice(
                    buildList {
                        if (me.can(Cap.SAFETY_INSPECT)) add("inspect" to "Inspect")
                        add("hazards" to "Hazards")
                        add("equipment" to "Equipment")
                        // The server shows inspections only to safety viewers and to the inspector who did them.
                        if (me.canAny(Cap.SAFETY_VIEW, Cap.SAFETY_INSPECT)) add("inspections" to "Inspections")
                    },
                    tab,
                ) { tab = it }
            }
            when (tab) {
                "inspect" -> {
                    item {
                        SectionCard("Inspect fire or electrical equipment") {
                            if (scanning) {
                                QrScanner({ scanned -> scanning = false; lookup(scanned) }, Modifier.fillMaxWidth().height(280.dp))
                                TextButton(onClick = { scanning = false }) { Text("Stop scanning") }
                            } else {
                                OutlinedButton(onClick = {
                                    action.error = null
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        cameraRefused = false
                                        scanning = true
                                    } else cameraPermission.launch(Manifest.permission.CAMERA)
                                }, Modifier.fillMaxWidth()) { Text("Scan the QR label or barcode") }
                                // Once a refusal is final, Android stops asking: the camera can only be allowed in Settings.
                                if (cameraRefused) TextButton(onClick = { openAppSettings(context) }) { Text("Allow the camera in Settings") }
                            }
                            Field(code, { code = it }, "Or type the equipment code, such as FE-012")
                            ActionButton("Start inspection", action, Modifier.fillMaxWidth(), enabled = code.isNotBlank()) { lookup(code) }
                            action.error?.let { Note(it, tone = StatusColors.bad) }
                            Note("Answers are saved on this phone as you go, so an inspection can be finished and submitted without a connection. It is sent when the phone is back online.")
                        }
                    }
                    if (drafts.isNotEmpty()) item { Heading("Unfinished inspections on this phone") }
                    items(drafts, key = { it.clientUuid }) { d ->
                        val e = runCatching { parseJson(d.equipmentJson).asObj() }.getOrNull()
                        ListRow(
                            "${e?.str("code")} · ${e?.str("name")}",
                            "Started ${Fmt.dateTime(d.startedAt)} · ${e?.str("location")}",
                            onClick = { nav.go(Screen.Inspect(d.clientUuid)) },
                        )
                    }
                }
                "hazards" -> item {
                    SectionCard("Hazards") {
                        ListRow("Open hazards", onClick = { nav.go(Screen.Hazards("open")) })
                        ListRow("Assigned to me", onClick = { nav.go(Screen.Hazards("mine")) })
                        ListRow("Reported by me", onClick = { nav.go(Screen.Hazards("reported")) })
                        if (me.can(Cap.SAFETY_VIEW)) {
                            ListRow("Overdue and critical", onClick = { nav.go(Screen.Attention) })
                            ListRow("Waiting for verification", onClick = { nav.go(Screen.Hazards("awaiting")) })
                            ListRow("Closed", onClick = { nav.go(Screen.Hazards("verified")) })
                        }
                    }
                }
                "equipment" -> {
                    if (offlineList) item { Note("No connection: showing the list saved on this phone.", tone = StatusColors.warn) }
                    if (me.can(Cap.SAFETY_ASSIGN)) item { OutlinedButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, null); Text(" Add equipment") } }
                    item { LoadBox(equipment) { if (it.isEmpty()) EmptyState("No equipment registered yet.") } }
                    items(equipment.data ?: emptyList(), key = { it.int("id") }) { e ->
                        val last = e.objOrNull("last_inspection")
                        ListRow(
                            "${e.str("code")} · ${e.str("name")}",
                            "${me.biz(e.int("business"))?.code} · ${categoryLabel(e.str("category"))} · ${e.str("location")} · " +
                                (last?.let { "last checked ${Fmt.date(it.str("performed_at"))}" } ?: "never inspected"),
                            trailing = {
                                when {
                                    e.int("open_hazards") > 0 -> StatusChip("FAIL", Fmt.count(e.int("open_hazards"), "open hazard"))
                                    last != null -> StatusChip(last.str("result"))
                                }
                            },
                            onClick = { nav.go(Screen.EquipmentDetail(e.int("id"))) },
                        )
                    }
                }
                "inspections" -> {
                    item { LoadBox(inspections) { if (it.isEmpty()) EmptyState("No inspections yet.") } }
                    items(inspections.data ?: emptyList(), key = { it.int("id") }) { i -> InspectionRow(i) }
                }
            }
        }
    }
    if (adding) AddEquipmentDialog(onDone = { adding = false; equipment.reload() })
}

@Composable
internal fun InspectionRow(i: JsonObject) {
    val nav = LocalNav.current
    ListRow(
        "${i.obj("equipment").str("code")} · ${i.obj("equipment").str("name")}",
        "${Fmt.dateTime(i.str("performed_at"))} · ${i.person("inspector")} · checklist v${i.obj("checklist").int("version")}" +
            if (i.int("critical_failures") > 0) " · ${i.int("critical_failures")} critical failures" else "",
        trailing = { StatusChip(i.str("result")) },
        onClick = { nav.go(Screen.Inspection(i.int("id"))) },
    )
}

// ---------- Add equipment dialog start ----------
@Composable
private fun AddEquipmentDialog(onDone: () -> Unit) {
    val graph = LocalGraph.current
    val action = rememberAction()
    var business by rememberSaveable { mutableStateOf<Int?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("FIRE") }
    var location by rememberSaveable { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Add equipment") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BusinessPicker(Cap.SAFETY_ASSIGN, business, { business = it }, allowAll = false)
                Choice(listOf("FIRE" to "Fire safety", "ELECTRICAL" to "Electrical"), category) { category = it }
                Field(code, { code = it.uppercase() }, "Code on the label, such as FE-012", error = action.field("code"))
                Field(name, { name = it }, "Name", error = action.field("name"))
                Field(location, { location = it }, "Where it is", error = action.field("location"))
            }
        },
        confirmButton = {
            ActionButton("Add", action, enabled = business != null && code.isNotBlank() && name.isNotBlank() && location.isNotBlank()) {
                action.run("Equipment added") {
                    graph.api.post("equipment/", body("business" to business, "code" to code.trim(), "name" to name.trim(), "category" to category, "location" to location.trim()))
                    onDone()
                }
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

// ========================================================================
// SAFETY END
// ========================================================================
