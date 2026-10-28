package app.sendu.device

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class ThermalGuardTest {
    @Test
    fun mapsThermalStatus() {
        assertEquals(Heat.NORMAL, ThermalGuard.fromThermalStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(Heat.WARM, ThermalGuard.fromThermalStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(Heat.HOT, ThermalGuard.fromThermalStatus(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(Heat.HOT, ThermalGuard.fromThermalStatus(PowerManager.THERMAL_STATUS_CRITICAL))
    }

    @Test
    fun usesBatteryWhenThermalStatusIsSilent() {
        assertEquals(Heat.NORMAL, ThermalGuard.fromBattery(null))
        assertEquals(Heat.NORMAL, ThermalGuard.fromBattery(36.5f))
        assertEquals(Heat.WARM, ThermalGuard.fromBattery(41.2f))
        assertEquals(Heat.HOT, ThermalGuard.fromBattery(45f))
        assertEquals(Heat.HOT, ThermalGuard.combine(Heat.NORMAL, Heat.HOT))
        assertEquals(Heat.WARM, ThermalGuard.combine(Heat.WARM, Heat.NORMAL))
    }
}
