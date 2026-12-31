package md.thomas.openoura.ble

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import md.thomas.openoura.diag.Diagnostics.log
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.Prefs
import md.thomas.openoura.store.RingKeyStore
import uniffi.oura_core.FeatureModeInfo
import uniffi.oura_core.RingSession
import uniffi.oura_core.rmssd

/**
 * UI-facing controller over the WorkManager-driven sync. The BLE work itself runs in
 * [RingSyncWorker] / [SyncEngine]; this ViewModel only enqueues it and mirrors the observed
 * [WorkInfo] into Compose state for the sync screen and the home header. Mirrors the surface
 * RingSync.swift exposes on iOS, minus the sync loop (which moved to the worker so it can run
 * in the background).
 */
class RingSync(app: android.app.Application) : AndroidViewModel(app) {

    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var lastSummary by mutableStateOf<SyncSummary?>(null)
        private set
    var lastSuccessfulSyncAtMs by mutableStateOf<Long?>(null)
        private set
    var scannedRings by mutableStateOf<List<ScannedRing>>(emptyList())
        private set
    var sensors by mutableStateOf<List<FeatureModeInfo>>(emptyList())
        private set
    var lastPairedKey by mutableStateOf<String?>(null)
        private set
    var lastPairedSerial by mutableStateOf<String?>(null)
        private set

    var liveActive by mutableStateOf(false)
        private set
    var liveStopping by mutableStateOf(false)
        private set
    var liveStatus by mutableStateOf("")
        private set
    var liveBpm by mutableStateOf<Int?>(null)
        private set
    var liveIbiMs by mutableStateOf<Int?>(null)
        private set
    var liveRmssd by mutableStateOf<Double?>(null)
        private set
    var liveSpo2 by mutableStateOf<Int?>(null)
        private set
    var liveBatteryPct by mutableStateOf<Int?>(
        Prefs.of(app).getInt(Prefs.LAST_BATTERY_PCT, -1).takeIf { it in 0..100 }
    )
        private set
    var liveCharging by mutableStateOf(
        Prefs.of(app).getBoolean(Prefs.LAST_BATTERY_CHARGING, false)
    )
        private set
    var lowBatteryAlertsEnabled by mutableStateOf(
        Prefs.of(app).getBoolean(Prefs.LOW_BATTERY_ALERTS_ENABLED, true)
    )
        private set
    var quietStartHour by mutableStateOf(
        Prefs.of(app).getInt(Prefs.QUIET_START_HOUR, BatteryAlerts.DEFAULT_QUIET_START_HOUR)
            .coerceIn(0, 23)
    )
        private set
    var quietEndHour by mutableStateOf(
        Prefs.of(app).getInt(Prefs.QUIET_END_HOUR, BatteryAlerts.DEFAULT_QUIET_END_HOUR)
            .coerceIn(0, 23)
    )
        private set
    var liveBeatCount by mutableStateOf(0)
        private set
    var liveBpmHistory by mutableStateOf<List<Float>>(emptyList())
        private set

    var syncIntervalMinutes by mutableStateOf(SyncScheduler.savedIntervalMinutes(app))
        private set

    private var workerBusy = false
    private var localBusy = false
    @Volatile
    private var activeLiveSession: RingSession? = null
    private var liveJob: Job? = null
    private val recentIbis = ArrayDeque<UShort>()

    private val context: Context get() = getApplication()

