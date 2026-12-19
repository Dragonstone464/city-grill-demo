package com.tradepulse.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.data.Scanner
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.ModelStats
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.SignalResult
import com.tradepulse.app.model.Snapshot
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.AssetBadge
import com.tradepulse.app.ui.components.DisclaimerText
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SignalPill
import com.tradepulse.app.ui.components.Sparkline
import com.tradepulse.app.ui.components.changeColor
import com.tradepulse.app.ui.components.fmtChange
import com.tradepulse.app.ui.theme.Bear
import com.tradepulse.app.ui.theme.Bull
import com.tradepulse.app.ui.theme.Neutral
import com.tradepulse.app.ui.theme.signalColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class TypeFilter(val label: String) { ALL("All"), STOCKS("Stocks"), CRYPTO("Crypto") }
private enum class ActionFilter(val label: String) { ALL("All"), BUY("Buy"), SELL("Sell") }

fun countdown(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val live by vm.liveRunning.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    var typeFilter by rememberSaveable { mutableStateOf(TypeFilter.ALL) }
    var actionFilter by rememberSaveable { mutableStateOf(ActionFilter.ALL) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    val list = snap.results
        .filter {
            when (typeFilter) {
                TypeFilter.ALL -> true
                TypeFilter.STOCKS -> it.asset.type == AssetType.STOCK
                TypeFilter.CRYPTO -> it.asset.type == AssetType.CRYPTO
            }
        }
        .filter {
            when (actionFilter) {
                ActionFilter.ALL -> true
                ActionFilter.BUY -> it.signal.isBuy
                ActionFilter.SELL -> it.signal.isSell
            }
        }
        .sortedWith(
            compareBy<SignalResult> { if (it.signal != Signal.HOLD && it.actionable) 0 else if (it.signal != Signal.HOLD) 1 else 2 }
                .thenByDescending { it.confidence }
        )

    val subtitle = if (snap.updatedAt > 0) {
        "5-minute signals · updated " + DateUtils.getRelativeTimeSpanString(snap.updatedAt, now, DateUtils.SECOND_IN_MILLIS)
    } else "Scanning the market…"

    ScreenScaffold(
        title = "TradePulse",
        subtitle = subtitle,
        snackbarHostState = snackbar,
        actions = {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(16.dp))
            } else {
                IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Scan now") }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.refresh(forceSnapshot = true) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { ScannerCard(snap, settings, live, now, onToggleLive = vm::setLiveScanner) }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TypeFilter.entries.forEach { f ->
                            FilterChip(selected = typeFilter == f, onClick = { typeFilter = f }, label = { Text(f.label) })
                        }
                        Spacer(Modifier.width(8.dp))
                        ActionFilter.entries.forEach { f ->
                            FilterChip(selected = actionFilter == f, onClick = { actionFilter = f }, label = { Text(f.label) })
                        }
                    }
                }
                if (list.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (refreshing || snap.results.isEmpty()) "Scanning every NYSE and Nasdaq stock, picking the ones in play and training the 5-minute model… The first scan takes about 30 seconds."
                                else "Nothing matches this filter right now.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(list, key = { it.asset.symbol }) { r ->
                    SignalCard(r, now, onClick = { onOpen(r.asset.symbol) })
                }
                item { DisclaimerText(Modifier.padding(vertical = 12.dp)) }
            }
        }
    }
}

@Composable
private fun ScannerCard(snap: Snapshot, settings: Settings, live: Boolean, now: Long, onToggleLive: (Boolean) -> Unit) {
    val stats = snap.stats
    val state = Scanner.marketState(now)
    val ny = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(now).atZone(ZoneId.of("America/New_York")))
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (state) { "OPEN" -> Bull; "PRE", "POST" -> Neutral; else -> Bear }
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(8.dp))
                Text("US market ${Scanner.stateLabel(state).lowercase()} · $ny ET", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(String.format(Locale.US, "%,d", stats.quotedCount), "stocks scanned")
                Stat(stats.inPlayCount.toString(), "stocks in play")
                Stat(stats.cryptoCount.toString(), "crypto")
                Stat(snap.results.count { it.actionable && it.signal != Signal.HOLD }.toString(), "live signals")
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Live scanner", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (live) "Running in the background · every ${settings.scanIntervalSec}s" else "Off · turn on to scan every ${settings.scanIntervalSec}s in the background",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.liveScanner, onCheckedChange = onToggleLive)
            }
            snap.models.sortedBy { it.type }.forEach { m ->
                Spacer(Modifier.height(10.dp))
                ModelLine(m)
            }
            if (stats.marketState != "OPEN" && snap.results.any { it.asset.type == AssetType.STOCK }) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Stock signals below are from the last session and can't be traded until the market opens (9:30 ET / 15:30 German time).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neutral,
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ModelLine(m: ModelStats) {
    val base = maxOf(m.baseRateUp, 1 - m.baseRateUp)
    val edge = m.testAccuracy - base
    val color = when {
        edge > 0.01 -> Bull
        edge < -0.005 -> Bear
        else -> Neutral
    }
    Text(
        "${if (m.type == AssetType.STOCK) "Stock" else "Crypto"} model: right ${String.format(Locale.US, "%.1f%%", m.testAccuracy * 100)} " +
            "of ${String.format(Locale.US, "%,d", m.testSamples)} unseen 5-min windows (simple guess: ${String.format(Locale.US, "%.1f%%", base * 100)})",
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
}

@Composable
fun SignalCard(r: SignalResult, now: Long, onClick: () -> Unit) {
    val sigColor = signalColor(r.signal)
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssetBadge(r.asset.displaySymbol, r.asset.type)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.asset.displaySymbol, style = MaterialTheme.typography.titleMedium)
                        if (r.pinned) {
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Filled.PushPin, contentDescription = "Pinned", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(
                        r.asset.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Sparkline(
                    data = r.chart.takeLast(30),
                    color = if (r.chart.size > 1 && r.chart.last() >= r.chart[maxOf(0, r.chart.size - 30)]) Bull else Bear,
                    modifier = Modifier.size(width = 64.dp, height = 30.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatPrice(r.price), fontWeight = FontWeight.SemiBold)
                    Text(fmtChange(r.changePct), color = changeColor(r.changePct), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignalPill(r.signal)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text("Confidence", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text("${r.confidence}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = sigColor)
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { ((r.confidence - 40) / 30f).coerceIn(0.02f, 1f) },
                        color = sigColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val remaining = r.validUntil - now
            val timing = when {
                !r.actionable -> "Not tradeable now"
                remaining > 0 -> "valid for ${countdown(remaining)}"
                else -> "expired · refreshing"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Next 5 min: " + String.format(Locale.US, "%+.2f%%", r.expectedMovePct) + " expected",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (r.signal == Signal.HOLD) MaterialTheme.colorScheme.onSurfaceVariant else sigColor,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(timing, style = MaterialTheme.typography.labelSmall, color = if (r.actionable && remaining > 0) MaterialTheme.colorScheme.onSurface else Color.Gray)
            }
            Spacer(Modifier.height(4.dp))
            Text(r.inPlayReason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
