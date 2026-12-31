package md.thomas.openoura.ble

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import md.thomas.openoura.MainActivity
import md.thomas.openoura.R
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.Prefs
import uniffi.oura_core.lastAsleepUnix
import java.time.LocalTime

/**
 * The single ongoing notification shown while a sync is running. WorkManager runs the sync
 * on its own foreground service, so — unlike the old standalone RingSyncService — this only
 * has to build the notification and the [ForegroundInfo] the worker hands to `setForeground`.
 *
 * The notification is deliberately minimal: the platform requires one for a foreground
 * service, and it lets the user know the app is talking to the ring. It is `setOngoing`, so
 * it clears the moment the worker finishes.
 */
object SyncNotifications {
    const val ID = 1
    private const val CHANNEL = "ring-sync"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ring sync", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown only while Open Oura is talking to your ring."
                setShowBadge(false)
            }
        )
    }

    fun build(context: Context, text: String): Notification {
        ensureChannel(context)
        return Notification.Builder(context, CHANNEL)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_sync)
            .setOngoing(true)
            .build()
    }

    /**
     * A `connectedDevice` foreground service: the sync only makes sense while a BLE device is
     * within reach, and it is the type the app already declares (both the permission and the
     * merged WorkManager SystemForegroundService entry in the manifest).
     */
    fun foregroundInfo(context: Context, text: String): ForegroundInfo {
        val notification = build(context, text)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            ForegroundInfo(ID, notification)
        }
    }
}

enum class BatteryAlertAction {
    NONE,
    DEFER,
    CANCEL_AND_RESET,
    NOTIFY_LOW,
    NOTIFY_CRITICAL,
}

/** Low-battery charge notifications with anti-spam cooldown, hysteresis, bedtime/sleep suppression, and DND respect. */
object BatteryAlerts {
    const val LOW_THRESHOLD_PCT = 20
    const val CRITICAL_THRESHOLD_PCT = 10
    const val POPUP_THRESHOLD_PCT = 10
    const val RESET_THRESHOLD_PCT = 25
    const val REMIND_COOLDOWN_MS = 4L * 60 * 60 * 1000
    const val DEFAULT_QUIET_START_HOUR = 22
    const val DEFAULT_QUIET_END_HOUR = 7
    const val ASLEEP_GRACE_MS = 60L * 60 * 1000
    const val NOTIFICATION_ID = 2
    private const val CHANNEL = "ring-battery"
    private const val FUTURE_JITTER_MS = 5L * 60 * 1000

    /** True when the in-app "Charge your Oura Ring" popup should be shown (< 10% and not charging). */
    internal fun shouldShowLowBatteryPopup(
        batteryPct: Int?,
        charging: Boolean,
        dismissedForSession: Boolean,
    ): Boolean = batteryPct != null && !charging && !dismissedForSession && batteryPct < POPUP_THRESHOLD_PCT

    internal fun isInMinuteWindow(nowMin: Int, startMin: Int, endMin: Int): Boolean {
        val n = ((nowMin % 1440) + 1440) % 1440
        val s = ((startMin % 1440) + 1440) % 1440
        val e = ((endMin % 1440) + 1440) % 1440
        if (s == e) return false
        return if (s < e) {
            n in s until e
        } else {
            n >= s || n < e
        }
    }

    internal fun isDndActive(interruptionFilter: Int): Boolean =
        interruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            interruptionFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

    /** True while the ring last confirmed sleep within the past +1 hour (+5 min clock jitter). */
    internal fun isRecentlyAsleep(lastAsleepUnixSec: Long, nowMs: Long): Boolean {
        if (lastAsleepUnixSec <= 0L) return false
        val elapsedMs = nowMs - lastAsleepUnixSec * 1000L
        return elapsedMs in -FUTURE_JITTER_MS..ASLEEP_GRACE_MS
    }

