package io.github.coki83.carservice.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.coki83.carservice.data.AppState
import io.github.coki83.carservice.data.DueCalculator
import io.github.coki83.carservice.data.DueStatus
import io.github.coki83.carservice.obd.Diagnostics
import io.github.coki83.carservice.obd.Dtc
import io.github.coki83.carservice.obd.ObdReport
import kotlinx.coroutines.launch

/** Last scan, kept while the app is open so switching tabs doesn't lose it. */
private val lastReport = mutableStateOf<ObdReport?>(null)

/** Check-engine codes and service status, read from the OBD-II adapter. */
@Composable
fun CarCheckScreen(state: AppState, contentPadding: PaddingValues) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by lastReport
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun act(label: String, action: suspend () -> Unit) {
        if (busy != null) return
        busy = label; error = null; info = null
        scope.launch {
            try { action() } catch (e: Diagnostics.ObdException) { error = e.message } catch (e: Exception) {
                error = "The adapter stopped answering (${e.message ?: e.javaClass.simpleName}). Try again."
            } finally { busy = null }
        }
    }
    fun scan() = act("Reading the car…") { report = Diagnostics.scan(ctx) }

    val btPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) scan() }
    fun scanWithPermission() {
        if (Build.VERSION.SDK_INT >= 31 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) btPerm.launch(Manifest.permission.BLUETOOTH_CONNECT) else scan()
    }

    val bad = statusColor(DueStatus.OVERDUE)
    val warn = statusColor(DueStatus.SOON)
    val ok = statusColor(DueStatus.OK)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Car check", style = MaterialTheme.typography.headlineMedium) }

        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val r = report
                    val answered = r != null && (r.milOn != null || r.stored.isNotEmpty() || r.odometerKm != null)
                    val (icon, color, title) = when {
                        r == null -> Triple(Icons.Default.Search, MaterialTheme.colorScheme.primary, "Not checked yet")
                        !answered -> Triple(Icons.Default.QuestionMark, warn, "The car did not answer")
                        r.milOn == true || r.stored.isNotEmpty() -> Triple(Icons.Default.Warning, bad, "Check engine: ${maxOf(r.stored.size, r.codeCount ?: 0)} code(s)")
                        r.pending.isNotEmpty() -> Triple(Icons.Default.Info, warn, "No warning light, ${r.pending.size} pending code(s)")
                        else -> Triple(Icons.Default.CheckCircle, ok, "No fault codes")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = color, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    r == null -> "Plug in the OBD-II adapter, turn the ignition on, then tap Read."
                                    !answered -> "Turn the ignition on (engine may be running) and try again."
                                    else -> "Read at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(r.time))
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (busy != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(busy!!, style = MaterialTheme.typography.bodySmall)
                    }
                    error?.let { Text(it, color = bad, style = MaterialTheme.typography.bodyMedium) }
                    info?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { scanWithPermission() }, enabled = busy == null) {
                            Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Read")
                        }
                        val hasCodes = r != null && (r.milOn == true || r.stored.isNotEmpty() || r.pending.isNotEmpty())
                        OutlinedButton(onClick = { confirmClear = true }, enabled = busy == null && hasCodes) {
                            Icon(Icons.Default.DeleteSweep, null); Spacer(Modifier.width(6.dp)); Text("Clear codes")
                        }
                    }
                }
            }
        }

        report?.let { r ->
            if (r.stored.isNotEmpty()) item { CodeCard("Stored codes (check engine)", r.stored, bad) }
            if (r.pending.isNotEmpty()) item { CodeCard("Pending codes (seen once, light not on yet)", r.pending, warn) }
            if (r.permanent.isNotEmpty()) item { CodeCard("Permanent codes (clear by themselves once the car re-tests OK)", r.permanent, MaterialTheme.colorScheme.onSurfaceVariant) }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        InfoRow(Icons.Default.Speed, "Odometer from the car",
                            r.odometerKm?.let { DueCalculator.formatKm(it.toInt()) + " km (app updated)" } ?: "Not reported by this car")
                        InfoRow(Icons.Default.Route, "Driven since codes were cleared",
                            r.distanceSinceClearKm?.let { DueCalculator.formatKm(it) + " km" } ?: "Not reported")
                        if (r.distanceWithMilKm != null) InfoRow(Icons.Default.Warning, "Driven with the light on", DueCalculator.formatKm(r.distanceWithMilKm) + " km")
                    }
                }
            }
        }

        item {
            val due = DueCalculator.all(state).filter { it.status != DueStatus.OK }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text("SERVICE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                    if (due.isEmpty()) InfoRow(Icons.Default.CheckCircle, "Nothing due", "At ${DueCalculator.formatKm(state.vehicle.odometerKm.toInt())} km")
                    due.forEach { d ->
                        ListItem(
                            leadingContent = { Icon(itemIcon(d.item.id), null, tint = statusColor(d.status)) },
                            headlineContent = { Text(d.item.name) },
                            supportingContent = { Text(DueCalculator.describe(d)) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                    Text(
                        "Generic OBD-II does not carry the car's own service-minder data, so the service list comes from your " +
                            "intervals in this app. If your car reports its odometer, reading it here keeps the km correct.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        icon = { Icon(Icons.Default.DeleteSweep, null) },
        title = { Text("Clear check-engine codes?") },
        text = {
            Text(
                "This turns the warning light off and erases the stored codes, freeze-frame data and the emissions " +
                    "readiness tests. It does not fix the fault: if it is still there the light comes back.\n\n" +
                    "Do it with the ignition on and the engine off. Note the codes first if a garage may need them. " +
                    "Readiness tests take some driving to complete again, so don't clear right before an inspection (TÜV/HU)."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                act("Clearing codes…") {
                    val (cleared, after) = Diagnostics.clear(ctx)
                    report = after
                    info = if (cleared) "Codes cleared." else "The car did not confirm. Some cars only clear with the engine off and ignition on."
                }
            }) { Text("Clear codes", color = bad) }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
private fun CodeCard(title: String, codes: List<Dtc>, color: Color) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = color,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
            codes.forEach { c ->
                ListItem(
                    headlineContent = { Text(c.code, style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(c.description ?: "Unknown code") },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String) {
    ListItem(
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = { Text(value) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
