package md.thomas.openoura.ble

import org.junit.Assert.assertEquals
import org.junit.Test

class LowBatteryAlertTest {
    private val hour = 60L * 60 * 1000
    private val t0 = 1_700_000_000_000L

    @Test
    fun resetsWhenHealthyChargingOrDisabled() {
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(80, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 18, nowMs = t0 + hour),
        )
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(15, charging = true, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 15, nowMs = t0 + hour),
        )
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(30, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 15, nowMs = t0 + hour),
        )
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = false, lastNotifiedAtMs = t0, lastNotifiedPct = 15, nowMs = t0 + hour),
        )
    }

    @Test
    fun notifiesLowOnceThenEscalatesAndReminds() {
        // First time at 20%
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(20, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0),
        )
        // 10 min later at 19%: suppressed
        assertEquals(
            BatteryAlertAction.NONE,
            BatteryAlerts.decideAction(19, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * 60_000L),
        )
        // 10 min later at 10%: escalates immediately to critical
        assertEquals(
            BatteryAlertAction.NOTIFY_CRITICAL,
            BatteryAlerts.decideAction(10, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * 60_000L),
        )
        // 5 hours later still at 18%: reminds
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(18, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 18, nowMs = t0 + 5 * hour),
        )
        // Hysteresis band 21..25%: stays quiet
        assertEquals(
            BatteryAlertAction.NONE,
            BatteryAlerts.decideAction(22, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 18, nowMs = t0 + 5 * hour),
        )
    }
}