    internal fun decideAction(
        batteryPct: Int,
        charging: Boolean,
        alertsEnabled: Boolean,
        lastNotifiedAtMs: Long,
        lastNotifiedPct: Int,
        nowMs: Long,
        inQuietHours: Boolean = false,
        ringAsleepOrRecent: Boolean = false,
        dndActive: Boolean = false,
    ): BatteryAlertAction {
        if (!alertsEnabled || charging || batteryPct > RESET_THRESHOLD_PCT) {
            return BatteryAlertAction.CANCEL_AND_RESET
        }
        if (batteryPct > LOW_THRESHOLD_PCT) {
            return BatteryAlertAction.NONE
        }
        if (dndActive || inQuietHours || ringAsleepOrRecent) {
            return BatteryAlertAction.DEFER
        }
        if (batteryPct <= CRITICAL_THRESHOLD_PCT &&
            (lastNotifiedPct < 0 || lastNotifiedPct > CRITICAL_THRESHOLD_PCT)
        ) {
            return BatteryAlertAction.NOTIFY_CRITICAL
        }
        if (lastNotifiedAtMs <= 0L || (nowMs - lastNotifiedAtMs) >= REMIND_COOLDOWN_MS) {
            return if (batteryPct <= CRITICAL_THRESHOLD_PCT) {
                BatteryAlertAction.NOTIFY_CRITICAL
            } else {
                BatteryAlertAction.NOTIFY_LOW
            }
        }
        return BatteryAlertAction.NONE
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ring battery", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alerts when your Oura Ring battery is low and needs charging."
                setBypassDnd(false)
            }
        )
    }

    fun evaluateAndNotify(
        context: Context,
        batteryPct: Int,
        charging: Boolean,
        lastAsleepUnixSec: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val prefs = Prefs.of(context)
        val clamped = batteryPct.coerceIn(0, 100)
        val editor = prefs.edit()
            .putInt(Prefs.LAST_BATTERY_PCT, clamped)
            .putBoolean(Prefs.LAST_BATTERY_CHARGING, charging)
        if (lastAsleepUnixSec != null && lastAsleepUnixSec > 0L) {
            editor.putLong(Prefs.LAST_ASLEEP_UNIX, lastAsleepUnixSec)
        }
        editor.apply()

        val nowLocal = LocalTime.now()
        val nowMin = nowLocal.hour * 60 + nowLocal.minute
        val quietStart = prefs.getInt(Prefs.QUIET_START_HOUR, DEFAULT_QUIET_START_HOUR).coerceIn(0, 23)
        val quietEnd = prefs.getInt(Prefs.QUIET_END_HOUR, DEFAULT_QUIET_END_HOUR).coerceIn(0, 23)
        val inQuietHours = isInMinuteWindow(nowMin, quietStart * 60, quietEnd * 60)

        var asleepUnix = lastAsleepUnixSec?.takeIf { it > 0L }
            ?: prefs.getLong(Prefs.LAST_ASLEEP_UNIX, 0L)
        if (asleepUnix <= 0L) {
            asleepUnix = runCatching { lastAsleepUnix(DB.readPath(context)) }.getOrNull() ?: 0L
            if (asleepUnix > 0L) {
                prefs.edit().putLong(Prefs.LAST_ASLEEP_UNIX, asleepUnix).apply()
            }
        }
        val ringAsleepOrRecent = isRecentlyAsleep(asleepUnix, nowMs)

        val dndActive = runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm != null && isDndActive(nm.currentInterruptionFilter)
        }.getOrDefault(false)

        val action = decideAction(
            batteryPct = clamped,
            charging = charging,
            alertsEnabled = prefs.getBoolean(Prefs.LOW_BATTERY_ALERTS_ENABLED, true),
            lastNotifiedAtMs = prefs.getLong(Prefs.LOW_BATTERY_NOTIFIED_AT, 0L),
            lastNotifiedPct = prefs.getInt(Prefs.LOW_BATTERY_NOTIFIED_PCT, -1),
            nowMs = nowMs,
            inQuietHours = inQuietHours,
            ringAsleepOrRecent = ringAsleepOrRecent,
            dndActive = dndActive,
        )

        when (action) {
            BatteryAlertAction.NONE, BatteryAlertAction.DEFER -> Unit
            BatteryAlertAction.CANCEL_AND_RESET -> cancel(context)
            BatteryAlertAction.NOTIFY_LOW, BatteryAlertAction.NOTIFY_CRITICAL -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    return
                }
                ensureChannel(context)
                val critical = action == BatteryAlertAction.NOTIFY_CRITICAL
                val title = if (critical) {
                    "Oura Ring battery critical ($clamped%)"
                } else {
                    "Oura Ring battery low ($clamped%)"
                }
                val text = "Place your ring on its charger soon so tracking doesn't pause."
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pi = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Notification.Builder(context, CHANNEL)
                } else {
                    @Suppress("DEPRECATION")
                    Notification.Builder(context)
                }
                    .setContentTitle(title)
                    .setContentText(text)
                    .setSmallIcon(R.drawable.ic_sync)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, notification)
                prefs.edit()
                    .putLong(Prefs.LOW_BATTERY_NOTIFIED_AT, nowMs)
                    .putInt(Prefs.LOW_BATTERY_NOTIFIED_PCT, clamped)
                    .apply()
            }
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        Prefs.of(context).edit()
            .remove(Prefs.LOW_BATTERY_NOTIFIED_AT)
            .remove(Prefs.LOW_BATTERY_NOTIFIED_PCT)
            .apply()
    }
}
