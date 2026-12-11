package com.safestitch.business.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.safestitch.business.AppGraph
import com.safestitch.business.data.ApiException
import com.safestitch.business.data.Biz
import com.safestitch.business.data.Fmt
import com.safestitch.business.data.Me
import com.safestitch.business.data.int
import com.safestitch.business.data.str
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

// ---------------------------------------------------------------- shared state

val LocalGraph = compositionLocalOf<AppGraph> { error("No AppGraph") }
val LocalNav = compositionLocalOf<Navigator> { error("No Navigator") }
val LocalSnack = compositionLocalOf { SnackbarHostState() }

@Composable
fun currentMe(): Me = LocalGraph.current.me.value ?: error("Not signed in")

/** Shows a short message at the bottom of the screen. */
fun CoroutineScope.toast(snack: SnackbarHostState, text: String) {
    launch { snack.showSnackbar(text) }
}

// ---------------------------------------------------------------- loading

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
    data class Failed(val message: String, val offline: Boolean) : Load<Nothing>
}

class LoadHandle<T> {
    var state: Load<T> by mutableStateOf(Load.Loading)
    var version by mutableIntStateOf(0)
    var refreshing by mutableStateOf(false)
    fun reload() {
        version++
    }
    val data: T? get() = (state as? Load.Ready<T>)?.data
}

/** Loads data when the keys change; [LoadHandle.reload] fetches again while keeping old data on screen. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, fetch: suspend () -> T): LoadHandle<T> {
    val handle = remember(*keys) { LoadHandle<T>() }
    LaunchedEffect(handle, handle.version) {
        handle.refreshing = true
        try {
            handle.state = Load.Ready(fetch())
        } catch (e: ApiException) {
            if (handle.state !is Load.Ready || e.status != 0) handle.state = Load.Failed(e.message, e.isNetwork)
        } finally {
            handle.refreshing = false
        }
    }
    return handle
}

/** Reloads when the server pushes one of [kinds] (for example "order.updated"). */
@Composable
fun ReloadOn(handle: LoadHandle<*>, vararg kinds: String, filter: (JsonObject) -> Boolean = { true }) {
    val graph = LocalGraph.current
    LaunchedEffect(handle) {
        graph.events.collect { if (it.kind in kinds && filter(it.payload)) handle.reload() }
    }
}

@Composable
fun <T> LoadBox(handle: LoadHandle<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    when (val s = handle.state) {
        is Load.Loading -> Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Load.Failed -> ErrorBox(s.message, modifier) { handle.reload() }
        is Load.Ready -> content(s.data)
    }
}

@Composable
fun ErrorBox(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        if (retry != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = retry) { Text("Try again") }
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
}

// ---------------------------------------------------------------- actions

/** Runs a server call from a button: shows progress, blocks double taps, reports the error. */
class Action(private val scope: CoroutineScope, private val snack: SnackbarHostState) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
    /** HTTP status of the last failure (409 = someone else changed it first, or a booking clash). */
    var status by mutableIntStateOf(0)

    fun field(name: String): String? = fieldErrors[name]

    fun run(success: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        status = 0
        fieldErrors = emptyMap()
        scope.launch {
            try {
                block()
                if (success != null) snack.showSnackbar(success)
            } catch (e: ApiException) {
                error = e.message
                status = e.status
                fieldErrors = e.fieldErrors
                snack.showSnackbar(e.message)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberAction(): Action {
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    return remember { Action(scope, snack) }
}

@Composable
fun ActionButton(text: String, action: Action, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !action.busy,
        modifier = modifier,
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
    ) {
        if (action.busy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
        }
        Text(text)
    }
}

// ---------------------------------------------------------------- page layout

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val nav = LocalNav.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                    }
                },
                navigationIcon = {
                    if (nav.canGoBack) IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = actions,
            )
        },
        snackbarHost = { SnackbarHost(LocalSnack.current) },
        floatingActionButton = fab,
        content = content,
    )
}

/** A scrolling form or detail page body. */
@Composable
fun Body(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** A scrolling list page body. */
@Composable
fun ListBody(padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun KV(label: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        // At most half the row, so a long value wraps instead of squeezing the label into a column of letters.
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, tone: Color = MaterialTheme.colorScheme.outline) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = tone)
}

// ---------------------------------------------------------------- status

