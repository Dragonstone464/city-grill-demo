package com.tradepulse.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.model.AnalysisResult
import com.tradepulse.app.model.BacktestStats
import com.tradepulse.app.model.NewsItem
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.StrategyResult
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.ConfidenceRing
import com.tradepulse.app.ui.components.DisclaimerText
import com.tradepulse.app.ui.components.LabelValue
import com.tradepulse.app.ui.components.PriceChart
import com.tradepulse.app.ui.components.ScoreBar
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import com.tradepulse.app.ui.components.SignalPill
import com.tradepulse.app.ui.components.changeColor
import com.tradepulse.app.ui.components.fmtChange
import com.tradepulse.app.ui.components.fmtMoney
import com.tradepulse.app.ui.components.fmtUnits
import com.tradepulse.app.ui.components.sizePosition
import com.tradepulse.app.ui.theme.Accent
import com.tradepulse.app.ui.theme.Bear
import com.tradepulse.app.ui.theme.Bull
import com.tradepulse.app.ui.theme.scoreColor
import com.tradepulse.app.ui.theme.signalColor
import java.util.Locale

@Composable
fun DetailScreen(vm: MainViewModel, symbol: String, onBack: () -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val r = snap.results.find { it.asset.symbol == symbol }

    ScreenScaffold(
        title = r?.asset?.displaySymbol ?: symbol,
        subtitle = r?.asset?.name,
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
    ) { padding ->
        if (r == null) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No analysis for $symbol yet. Pull down to refresh on the Signals screen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@ScreenScaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { HeroCard(r) }
            item { ChartCard(r) }
            item { WhyCard(r) }
            r.risk?.let { item { TradePlanCard(r, settings) } }
            item {
                Text("Strategy breakdown", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Each strategy votes from strongly bearish (left) to strongly bullish (right). " +
                        "Weights adapt to the market regime: ${r.regime.lowercase()}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(r.strategies, key = { "${it.timeframe}-${it.id}" }) { StrategyRow(it) }
            if (r.backtests.isNotEmpty()) item { BacktestCard(r.backtests) }
            if (r.indicators.isNotEmpty()) item {
                SectionCard(title = "Key indicators") {
                    r.indicators.forEach { ind ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(ind.name, style = MaterialTheme.typography.bodyMedium)
                                Text(ind.hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(ind.value, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item { NewsCard(r.news) }
            if (r.dataNotes.isNotEmpty()) item {
                SectionCard(title = "Notes") {
                    r.dataNotes.forEach {
                        Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                DisclaimerText(Modifier.padding(vertical = 8.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun HeroCard(r: AnalysisResult) {
    val color = signalColor(r.signal)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatPrice(r.price) + " " + r.currency, style = MaterialTheme.typography.headlineMedium)
                Text(fmtChange(r.changePct) + " today", color = changeColor(r.changePct), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                SignalPill(r.signal, large = true)
            }
            ConfidenceRing(r.confidence, color)
        }
        Spacer(Modifier.height(14.dp))
        Row {
            Text("Bearish", style = MaterialTheme.typography.labelSmall, color = Bear)
            Spacer(Modifier.weight(1f))
            Text("Score ${String.format(Locale.US, "%+.0f", r.score * 100)}", style = MaterialTheme.typography.labelSmall, color = scoreColor(r.score))
            Spacer(Modifier.weight(1f))
            Text("Bullish", style = MaterialTheme.typography.labelSmall, color = Bull)
        }
        Spacer(Modifier.height(4.dp))
        ScoreBar(r.score, height = 10.dp)
        Spacer(Modifier.height(14.dp))
        Text(r.summary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Regime: ${r.regime} · analysed " +
                DateUtils.getRelativeTimeSpanString(r.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartCard(r: AnalysisResult) {
    var intraday by rememberSaveable { mutableStateOf(r.chartIntraday.isNotEmpty()) }
    val levels = r.risk?.let { listOf(it.stopLoss to Bear, it.target1 to Bull, it.entry to Accent) } ?: emptyList()
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Price", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (r.chartIntraday.isNotEmpty()) {
                FilterChip(selected = intraday, onClick = { intraday = true }, label = { Text("Intraday") })
            }
            FilterChip(selected = !intraday, onClick = { intraday = false }, label = { Text("6 months") })
        }
        Spacer(Modifier.height(8.dp))
        PriceChart(
            data = if (intraday) r.chartIntraday else r.chartDaily,
            levels = levels,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        )
        if (levels.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Legend("Entry", Accent); Legend("Stop", Bear); Legend("Target 1", Bull)
            }
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).padding(1.dp)) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawCircle(color) }
        }
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WhyCard(r: AnalysisResult) {
    SectionCard(title = "Why this decision?") {
        if (r.bullishFactors.isEmpty() && r.bearishFactors.isEmpty()) {
            Text("No strategy produced a strong vote either way.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (r.bullishFactors.isNotEmpty()) {
            Text("Reasons to buy", color = Bull, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            r.bullishFactors.take(6).forEach { Factor(it, true) }
        }
        if (r.bearishFactors.isNotEmpty()) {
            if (r.bullishFactors.isNotEmpty()) Spacer(Modifier.height(10.dp))
            Text("Reasons to sell / be careful", color = Bear, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            r.bearishFactors.take(6).forEach { Factor(it, false) }
        }
    }
}

@Composable
private fun Factor(text: String, bullish: Boolean) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Icon(
            if (bullish) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (bullish) Bull else Bear,
            modifier = Modifier.size(18.dp).padding(top = 2.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TradePlanCard(r: AnalysisResult, settings: Settings) {
    val plan = r.risk ?: return
    val long = plan.direction > 0
    val sized = sizePosition(plan, settings, r.asset.type)
    fun pctFromEntry(v: Double) = String.format(Locale.US, "%+.2f%%", (v / plan.entry - 1) * 100)
    SectionCard(title = if (long) "Trade plan · long" else "Trade plan · sell / short") {
        if (!long) {
            Text(
                "If you own it: consider selling or tightening your stop. If you trade short: plan below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
        }
        LabelValue("Entry (current price)", formatPrice(plan.entry))
        LabelValue("Stop loss", "${formatPrice(plan.stopLoss)}  (${pctFromEntry(plan.stopLoss)})", Bear)
        LabelValue("Target 1 · 1.5R", "${formatPrice(plan.target1)}  (${pctFromEntry(plan.target1)})", Bull)
        LabelValue("Target 2 · 3R", "${formatPrice(plan.target2)}  (${pctFromEntry(plan.target2)})", Bull)
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        LabelValue("Suggested size", fmtUnits(sized.units, r.asset.type))
        LabelValue("Position value", fmtMoney(sized.value))
        LabelValue("Max loss if stopped", fmtMoney(sized.maxLoss), Bear)
        Spacer(Modifier.height(6.dp))
        Text(
            "Sized to risk ${String.format(Locale.US, "%.2f", settings.riskPct)}% of a ${fmtMoney(settings.accountSize)} account. ${plan.basis} " +
                "Tip: take partial profit at target 1 and move the stop to break-even.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StrategyRow(s: StrategyResult) {
    var expanded by rememberSaveable(s.id, s.timeframe) { mutableStateOf(true) }
    SectionCard(Modifier.clickable { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    s.timeframe.label + " · weight ${String.format(Locale.US, "%.1f", s.weight)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val verdict = when {
                s.score >= 0.5 -> "Strong buy"
                s.score >= 0.1 -> "Buy"
                s.score <= -0.5 -> "Strong sell"
                s.score <= -0.1 -> "Sell"
                else -> "Neutral"
            }
            Text(verdict, color = scoreColor(s.score), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(8.dp))
        ScoreBar(s.score)
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(s.explanation, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BacktestCard(list: List<BacktestStats>) {
    SectionCard(title = "Historical check (backtest)") {
        Text(
            "How often the technical strategy mix was right when it gave the same kind of signal in the past " +
                "(no fees, no slippage, news not included).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        list.forEach { bt ->
            Spacer(Modifier.height(10.dp))
            Text("${bt.label} · held ${bt.horizonLabel}", fontWeight = FontWeight.SemiBold)
            LabelValue(
                "Buy signals (${bt.longSignals})",
                if (bt.longSignals == 0) "—" else "${pct(bt.longHitRate)} right · avg ${String.format(Locale.US, "%+.2f%%", bt.longAvgReturnPct)}",
                hitColor(bt.longHitRate, bt.longSignals),
            )
            LabelValue(
                "Sell signals (${bt.shortSignals})",
                if (bt.shortSignals == 0) "—" else "${pct(bt.shortHitRate)} right · avg ${String.format(Locale.US, "%+.2f%%", bt.shortAvgReturnPct)}",
                hitColor(bt.shortHitRate, bt.shortSignals),
            )
        }
    }
}

private fun pct(x: Double) = String.format(Locale.US, "%.0f%%", x * 100)

private fun hitColor(hit: Double, n: Int): Color = when {
    n == 0 -> Color.Unspecified
    hit >= 0.55 -> Bull
    hit < 0.45 -> Bear
    else -> Color.Unspecified
}

@Composable
private fun NewsCard(news: List<NewsItem>) {
    val uri = LocalUriHandler.current
    SectionCard(title = "Latest news") {
        if (news.isEmpty()) {
            Text("No recent headlines found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        news.forEachIndexed { idx, n ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = n.link.startsWith("http")) { runCatching { uri.openUri(n.link) } }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                val (label, color) = when {
                    n.sentiment > 0.15 -> "Positive" to Bull
                    n.sentiment < -0.15 -> "Negative" to Bear
                    else -> "Neutral" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(Modifier.weight(1f)) {
                    Text(n.title, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        n.source + " · " + DateUtils.getRelativeTimeSpanString(n.publishedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        if (news.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Icon(Icons.Filled.Info, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(
                    "Sentiment is scored on-device from headlines; tap to read the article.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
