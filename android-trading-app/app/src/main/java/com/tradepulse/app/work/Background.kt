package com.tradepulse.app.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tradepulse.app.R
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.data.Prefs
import com.tradepulse.app.data.Scanner
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.Snapshot
import com.tradepulse.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Fallback background scan (every 15+ minutes) for when the live scanner is off. */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = Prefs(applicationContext).settings()
        if (settings.liveScanner && LiveScannerService.running.value) return Result.success()
        val state = Scanner.marketState(System.currentTimeMillis())
        if (state != "OPEN" && !settings.includeCrypto) return Result.success()
        return try {
            val fresh = Scanner.scan(applicationContext)
            Notifier.notifySignals(applicationContext, fresh, settings)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}

object Scheduler {
    private const val WORK_NAME = "tradepulse-market-scan"

    fun schedule(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<AnalysisWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

/**
 * Foreground service that scans every minute (configurable) while the US market is open
 * (and around the clock for crypto). Holds a partial wake lock so scans continue with the screen off.
 */
class LiveScannerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val NOTIF_ID = 1001
        private val _running = MutableStateFlow(false)
        val running = _running.asStateFlow()

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LiveScannerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveScannerService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.createChannels(this)
        val n = statusNotification("Starting market scanner…")
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, n,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TradePulse:scanner")
                .apply { setReferenceCounted(false); acquire(8 * 3600_000L) }
        }
        _running.value = true
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_STICKY
    }

    private suspend fun run() {
        while (scope.isActive) {
            val settings = Prefs(this).settings()
            if (!settings.liveScanner) {
                stopSelf(); return
            }
            val state = Scanner.marketState(System.currentTimeMillis())
            if (state != "OPEN" && !settings.includeCrypto) {
                updateStatus("US market ${Scanner.stateLabel(state).lowercase()} — waiting for the open (9:30 ET)")
                delay(5 * 60_000L)
                continue
            }
            val started = System.currentTimeMillis()
            try {
                val snap = Scanner.scan(this)
                Notifier.notifySignals(this, snap, settings)
                val actionable = snap.results.count { it.actionable && it.signal != Signal.HOLD }
                updateStatus(
                    "${Scanner.stateLabel(snap.stats.marketState)} · ${String.format(Locale.US, "%,d", snap.stats.quotedCount)} stocks scanned · " +
                        "${snap.results.size} analysed · $actionable signals"
                )
            } catch (e: Exception) {
                updateStatus("Scan failed: ${e.message ?: "network error"} — retrying")
            }
            val wait = settings.scanIntervalSec * 1000L - (System.currentTimeMillis() - started)
            delay(wait.coerceAtLeast(10_000L))
        }
    }

    private fun statusNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, Notifier.STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle("TradePulse live scanner")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun updateStatus(text: String) {
        if (Notifier.canNotify(this)) NotificationManagerCompat.from(this).notify(NOTIF_ID, statusNotification(text))
    }

    override fun onDestroy() {
        _running.value = false
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }
}

object Notifier {
    const val SIGNAL_CHANNEL = "signals_5m"
    const val STATUS_CHANNEL = "scanner_status"
    const val EXTRA_SYMBOL = "symbol"

    /** symbol -> (direction, bar time) of the last alert, to avoid repeating the same signal every minute. */
    private val lastAlert = ConcurrentHashMap<String, Pair<Int, Long>>()

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(SIGNAL_CHANNEL, "5-minute trade signals", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "New buy and sell signals. Each alert disappears after 5 minutes, when the signal expires."
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(STATUS_CHANNEL, "Live scanner status", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows that the live scanner is running"
                }
            )
        }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun notifySignals(context: Context, snap: Snapshot, settings: Settings) {
        if (!settings.notificationsEnabled || !canNotify(context)) return
        val now = System.currentTimeMillis()
        val fresh = snap.results.filter { r ->
            r.actionable && r.signal != Signal.HOLD && r.confidence >= settings.notifyThreshold && r.validUntil > now &&
                lastAlert[r.asset.symbol].let { prev -> prev == null || prev.first != r.signal.direction || r.barTime - prev.second >= 5 * 60 }
        }.sortedByDescending { it.confidence }.take(5)

        val nm = NotificationManagerCompat.from(context)
        for (r in fresh) {
            lastAlert[r.asset.symbol] = r.signal.direction to r.barTime
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SYMBOL, r.asset.symbol)
            }
            val pi = PendingIntent.getActivity(
                context, r.asset.symbol.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val move = String.format(Locale.US, "%+.2f%%", r.expectedMovePct)
            val n = NotificationCompat.Builder(context, SIGNAL_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_signal)
                .setContentTitle("${r.signal.label} ${r.asset.displaySymbol} · ${r.confidence}% · next 5 min")
                .setContentText("${formatPrice(r.price)} · expected $move · ${r.inPlayReason}")
                .setStyle(NotificationCompat.BigTextStyle().bigText("${formatPrice(r.price)} · expected $move\n${r.summary}"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setTimeoutAfter((r.validUntil - now).coerceAtLeast(30_000L))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .build()
            try {
                nm.notify(r.asset.symbol.hashCode(), n)
            } catch (_: SecurityException) {
            }
        }
    }
}