fun toneOf(status: String): Color = when (status.uppercase()) {
    "CONFIRMED", "PAID", "PASS", "VERIFIED", "COMPLETED", "BOOKED", "ACTIVE", "READY", "ENDED", "ACCEPTED", "AVAILABLE", "OK", "SENT", "DELIVERED", "READ" -> StatusColors.good
    "REJECTED", "OVERDUE", "FAIL", "CRITICAL", "CANCELLED", "DECLINED", "MISSED", "HIGH", "MISSING", "FAILED", "MISSING_COSTS" -> StatusColors.bad
    "PENDING", "OPEN", "ASSIGNED", "REQUESTED", "AWAITING_BUYER", "PART_PAID", "RESOLVED", "REPORTED", "IN_PROGRESS", "RINGING", "MEDIUM", "PROSPECT", "UPLOADED" -> StatusColors.warn
    "INACTIVE", "SUPERSEDED", "LOW", "NA" -> StatusColors.muted
    else -> StatusColors.info
}

@Composable
fun StatusChip(status: String, label: String? = null) {
    val tone = toneOf(status)
    Surface(color = tone.copy(alpha = 0.12f), shape = MaterialTheme.shapes.small) {
        Text(label ?: Fmt.label(status), Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = tone, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun CountBadge(count: Int) {
    if (count <= 0) return
    Surface(color = MaterialTheme.colorScheme.error, shape = MaterialTheme.shapes.extraLarge) {
        Text(if (count > 99) "99+" else count.toString(), Modifier.padding(horizontal = 7.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelSmall)
    }
}

// ---------------------------------------------------------------- inputs

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    password: Boolean = false,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        enabled = enabled,
    )
}

/** A date typed as YYYY-MM-DD or picked from a calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null) {
    var open by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text("YYYY-MM-DD") },
        modifier = modifier.fillMaxWidth(),
        isError = error != null || (value.isNotBlank() && Fmt.parseDate(value) == null),
        supportingText = (error ?: if (value.isNotBlank() && Fmt.parseDate(value) == null) "Use the format YYYY-MM-DD" else null)?.let { { Text(it) } },
        trailingIcon = { IconButton(onClick = { open = true }) { Icon(Icons.Filled.DateRange, "Choose a date") } },
        singleLine = true,
    )
    if (open) {
        val initial = Fmt.parseDate(value) ?: Fmt.today()
        val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
fun <T> Dropdown(
    label: String,
    options: List<T>,
    selected: T?,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = selected?.let(labelOf) ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { open = true }.semantics { contentDescription = "Choose $label" })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (options.isEmpty()) DropdownMenuItem(text = { Text("Nothing to choose") }, onClick = { open = false })
            options.forEach { option ->
                DropdownMenuItem(text = { Text(labelOf(option)) }, onClick = { onSelect(option); open = false })
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, supporting: String? = null) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Note(supporting)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    ChipRow {
        options.forEach { (value, text) -> FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(text) }) }
    }
}

/**
 * Chooses the business a screen works on, from the businesses where the person has [cap].
 * With [allowAll], null means "all of my businesses".
 */
@Composable
fun BusinessPicker(cap: String?, selected: Int?, onSelect: (Int?) -> Unit, allowAll: Boolean = true) {
    val me = currentMe()
    val list: List<Biz> = if (cap == null) me.businesses else me.with(cap)
    LaunchedEffect(list, allowAll) {
        if (!allowAll && selected == null && list.isNotEmpty()) onSelect(list.first().id)
    }
    if (list.size <= 1 && allowAll) return
    ChipRow {
        if (allowAll) FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(if (me.isMainBoss) "All businesses" else "All mine") })
        list.forEach { b -> FilterChip(selected = selected == b.id, onClick = { onSelect(b.id) }, label = { Text(b.code) }) }
    }
}

