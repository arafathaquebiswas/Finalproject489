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

private const val EQUIPMENT_CACHE = "equipment:all"

private fun severityLabel(s: String) = Fmt.label(s)

private fun statusLabel(s: String) = when (s) {
    "REPORTED" -> "Reported"
    "ASSIGNED" -> "Assigned"
    "RESOLVED" -> "Resolved, waiting for verification"
    "VERIFIED" -> "Verified and closed"
    else -> Fmt.label(s)
}

private fun categoryLabel(c: String) = if (c == "FIRE") "Fire safety" else if (c == "ELECTRICAL") "Electrical" else Fmt.label(c)

/**
 * True for scanned text that cannot be equipment, such as a website link: equipment codes have no
 * colons and fit in 40 characters. The server applies the same rule.
 */
internal fun isForeignCode(scanned: String): Boolean {
    val text = scanned.trim()
    return !text.uppercase().startsWith("SAFESTITCH:EQ:") && (":" in text || text.length > 40)
}

/** Finds equipment in the copy kept on this phone, for inspections without a connection. */
internal fun matchCached(list: List<JsonObject>, scanned: String, businessCode: (Int) -> String?): List<JsonObject> {
    val text = scanned.trim()
    if (text.uppercase().startsWith("SAFESTITCH:EQ:")) {
        val parts = text.split(":")
        if (parts.size != 4) return emptyList()
        return list.filter { it.str("code").equals(parts[3], true) && businessCode(it.int("business")).equals(parts[2], true) }
    }
    return list.filter { it.str("code").equals(text, true) }
}

// ---------------------------------------------------------------- QR scanning

/**
 * Label formats the scanner reads: SafeStitch QR labels, plus common barcodes, which carry
 * the equipment code (for example FE-001) that existing asset tags already print.
 */
internal val SCAN_FORMATS = listOf(
    BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX,
    BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
    BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.ITF,
)

/**
 * The camera's light values turned a quarter turn clockwise, packed without row padding.
 * Camera frames arrive sideways to a phone held upright; barcode readers scan along rows,
 * so a barcode held level in front of the phone is only readable after this turn.
 */
internal fun rotateLuminance(data: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        val row = y * rowStride
        for (x in 0 until width) out[x * height + (height - 1 - y)] = data[row + x]
    }
    return out
}

/** Camera preview that reads the first QR code or barcode it sees. Needs the camera permission. */
@Composable
fun QrScanner(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val done = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            provider?.unbindAll()
            executor.shutdown()
        }
    }
    AndroidView(
        factory = { ctx ->
            val view = PreviewView(ctx)
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to SCAN_FORMATS)) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val plane = image.planes[0]
                        val buffer = plane.buffer
                        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                        val w = image.width
                        val h = image.height
                        fun decode(data: ByteArray, dataWidth: Int, width: Int, height: Int): String? = try {
                            reader.decodeWithState(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(data, dataWidth, height, 0, 0, width, height, false)))).text
                        } catch (_: Exception) {
                            null // nothing readable this way round
                        } finally {
                            reader.reset()
                        }
                        val text = decode(bytes, plane.rowStride, w, h)
                            ?: decode(rotateLuminance(bytes, w, h, plane.rowStride), h, h, w)
                        if (text != null && done.compareAndSet(false, true)) ContextCompat.getMainExecutor(ctx).execute { onCode(text) }
                    } catch (_: Exception) {
                        // a frame that could not be read; the next one is tried
                    } finally {
                        image.close()
                    }
                }
                runCatching {
                    p.unbindAll()
                    p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            view
        },
        modifier = modifier,
    )
}

/** A QR label image for printing and sticking on the equipment. */
private fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
    return bmp
}

/** The printed label: the QR code with the equipment code and name under it, so people can read it too. */
private fun labelBitmap(payload: String, code: String, name: String): Bitmap {
    val width = 600
    val out = Bitmap.createBitmap(width, 760, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(AndroidColor.WHITE)
    canvas.drawBitmap(qrBitmap(payload, width), 0f, 0f, null)
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.BLACK
        textAlign = Paint.Align.CENTER
        textSize = 56f
        typeface = Typeface.DEFAULT_BOLD
    }
    canvas.drawText(code, width / 2f, 668f, paint)
    paint.textSize = 32f
    paint.typeface = Typeface.DEFAULT
    canvas.drawText(TextUtils.ellipsize(name, paint, width - 40f, TextUtils.TruncateAt.END).toString(), width / 2f, 728f, paint)
    return out
}

