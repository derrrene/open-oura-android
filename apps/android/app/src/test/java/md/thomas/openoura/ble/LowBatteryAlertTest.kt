package md.thomas.openoura.ble

import android.app.NotificationManager
import md.thomas.openoura.data.NightRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(20, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0),
        )
        assertEquals(
            BatteryAlertAction.NONE,
            BatteryAlerts.decideAction(19, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * 60_000L),
        )
        assertEquals(
            BatteryAlertAction.NOTIFY_CRITICAL,
            BatteryAlerts.decideAction(10, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * 60_000L),
        )
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(18, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 18, nowMs = t0 + 5 * hour),
        )
        assertEquals(
            BatteryAlertAction.NONE,
            BatteryAlerts.decideAction(22, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 18, nowMs = t0 + 5 * hour),
        )
    }

    @Test
    fun checksOvernightAndSameDayMinuteWindows() {
        // Overnight 10:00 PM -> 7:00 AM
        assertTrue(BatteryAlerts.isInMinuteWindow(23 * 60 + 30, 22 * 60, 7 * 60))
        assertTrue(BatteryAlerts.isInMinuteWindow(0, 22 * 60, 7 * 60))
        assertTrue(BatteryAlerts.isInMinuteWindow(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(7 * 60, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(14 * 60, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(21 * 60 + 59, 22 * 60, 7 * 60))

        // Same-day 1:00 PM -> 3:00 PM
        assertTrue(BatteryAlerts.isInMinuteWindow(14 * 60, 13 * 60, 15 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(12 * 60 + 59, 13 * 60, 15 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(15 * 60, 13 * 60, 15 * 60))
    }

    @Test
    fun detectsDoNotDisturbFilters() {
        assertFalse(BatteryAlerts.isDndActive(NotificationManager.INTERRUPTION_FILTER_ALL))
        assertFalse(BatteryAlerts.isDndActive(NotificationManager.INTERRUPTION_FILTER_UNKNOWN))
        assertTrue(BatteryAlerts.isDndActive(NotificationManager.INTERRUPTION_FILTER_PRIORITY))
        assertTrue(BatteryAlerts.isDndActive(NotificationManager.INTERRUPTION_FILTER_NONE))
        assertTrue(BatteryAlerts.isDndActive(NotificationManager.INTERRUPTION_FILTER_ALARMS))
    }

    @Test
    fun computesTypicalSleepWindowAcrossMidnight() {
        val nights = listOf(
            NightRow(start = "22:30", end = "06:30"),
            NightRow(start = "23:00", end = "07:00"),
            NightRow(start = "00:15", end = "07:15"),
        )
        val window = BatteryAlerts.typicalSleepWindowMinutes(nights)
        assertNotNull(window)
        val (start, end) = window!!
        assertEquals(22 * 60 + 45, start)
        assertEquals(7 * 60 + 15, end)
        assertTrue(BatteryAlerts.isInMinuteWindow(30, start, end)) // 12:30 AM inside
        assertFalse(BatteryAlerts.isInMinuteWindow(14 * 60, start, end)) // 2:00 PM outside
    }

    @Test
    fun defersDuringQuietHoursSleepOrDndAndDeliversAfterWake() {
        // Low during quiet hours -> DEFER
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = true),
        )
        // Critical during quiet hours -> STILL DEFER (never wakes user)
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(8, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = true),
        )
        // Low during learned sleep window -> DEFER
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inSleepWindow = true),
        )
        // Low while DND is active -> DEFER
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, dndActive = true),
        )
        // Charging during quiet hours -> still cancels any old alert
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(15, charging = true, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 15, nowMs = t0 + hour, inQuietHours = true),
        )
        // After waking up & exiting DND -> delivers cleanly
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = false, inSleepWindow = false, dndActive = false),
        )
    }
}