// ---------------------------------------------------------------- dialogs

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Asks for a short text such as a reason; [required] keeps OK disabled until something is typed. */
@Composable
fun InputDialog(title: String, label: String, onSubmit: (String) -> Unit, onDismiss: () -> Unit, required: Boolean = true, confirm: String = "OK", text: String? = null) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (text != null) Text(text)
                Field(value, { value = it }, label, singleLine = false)
            }
        },
        confirmButton = { TextButton(enabled = !required || value.isNotBlank(), onClick = { onSubmit(value.trim()); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows a one-time temporary password. It is not stored anywhere on the phone. */
@Composable
fun SecretDialog(title: String, username: String, secret: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KV("Username", username, strong = true)
                KV("Temporary password", secret, strong = true)
                Note("Give these to the person privately. This password is shown only once; they must choose a new one when they first sign in.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("Temporary password", secret))
            }) { Text("Copy password") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

// ---------------------------------------------------------------- files and photos

/** Downloads a stored file and opens it with an app on the phone. */
suspend fun openRemoteFile(context: Context, graph: AppGraph, fileId: String, name: String) {
    val downloaded = graph.api.download("files/$fileId/")
    val uri = writeExport(context, downloaded.bytes, name.ifBlank { downloaded.fileName })
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, downloaded.contentType.substringBefore(';'))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(downloaded.contentType).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Saves bytes in the app's export cache and returns a content:// address other apps may read. */
suspend fun writeExport(context: Context, bytes: ByteArray, name: String): Uri = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
    val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "file" }
    val file = File(dir, safe)
    file.writeBytes(bytes)
    FileProvider.getUriForFile(context, context.packageName + ".files", file)
}

/** Downloads an .xlsx export and offers to open or share it. */
suspend fun shareWorkbook(context: Context, graph: AppGraph, path: String, query: Map<String, Any?>) {
    val downloaded = graph.api.download(path, query)
    val uri = writeExport(context, downloaded.bytes, downloaded.fileName)
    val type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, downloaded.fileName).putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(view)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Copies something the person picked (gallery, files) into a private file. */
suspend fun copyIn(context: Context, uri: Uri, target: File): File = withContext(Dispatchers.IO) {
    context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        ?: throw ApiException(400, "That file could not be read.")
    target
}

fun displayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: "file"
    }
    return uri.lastPathSegment ?: "file"
}

/** Re-encodes a photo upright at most 1600 px wide or high, as JPEG, to keep uploads small. */
suspend fun shrinkPhoto(file: File): File = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3200) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching
        val rotation = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val scale = minOf(1f, 1600f / maxOf(bitmap.width, bitmap.height))
        val matrix = Matrix().apply { postRotate(rotation); postScale(scale, scale) }
        val out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }
    file
}

/** Opens this app's page in the phone's Settings, where a refused permission can be allowed again. */
fun openAppSettings(context: Context) {
    val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    // Opened from a screen it stays in this app's task, so Back returns here rather than into
    // whatever Settings pages were open before.
    var c = context
    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
    if (c !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    c.startActivity(intent)
}

/**
 * Camera capture into this account's private photo folder. Returns a function that opens the camera.
 *
 * The app declares the camera permission (for QR scanning), so Android refuses to start the camera
 * app while that permission is refused. The permission is therefore asked for first; if it stays
 * refused, the person is told how to continue instead of the app closing.
 */
@Composable
fun rememberTakePhoto(onPhoto: (File) -> Unit): () -> Unit {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = pending
        pending = null
        if (ok && path != null) scope.launch { onPhoto(shrinkPhoto(File(path))) }
    }

    fun refused() {
        scope.launch {
            val choice = snack.showSnackbar(
                "Camera permission is off. Use Choose photo, or allow the camera in Settings.",
                actionLabel = "Settings",
                withDismissAction = true,
            )
            if (choice == SnackbarResult.ActionPerformed) openAppSettings(context)
        }
    }

    fun openCamera() {
        val dir = graph.account?.photos ?: return
        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        pending = file.path
        try {
            launcher.launch(FileProvider.getUriForFile(context, context.packageName + ".files", file))
        } catch (e: SecurityException) {
            pending = null
            refused()
        } catch (e: ActivityNotFoundException) {
            pending = null
            scope.launch { snack.showSnackbar("This phone has no camera app. Use Choose photo instead.") }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else refused()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
        else permission.launch(Manifest.permission.CAMERA)
    }
}

/** Picks an image from the gallery into this account's private photo folder. */
@Composable
fun rememberPickPhoto(onPhoto: (File) -> Unit): () -> Unit {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val dir = graph.account?.photos
        if (uri != null && dir != null) scope.launch {
            runCatching { onPhoto(shrinkPhoto(copyIn(context, uri, File(dir, "photo-${System.currentTimeMillis()}.jpg")))) }
        }
    }
    return { launcher.launch("image/*") }
}

@Composable
fun FileLink(file: JsonObject?, label: String? = null) {
    if (file == null || file.str("id").isEmpty()) return
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    TextButton(onClick = {
        scope.launch {
            try {
                openRemoteFile(context, graph, file.str("id"), file.str("name"))
            } catch (e: ApiException) {
                snack.showSnackbar(e.message)
            } catch (e: ActivityNotFoundException) {
                snack.showSnackbar("No app on this phone can open this file.")
            }
        }
    }) { Text(label ?: "📎 ${file.str("name")} (${Fmt.fileSize(file.int("size").toLong())})") }
}