/** Opens the phone's print screen for the label; it can go to a printer or be saved as a PDF. */
private fun printLabel(context: Context, e: JsonObject) {
    PrintHelper(context).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }
        .printBitmap("SafeStitch label ${e.str("code")}", labelBitmap(e.str("qr_payload"), e.str("code"), e.str("name")))
}

// ---------------------------------------------------------------- safety home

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
private fun InspectionRow(i: JsonObject) {
    val nav = LocalNav.current
    ListRow(
        "${i.obj("equipment").str("code")} · ${i.obj("equipment").str("name")}",
        "${Fmt.dateTime(i.str("performed_at"))} · ${i.person("inspector")} · checklist v${i.obj("checklist").int("version")}" +
            if (i.int("critical_failures") > 0) " · ${i.int("critical_failures")} critical failures" else "",
        trailing = { StatusChip(i.str("result")) },
        onClick = { nav.go(Screen.Inspection(i.int("id"))) },
    )
}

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

// ---------------------------------------------------------------- inspection form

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

// ---------------------------------------------------------------- hazards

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

@Composable
fun EquipmentScreen(id: Int) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val me = currentMe()
    val scope = rememberCoroutineScope()
    val action = rememberAction()
    val load = rememberLoad(id) { graph.api.get("equipment/$id/").asObj() }
    var editing by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    Page(load.data?.str("code") ?: "Equipment", subtitle = load.data?.str("name")) { padding ->
        Body(padding) {
            LoadBox(load) { e ->
                SectionCard {
                    KV("Name", e.str("name"))
                    KV("Kind", categoryLabel(e.str("category")))
                    KV("Where", e.str("location"))
                    KV("Business", me.biz(e.int("business"))?.name ?: "")
                    KV("Checklist", "${e.obj("checklist").str("title")}, version ${e.obj("checklist").int("version")}")
                    KV("Open hazards", e.int("open_hazards").toString(), strong = e.int("open_hazards") > 0)
                    if (!e.bool("is_active")) Note("Retired: no longer inspected.", tone = StatusColors.warn)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (me.can(Cap.SAFETY_INSPECT, e.int("business")) && e.bool("is_active")) ActionButton("Inspect now", action) {
                        action.run {
                            val dao = graph.account?.db?.drafts() ?: return@run
                            val open = dao.openFor(id)
                            val uuid = open?.clientUuid ?: Fmt.newKey().also {
                                dao.upsert(InspectionDraft(it, id, e.int("business"), e.toString(), e.obj("checklist").toString(), startedAt = Fmt.isoNow()))
                            }
                            nav.go(Screen.Inspect(uuid))
                        }
                    }
                    if (me.can(Cap.SAFETY_REPORT, e.int("business"))) OutlinedButton(onClick = { nav.go(Screen.ReportHazard(e.int("business"), id)) }) { Text("Report hazard") }
                }
                SectionCard("QR label") {
                    val bmp = remember(e.str("qr_payload")) { qrBitmap(e.str("qr_payload")) }
                    Image(bmp.asImageBitmap(), "QR label for ${e.str("code")}", Modifier.size(200.dp))
                    Note(e.str("qr_payload"))
                    Note("Print this and stick it on the equipment. Inspectors scan it to open the right checklist.")
                    OutlinedButton(onClick = { printLabel(context, e) }, Modifier.fillMaxWidth()) { Text("Print label") }
                }
                if (me.can(Cap.SAFETY_ASSIGN, e.int("business"))) {
                    if (!editing) TextButton(onClick = { name = e.str("name"); location = e.str("location"); editing = true }) { Text("Edit details") }
                    else SectionCard("Edit") {
                        Field(name, { name = it }, "Name", error = action.field("name"))
                        Field(location, { location = it }, "Where it is", error = action.field("location"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("Save", action) { action.run("Saved") { graph.api.patch("equipment/$id/", body("name" to name, "location" to location)); editing = false; load.reload() } }
                            OutlinedButton(onClick = {
                                action.run(if (e.bool("is_active")) "Retired" else "Back in service") { graph.api.patch("equipment/$id/", body("is_active" to !e.bool("is_active"))); editing = false; load.reload() }
                            }) { Text(if (e.bool("is_active")) "Retire" else "Return to service") }
                        }
                    }
                }
                Heading("Recent inspections")
                val recent = e.objs("recent_inspections")
                if (recent.isEmpty()) EmptyState("Not inspected yet.")
                recent.forEach { InspectionRow(it) }
                HorizontalDivider()
                TextButton(onClick = { nav.go(Screen.Hazards("open")) }) { Text("All open hazards") }
            }
        }
    }
}
