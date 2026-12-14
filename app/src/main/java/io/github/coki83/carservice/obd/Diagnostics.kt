package io.github.coki83.carservice.obd

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.coki83.carservice.data.Store
import io.github.coki83.carservice.tracking.TrackingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the car told us in one scan. A null field means the car did not answer that question. */
data class ObdReport(
    val time: Long = System.currentTimeMillis(),
    val milOn: Boolean? = null,
    val codeCount: Int? = null,
    val stored: List<Dtc> = emptyList(),
    val pending: List<Dtc> = emptyList(),
    val permanent: List<Dtc> = emptyList(),
    val odometerKm: Double? = null,
    val distanceSinceClearKm: Int? = null,
    val distanceWithMilKm: Int? = null,
)

/**
 * Reads and clears check-engine codes through the chosen ELM327 adapter. Uses the running trip's
 * connection when there is one (an adapter only takes one connection), otherwise opens its own.
 */
object Diagnostics {

    class ObdException(message: String) : Exception(message)

    suspend fun scan(context: Context): ObdReport = withAdapter(context) { elm ->
        val mil = runCatching { elm.milStatus() }.getOrNull()
        val stored = runCatching { elm.troubleCodes(0x03) }.getOrDefault(emptyList())
        val pending = runCatching { elm.troubleCodes(0x07) }.getOrDefault(emptyList())
        val permanent = runCatching { elm.troubleCodes(0x0A) }.getOrDefault(emptyList())
        val odo = runCatching { elm.odometerKm() }.getOrNull()?.takeIf { it > 0 }
        ObdReport(
            milOn = mil?.milOn,
            codeCount = mil?.codeCount,
            stored = stored,
            pending = pending - stored.toSet(),
            permanent = permanent,
            odometerKm = odo,
            distanceSinceClearKm = runCatching { elm.distanceSinceClearKm() }.getOrNull(),
            distanceWithMilKm = runCatching { elm.distanceWithMilKm() }.getOrNull()?.takeIf { mil?.milOn == true },
        ).also { r ->
            // The car knows its real odometer: keep the app's km in step (only ever forwards).
            if (r.odometerKm != null) {
                val store = Store.get(context)
                if (r.odometerKm > store.state.value.vehicle.odometerKm) store.setOdometer(r.odometerKm)
            }
        }
    }

    /** Clear codes, then scan again so the screen shows what is left (permanent codes stay until the car re-tests). */
    suspend fun clear(context: Context): Pair<Boolean, ObdReport> {
        val ok = withAdapter(context) { it.clearTroubleCodes() }
        return ok to scan(context)
    }

    @Suppress("MissingPermission")
    private suspend fun <T> withAdapter(context: Context, block: (Elm327) -> T): T = withContext(Dispatchers.IO) {
        TrackingService.shared?.takeIf { it.isConnected }?.let { return@withContext block(it) }

        val address = Store.get(context).state.value.settings.obdAddress
            ?: throw ObdException("Choose your OBD-II adapter in Settings first.")
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) throw ObdException("Allow \"Nearby devices\" so the app can talk to the adapter.")
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw ObdException("This phone has no Bluetooth.")
        if (!adapter.isEnabled) throw ObdException("Turn Bluetooth on.")

        val elm = Elm327(address)
        try {
            try {
                elm.connect(adapter)
            } catch (e: Exception) {
                throw ObdException("Could not reach the adapter. Is it plugged in and the ignition on?")
            }
            block(elm)
        } finally {
            elm.close()
        }
    }
}
