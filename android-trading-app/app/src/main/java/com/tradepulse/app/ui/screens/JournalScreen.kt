package com.tradepulse.app.ui.screens

import android.text.format.DateUtils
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.model.JournalEntry
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import com.tradepulse.app.ui.components.SignalPill
import com.tradepulse.app.ui.components.changeColor
import com.tradepulse.app.ui.theme.Bear

@Composable
fun JournalScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val entries by vm.journal.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    var showOpen by rememberSaveable { mutableStateOf(true) }
    var confirmClear by remember { mutableStateOf(false) }
    val prices = snap.results.associate { it.asset.symbol to it.price }

    val closed = entries.filter { !it.isOpen }
    val closedReturns = closed.mapNotNull { it.returnPct(null) }
    val winRate = if (closedReturns.isEmpty()) null else closedReturns.count { it > 0 } * 100.0 / closedReturns.size
    val hi = closed.filter { it.confidence >= 60 }.mapNotNull { it.returnPct(null) }
    val hiRate = if (hi.isEmpty()) null else hi.count { it > 0 } * 100.0 / hi.size

    ScreenScaffold(
        title = "Track record",
        subtitle = "Every signal checked 5 minutes later",
        actions = {
            if (entries.isNotEmpty()) {
                IconButton(onClick = { confirmClear = true }) { Icon(Icons.Filled.Delete, contentDescription = "Clear journal") }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SectionCard(title = "Signal performance") {
                    Text(
                        "Every live Buy or Sell signal opens a virtual trade at that minute's price and is closed automatically " +
                            "exactly 5 minutes later. This is the real-world test of the model — check it before risking money. " +
                            "Returns are before fees and spread.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("Checked", closed.size.toString())
                        Stat("Right", winRate?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—")
                        Stat("Avg / trade", if (closedReturns.isEmpty()) "—" else String.format(java.util.Locale.US, "%+.3f%%", closedReturns.average()))
                        Stat("Right ≥60%", hiRate?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—")
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = showOpen, onClick = { showOpen = true }, label = { Text("Running (${entries.count { it.isOpen }})") })
                    FilterChip(selected = !showOpen, onClick = { showOpen = false }, label = { Text("Checked (${closed.size})") })
                }
            }
            val shown = entries.filter { it.isOpen == showOpen }
            if (shown.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (showOpen) "No running signals. A paper trade starts whenever a live Buy or Sell appears."
                            else "Nothing checked yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(shown.take(300), key = { it.id }) { e -> JournalRow(e, prices[e.symbol], now, onOpen) }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear track record?") },
            text = { Text("All running and checked paper trades will be deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.clearJournal(); confirmClear = false }) { Text("Clear", color = Bear) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun JournalRow(e: JournalEntry, currentPrice: Double?, now: Long, onOpen: (String) -> Unit) {
    val ret = e.returnPct(currentPrice)
    SectionCard(Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onOpen(e.symbol) }, contentPadding = PaddingValues(0.dp)) {
                        Text(e.symbol.substringBefore("-").takeIf { e.symbol.endsWith("-USD") } ?: e.symbol, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.width(8.dp))
                    SignalPill(e.signal)
                }
                Text(
                    "${formatPrice(e.entryPrice)} → ${formatPrice(e.exitPrice ?: currentPrice ?: Double.NaN)}" +
                        (if (e.isOpen) "  ·  result in ${countdown(e.resolveAt - now)}" else "") +
                        "  ·  expected ${String.format(java.util.Locale.US, "%+.2f%%", e.expectedMovePct)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Opened " + DateUtils.getRelativeTimeSpanString(e.entryTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) +
                        " · ${e.confidence}% confidence",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                ret?.let { String.format(java.util.Locale.US, "%+.2f%%", it) } ?: "—",
                color = ret?.let { changeColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