    init {
        lastSuccessfulSyncAtMs = Prefs.of(app).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }
        // Reflect every sync — scheduled, app-start, or manual — into Compose state.
        viewModelScope.launch {
            SyncScheduler.observe(context).collect(::onWorkInfos)
        }
    }

    private fun onWorkInfos(infos: List<WorkInfo>) {
        val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        workerBusy = running != null
        busy = workerBusy || localBusy

        val succeeded = infos.filter { it.state == WorkInfo.State.SUCCEEDED }
        if (running != null) {
            running.progress.getString(RingSyncWorker.KEY_STATUS)
                ?.takeIf { it.isNotEmpty() }
                ?.let { status = it }
        } else {
            // A finished run leaves its terminal message in output Data — prefer a success,
            // otherwise any finished run's message (the failure explanation).
            val terminal = succeeded.ifEmpty { infos.filter { it.state.isFinished } }
            terminal.firstNotNullOfOrNull {
                it.outputData.getString(RingSyncWorker.KEY_STATUS)?.takeIf { s -> s.isNotEmpty() }
            }?.let { status = it }
        }

        // A newly succeeded run publishes its summary; refresh the last-sync timestamp from
        // the same prefs the worker wrote.
        val summary = succeeded.firstNotNullOfOrNull { SyncSummary.fromData(it.outputData) }
        if (summary != null && summary != lastSummary) {
            lastSummary = summary
            lastSuccessfulSyncAtMs =
                Prefs.of(context).getLong(Prefs.LAST_SUCCESSFUL_SYNC_AT, 0L).takeIf { it > 0 }
            liveBatteryPct =
                Prefs.of(context).getInt(Prefs.LAST_BATTERY_PCT, -1).takeIf { it in 0..100 }
            liveCharging = Prefs.of(context).getBoolean(Prefs.LAST_BATTERY_CHARGING, false)
        }
    }

    fun wasRecentlySynced(nowMs: Long = System.currentTimeMillis()): Boolean =
        lastSuccessfulSyncAtMs?.let { nowMs - it < SyncEngine.AUTOMATIC_SYNC_COOLDOWN_MS } ?: false

    fun hasStoredKey(): Boolean = RingKeyStore.load(context) != null

    /** Manual "Connect & Sync". The key is read from the Keystore inside the worker. */
    fun sync() {
        if (liveActive) stopLive()
        SyncScheduler.syncNow(context, RingSyncWorker.SOURCE_MANUAL)
    }

    fun updateSyncInterval(minutes: Long) {
        val clamped = minutes.coerceAtLeast(SyncScheduler.DEFAULT_PERIOD_MINUTES)
        syncIntervalMinutes = clamped
        SyncScheduler.schedulePeriodic(context, clamped, replaceExisting = true)
    }

    fun setLowBatteryAlerts(enabled: Boolean) {
        lowBatteryAlertsEnabled = enabled
        Prefs.of(context).edit().putBoolean(Prefs.LOW_BATTERY_ALERTS_ENABLED, enabled).apply()
        if (!enabled) BatteryAlerts.cancel(context)
    }

    fun setQuietHours(startHour: Int, endHour: Int) {
        val s = ((startHour % 24) + 24) % 24
        val e = ((endHour % 24) + 24) % 24
        quietStartHour = s
        quietEndHour = e
        Prefs.of(context).edit()
            .putInt(Prefs.QUIET_START_HOUR, s)
            .putInt(Prefs.QUIET_END_HOUR, e)
            .apply()
    }

    fun startLive() {
        if (liveActive || liveStopping || busy) return
        liveActive = true
        liveStopping = false
        liveBeatCount = 0
        liveIbiMs = null
        liveRmssd = null
        liveBpmHistory = emptyList()
        recentIbis.clear()
        liveStatus = "connecting to ring…"
        liveJob = viewModelScope.launch {
            try {
                SyncEngine(context).streamLive(
                    durationSecs = 300u,
                    onStatus = { msg ->
                        viewModelScope.launch(Dispatchers.Main) { liveStatus = msg }
                    },
                    onSessionReady = { session -> activeLiveSession = session },
                    onSnapshot = { snap ->
                        viewModelScope.launch(Dispatchers.Main) {
                            snap.batteryPct?.let {
                                val pct = it.toInt()
                                liveBatteryPct = pct
                                BatteryAlerts.evaluateAndNotify(context, pct, snap.charging)
                            }
                            liveCharging = snap.charging
                            snap.latestBpm?.let { if (liveBpm == null) liveBpm = it.toInt() }
                            snap.latestSpo2?.let { liveSpo2 = it.toInt() }
                        }
                    },
                    onSample = { bpm, ibiMs ->
                        viewModelScope.launch(Dispatchers.Main) {
                            val bpmInt = bpm.toInt()
                            liveBpm = bpmInt
                            liveIbiMs = ibiMs.toInt()
                            liveBeatCount += 1
                            recentIbis.addLast(ibiMs)
                            while (recentIbis.size > 30) recentIbis.removeFirst()
                            val hrv = rmssd(recentIbis.toList())
                            if (hrv >= 0.0) liveRmssd = hrv
                            liveBpmHistory = (liveBpmHistory + bpmInt.toFloat()).takeLast(40)
                            liveStatus = "live · $liveBeatCount beats"
                        }
                    },
                )
            } finally {
                activeLiveSession = null
                liveActive = false
                liveStopping = false
                liveJob = null
                if (liveStatus == "stopping…") liveStatus = "stopped"
            }
        }
    }

    fun stopLive() {
        if (!liveActive && activeLiveSession == null) return
        liveStopping = true
        liveStatus = "stopping…"
        val session = activeLiveSession
        activeLiveSession = null
        if (session != null) {
            runCatching { session.cancel("stopped") }
        } else {
            // Still scanning/connecting before RingSession existed — cancel connect directly.
            liveJob?.cancel()
        }
    }

    override fun onCleared() {
        stopLive()
        super.onCleared()
    }

    fun scanNearbyRings() {
        if (busy || liveActive) return
        viewModelScope.launch {
            localBusy = true
            busy = true
            status = "scanning nearby Bluetooth devices for Oura rings…"
            try {
                val results = BleTransport(context).scanNearby()
                scannedRings = results
                status = if (results.isEmpty()) {
                    "no Oura rings found — place the ring on its charger and close the official app"
                } else {
                    "found ${results.size} nearby Oura device(s)"
                }
            } catch (e: Throwable) {
                status = "scan failed: ${e.message ?: e}"
            } finally {
                localBusy = false
                busy = workerBusy
            }
        }
    }

    fun pairNewRing(existingKeyHex: String? = null) {
        if (busy || liveActive) return
        viewModelScope.launch {
            localBusy = true
            busy = true
            try {
                val report = SyncEngine(context).pair(existingKeyHex) { status = it }
                if (report != null) {
                    lastPairedKey = report.keyHex
                    lastPairedSerial = report.serial
                }
            } finally {
                localBusy = false
                busy = workerBusy
            }
        }
    }

    fun loadSensors() {
        if (busy || liveActive) return
        viewModelScope.launch {
            localBusy = true
            busy = true
            try {
                SyncEngine(context).readFeatures { status = it }?.let { sensors = it }
            } finally {
                localBusy = false
                busy = workerBusy
            }
        }
    }

    fun enableRecommendedSensors() {
        if (busy || liveActive) return
        viewModelScope.launch {
            localBusy = true
            busy = true
            try {
                SyncEngine(context).enableRecommendedSensors { status = it }?.let { sensors = it }
            } finally {
                localBusy = false
                busy = workerBusy
            }
        }
    }

    fun toggleSensor(featureId: UByte, enabled: Boolean) {
        if (busy || liveActive) return
        viewModelScope.launch {
            localBusy = true
            busy = true
            try {
                SyncEngine(context).setSensorEnabled(featureId, enabled) { status = it }
                    ?.let { sensors = it }
            } finally {
                localBusy = false
                busy = workerBusy
            }
        }
    }

    fun resetLocalDatabase() {
        if (SyncEngine.isRunning()) {
            status = "can't reset while a sync is running — wait for it to finish"
            return
        }
        DB.resetWritableStore(context)
        lastSummary = null
        lastSuccessfulSyncAtMs = null
        Prefs.of(context).edit()
            .remove(Prefs.LAST_SUCCESSFUL_SYNC_AT)
            .remove(Prefs.SYNC_INCOMPLETE)
            .remove(Prefs.LAST_AUTOMATIC_ATTEMPT_AT)
            .apply()
        status = "local sync database reset — run Connect & Sync again"
        log("db", "writable sync database reset")
    }
}
