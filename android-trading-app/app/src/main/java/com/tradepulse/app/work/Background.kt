package com.tradepulse.app.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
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
import com.tradepulse.app.data.AnalysisService
import com.tradepulse.app.data.Prefs
import com.tradepulse.app.data.ResultStore
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.Snapshot
import com.tradepulse.app.ui.MainActivity
import java.util.concurrent.TimeUnit

/** Periodic background scan: re-analyses the watchlist and notifies about new high-confidence signals. */
class AnalysisWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ResultStore.init(applicationContext)
        val old = ResultStore.snapshot.value
        return try {
            val fresh = AnalysisService.refresh(applicationContext)
            Notifier.notifyChanges(applicationContext, old, fresh, Prefs(applicationContext).settings())
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}

object Scheduler {
    private const val WORK_NAME = "tradepulse-market-scan"

    fun schedule(context: Context, minutes: Int, replace: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AnalysisWorker>(minutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}

object Notifier {
    const val CHANNEL_ID = "signals"
    const val EXTRA_SYMBOL = "symbol"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Trading signals", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New buy and sell signals found by the background market scan"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyChanges(context: Context, old: Snapshot, new: Snapshot, settings: Settings) {
        if (!settings.notificationsEnabled) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val before = old.results.associateBy { it.asset.symbol }
        val changes = new.results.filter { r ->
            r.updatedAt == new.updatedAt &&
                r.signal != Signal.HOLD &&
                r.confidence >= settings.notifyThreshold &&
                before[r.asset.symbol]?.signal?.direction != r.signal.direction
        }.sortedByDescending { it.confidence }

        val nm = NotificationManagerCompat.from(context)
        for (r in changes.take(6)) {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SYMBOL, r.asset.symbol)
            }
            val pi = PendingIntent.getActivity(
                context, r.asset.symbol.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_signal)
                .setContentTitle("${r.signal.label}: ${r.asset.displaySymbol} · ${r.confidence}% confidence")
                .setContentText("${formatPrice(r.price)} ${r.currency} — ${r.summary}")
                .setStyle(NotificationCompat.BigTextStyle().bigText("${formatPrice(r.price)} ${r.currency}\n${r.summary}"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            try {
                nm.notify(r.asset.symbol.hashCode(), notification)
            } catch (_: SecurityException) {
            }
        }
    }
}
