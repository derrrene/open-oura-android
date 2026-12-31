package md.thomas.openoura.ble

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowBatteryAlertTest {
    private val hour = 60L * 60 * 1000
    private val min = 60L * 1000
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
            BatteryAlerts.decideAction(19, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * min),
        )
        assertEquals(
            BatteryAlertAction.NOTIFY_CRITICAL,
            BatteryAlerts.decideAction(10, charging = false, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 20, nowMs = t0 + 10 * min),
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
        assertTrue(BatteryAlerts.isInMinuteWindow(23 * 60 + 30, 22 * 60, 7 * 60))
        assertTrue(BatteryAlerts.isInMinuteWindow(0, 22 * 60, 7 * 60))
        assertTrue(BatteryAlerts.isInMinuteWindow(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(7 * 60, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(14 * 60, 22 * 60, 7 * 60))
        assertFalse(BatteryAlerts.isInMinuteWindow(21 * 60 + 59, 22 * 60, 7 * 60))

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
    fun detectsRingAsleepPlusOneHourGrace() {
        val asleepSec = t0 / 1000L
        assertFalse(BatteryAlerts.isRecentlyAsleep(0L, t0))
        assertTrue(BatteryAlerts.isRecentlyAsleep(asleepSec, t0 + 5 * min))
        assertTrue(BatteryAlerts.isRecentlyAsleep(asleepSec, t0 + 59 * min))
        assertTrue(BatteryAlerts.isRecentlyAsleep(asleepSec, t0 + 60 * min))
        assertFalse(BatteryAlerts.isRecentlyAsleep(asleepSec, t0 + 61 * min))
    }

    @Test
    fun defersDuringQuietHoursRingAsleepOrDndAndDeliversAfterGrace() {
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = true),
        )
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(8, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = true),
        )
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, ringAsleepOrRecent = true),
        )
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(8, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, ringAsleepOrRecent = true),
        )
        assertEquals(
            BatteryAlertAction.DEFER,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, dndActive = true),
        )
        assertEquals(
            BatteryAlertAction.CANCEL_AND_RESET,
            BatteryAlerts.decideAction(15, charging = true, alertsEnabled = true, lastNotifiedAtMs = t0, lastNotifiedPct = 15, nowMs = t0 + hour, ringAsleepOrRecent = true),
        )
        assertEquals(
            BatteryAlertAction.NOTIFY_LOW,
            BatteryAlerts.decideAction(15, charging = false, alertsEnabled = true, lastNotifiedAtMs = 0L, lastNotifiedPct = -1, nowMs = t0, inQuietHours = false, ringAsleepOrRecent = false, dndActive = false),
        )
    }

    @Test
    fun showsInAppPopupOnlyBelowTenPercentAndNotCharging() {
        assertTrue(BatteryAlerts.shouldShowLowBatteryPopup(9, charging = false, dismissedForSession = false))
        assertTrue(BatteryAlerts.shouldShowLowBatteryPopup(0, charging = false, dismissedForSession = false))
        assertFalse(BatteryAlerts.shouldShowLowBatteryPopup(10, charging = false, dismissedForSession = false))
        assertFalse(BatteryAlerts.shouldShowLowBatteryPopup(5, charging = true, dismissedForSession = false))
        assertFalse(BatteryAlerts.shouldShowLowBatteryPopup(5, charging = false, dismissedForSession = true))
        assertFalse(BatteryAlerts.shouldShowLowBatteryPopup(null, charging = false, dismissedForSession = false))
    }
}
