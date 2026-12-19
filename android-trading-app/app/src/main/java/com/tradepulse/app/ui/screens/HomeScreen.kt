package com.tradepulse.app.ui.screens

import android.text.format.DateUtils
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.model.AnalysisResult
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.Snapshot
import com.tradepulse.app.model.TradingStyle
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.AssetBadge
import com.tradepulse.app.ui.components.DisclaimerText
import com.tradepulse.app.ui.components.ScoreBar
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SignalPill
import com.tradepulse.app.ui.components.Sparkline
import com.tradepulse.app.ui.components.changeColor
import com.tradepulse.app.ui.components.fmtChange
import com.tradepulse.app.ui.theme.scoreColor
import com.tradepulse.app.ui.theme.signalColor

private enum class TypeFilter(val label: String) { ALL("All"), STOCKS("Stocks"), CRYPTO("Crypto") }
private enum class ActionFilter(val label: String) { ALL("All signals"), BUY("Buy"), SELL("Sell") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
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
        .sortedWith(compareBy<AnalysisResult> { if (it.signal == Signal.HOLD) 1 else 0 }.thenByDescending { it.confidence })

    val subtitle = if (snap.updatedAt > 0) {
        "Updated " + DateUtils.getRelativeTimeSpanString(snap.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    } else "Analysing markets…"

    ScreenScaffold(
        title = "TradePulse",
        subtitle = subtitle,
        snackbarHostState = snackbar,
        actions = {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
            } else {
                IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = vm::refresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { MarketMoodCard(snap, settings.style, settings.refreshMinutes, onOpen) }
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
                                if (refreshing || snap.results.isEmpty()) "Fetching prices, news and running the analysis…"
                                else "No assets match this filter.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(list, key = { it.asset.symbol }) { r ->
                    SignalCard(r, onClick = { onOpen(r.asset.symbol) })
                }
                item { DisclaimerText(Modifier.padding(vertical = 12.dp)) }
            }
        }
    }
}

@Composable
private fun MarketMoodCard(snap: Snapshot, style: TradingStyle, refreshMinutes: Int, onOpen: (String) -> Unit) {
    val results = snap.results
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            if (results.isEmpty()) {
                Text("Market overview", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("Your first scan is running. This takes a few seconds.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val avg = results.map { it.score }.average()
            val mood = when {
                avg > 0.2 -> "Bullish"
                avg > 0.07 -> "Mildly bullish"
                avg < -0.2 -> "Bearish"
                avg < -0.07 -> "Mildly bearish"
                else -> "Neutral / mixed"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Market mood", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(mood, style = MaterialTheme.typography.headlineMedium, color = scoreColor(avg))
                }
                val buys = results.count { it.signal.isBuy }
                val sells = results.count { it.signal.isSell }
                val holds = results.size - buys - sells
                Column(horizontalAlignment = Alignment.End) {
                    Text("$buys buy", color = signalColor(Signal.BUY), fontWeight = FontWeight.SemiBold)
                    Text("$sells sell", color = signalColor(Signal.SELL), fontWeight = FontWeight.SemiBold)
                    Text("$holds hold", color = signalColor(Signal.HOLD), fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
            ScoreBar(avg * 2)
            val bestBuy = results.filter { it.signal.isBuy }.maxByOrNull { it.confidence }
            val bestSell = results.filter { it.signal.isSell }.maxByOrNull { it.confidence }
            if (bestBuy != null || bestSell != null) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    bestBuy?.let { TopPick("Top buy", it, Modifier.weight(1f), onOpen) }
                    bestSell?.let { TopPick("Top sell", it, Modifier.weight(1f), onOpen) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "${style.label} mode · background scan every $refreshMinutes min",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TopPick(label: String, r: AnalysisResult, modifier: Modifier, onOpen: (String) -> Unit) {
    Card(
        onClick = { onOpen(r.asset.symbol) },
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = signalColor(r.signal).copy(alpha = 0.12f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(r.asset.displaySymbol, style = MaterialTheme.typography.titleMedium)
            Text("${r.confidence}% · ${r.signal.label}", color = signalColor(r.signal), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun SignalCard(r: AnalysisResult, onClick: () -> Unit) {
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
                    Text(r.asset.displaySymbol, style = MaterialTheme.typography.titleMedium)
                    Text(
                        r.asset.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Sparkline(
                    data = r.chartIntraday.ifEmpty { r.chartDaily.takeLast(30) },
                    color = changeColor(r.changePct),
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
                        progress = { r.confidence / 100f },
                        color = sigColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                r.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
