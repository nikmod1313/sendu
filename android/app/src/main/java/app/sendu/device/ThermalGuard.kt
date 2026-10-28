package app.sendu.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Heat { NORMAL, WARM, HOT }

/**
 * How hot the phone is, so Sendu can back off. The camera already heats the phone; Sendu's own work
 * (encrypting, uploading, watching for the camera) must never push it over the edge.
 *
 * Uses Android's thermal status, plus battery temperature because some phones never report thermal status.
 */
class ThermalGuard(private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val _level = MutableStateFlow(Heat.NORMAL)
    val level: StateFlow<Heat> = _level

    init {
        power.addThermalStatusListener(ContextCompat.getMainExecutor(context)) { refresh() }
        refresh()
    }

    /** Re-reads the sensors; cheap (no polling of its own). */
    fun refresh(): Heat = combine(fromThermalStatus(power.currentThermalStatus), fromBattery(batteryTempC()))
        .also { _level.value = it }

    private fun batteryTempC(): Float? {
        val i: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: return null
        return if (tenths == Int.MIN_VALUE) null else tenths / 10f
    }

    companion object {
        const val WARM_BATTERY_C = 41f
        const val HOT_BATTERY_C = 44f

        fun fromThermalStatus(status: Int): Heat = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> Heat.HOT
            status >= PowerManager.THERMAL_STATUS_MODERATE -> Heat.WARM
            else -> Heat.NORMAL
        }

        fun fromBattery(celsius: Float?): Heat = when {
            celsius == null -> Heat.NORMAL
            celsius >= HOT_BATTERY_C -> Heat.HOT
            celsius >= WARM_BATTERY_C -> Heat.WARM
            else -> Heat.NORMAL
        }

        fun combine(a: Heat, b: Heat): Heat = if (a.ordinal >= b.ordinal) a else b
    }
}