// ---------------------------------------------------------------- charts

data class Point(val label: String, val value: Double?)

/**
 * Vertical bars. Missing values (null) are drawn as a gap marked "no data", never as zero.
 * The chart also has a text description, and [showTable] lists the exact figures.
 */
@Composable
fun BarChart(points: List<Point>, describe: String, format: (Double) -> String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    if (points.isEmpty()) {
        EmptyState("No data for this chart.")
        return
    }
    val max = points.mapNotNull { it.value }.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0 } ?: 1.0
    val hasNegative = points.any { (it.value ?: 0.0) < 0 }
    val outline = MaterialTheme.colorScheme.outline
    val bad = StatusColors.bad
    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = describe },
        ) {
            val n = points.size
            val slot = size.width / n
            val barW = slot * 0.7f
            val zeroY = if (hasNegative) size.height / 2 else size.height
            val scale = (if (hasNegative) size.height / 2 else size.height) / max.toFloat()
            drawLine(outline, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1f)
            points.forEachIndexed { i, p ->
                val x = i * slot + (slot - barW) / 2
                val v = p.value
                if (v == null) {
                    drawRect(outline.copy(alpha = 0.25f), Offset(x, zeroY - 6f), Size(barW, 6f), style = Stroke(width = 2f))
                } else {
                    val h = (kotlin.math.abs(v) * scale).toFloat()
                    val top = if (v >= 0) zeroY - h else zeroY
                    drawRect(if (v >= 0) color else bad, Offset(x, top), Size(barW, h.coerceAtLeast(1f)))
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val step = maxOf(1, points.size / 6)
            points.forEachIndexed { i, p ->
                Text(if (i % step == 0) p.label else "", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Clip, color = outline)
            }
        }
        ChartTable(points, format)
    }
}

/** Two or three series as lines, for example sales and profit by month. */
@Composable
fun LineChart(labels: List<String>, series: List<Pair<String, List<Double?>>>, describe: String, format: (Double) -> String) {
    if (labels.isEmpty()) {
        EmptyState("No data for this chart.")
        return
    }
    val colors = listOf(MaterialTheme.colorScheme.primary, StatusColors.good, StatusColors.warn, StatusColors.bad)
    val all = series.flatMap { it.second }.filterNotNull()
    val max = all.maxOrNull() ?: 1.0
    val min = minOf(0.0, all.minOrNull() ?: 0.0)
    val range = (max - min).takeIf { it > 0 } ?: 1.0
    val outline = MaterialTheme.colorScheme.outline
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = describe }) {
            val stepX = if (labels.size > 1) size.width / (labels.size - 1) else size.width
            fun y(v: Double) = (size.height - ((v - min) / range * size.height)).toFloat()
            drawLine(outline, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1f)
            series.forEachIndexed { si, (_, values) ->
                val path = Path()
                var started = false
                values.forEachIndexed { i, v ->
                    if (v == null) {
                        started = false // a gap: missing data is not drawn as zero
                    } else {
                        val x = i * stepX
                        if (!started) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
                        started = true
                        drawCircle(colors[si % colors.size], 4f, Offset(x, y(v)))
                    }
                }
                drawPath(path, colors[si % colors.size], style = Stroke(width = 3f))
            }
        }
        ChipRow {
            series.forEachIndexed { si, (name, _) -> Text("● $name", color = colors[si % colors.size], style = MaterialTheme.typography.labelMedium) }
        }
        var table by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { table = !table }) { Text(if (table) "Hide figures" else "Show figures") }
        if (table) {
            labels.forEachIndexed { i, label ->
                Text("$label: " + series.joinToString("; ") { (name, values) -> "$name ${values.getOrNull(i)?.let(format) ?: "no data"}" }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ChartTable(points: List<Point>, format: (Double) -> String) {
    var table by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { table = !table }) { Text(if (table) "Hide figures" else "Show figures") }
    if (table) {
        points.forEach { KV(it.label, it.value?.let(format) ?: "No data") }
        HorizontalDivider()
    }
}

fun Point(label: String, value: String?): Point = Point(label, value?.toDoubleOrNull())

@Composable
fun Gap(h: Int = 8) = Spacer(Modifier.height(h.dp))

fun LocalDate.iso(): String = toString()
