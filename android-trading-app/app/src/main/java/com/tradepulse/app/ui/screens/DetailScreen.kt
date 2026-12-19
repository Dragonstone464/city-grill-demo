package com.tradepulse.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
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
import com.tradepulse.app.model.Contribution
import com.tradepulse.app.model.InfoRow
import com.tradepulse.app.model.ModelStats
import com.tradepulse.app.model.NewsItem
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.SignalResult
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
import com.tradepulse.app.ui.theme.Neutral
import com.tradepulse.app.ui.theme.signalColor
import java.util.Locale
import kotlin.math.abs

@Composable
fun DetailScreen(vm: MainViewModel, symbol: String, onBack: () -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pinned by vm.pinned.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val r = snap.results.find { it.asset.symbol == symbol }
    val isPinned = pinned.any { it.symbol == symbol }

    ScreenScaffold(
        title = r?.asset?.displaySymbol ?: symbol,
        subtitle = r?.asset?.name,
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = {
            if (r != null) {
                IconButton(onClick = { if (isPinned) vm.unpin(symbol) else vm.pin(r.asset) }) {
                    Icon(
                        if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (isPinned) "Unpin" else "Pin: always analyse",
                    )
                }
            }
        },
    ) { padding ->
        if (r == null) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "$symbol is no longer in play, so it dropped out of the latest scan. Pin it from the Pinned tab to analyse it every scan.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@ScreenScaffold
        }
        val model = snap.models.firstOrNull { it.type == r.asset.type }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { HeroCard(r, now) }
            item { ChartCard(r) }
            item { WhyCard(r) }
            r.risk?.let { item { TradePlanCard(r, settings) } }
            item { InfoCard("Why it's in play", r.inPlayReason, r.context) }
            if (r.fundamentals.isNotEmpty()) item { InfoCard("Company fundamentals", null, r.fundamentals) }
            item { NewsCard(r.news) }
            model?.let { item { ModelCard(it) } }
            if (r.notes.isNotEmpty()) item {
                SectionCard(title = "Notes") {
                    r.notes.forEach {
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
private fun HeroCard(r: SignalResult, now: Long) {
    val color = signalColor(r.signal)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatPrice(r.price), style = MaterialTheme.typography.headlineMedium)
                Text(fmtChange(r.changePct) + if (r.asset.type.name == "CRYPTO") " 24h" else " today", color = changeColor(r.changePct), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                SignalPill(r.signal, large = true)
            }
            ConfidenceRing(r.confidence, color)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Expected in 5 min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(String.format(Locale.US, "%+.3f%%", r.expectedMovePct), fontWeight = FontWeight.Bold, color = if (r.signal == Signal.HOLD) Neutral else color)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Chance of rise", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(String.format(Locale.US, "%.1f%%", r.probabilityUp * 100), fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Signal valid for", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val rem = r.validUntil - now
                Text(if (!r.actionable) "—" else if (rem > 0) countdown(rem) else "expired", fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(r.summary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Confidence = how often the model was right when it made predictions like this one on recent data it had not seen.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartCard(r: SignalResult) {
    val levels = r.risk?.let { listOf(it.stopLoss to Bear, it.target to Bull, it.entry to Accent) } ?: emptyList()
    SectionCard(title = "Last ${r.chart.size} minutes") {
        Box(Modifier.fillMaxWidth().height(220.dp)) {
            PriceChart(data = r.chart, levels = levels, overlay = r.chartVwap, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend("VWAP", Neutral)
            if (levels.isNotEmpty()) {
                Legend("Entry", Accent); Legend("Stop", Bear); Legend("Target", Bull)
            }
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WhyCard(r: SignalResult) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val maxAbs = r.contributions.maxOfOrNull { abs(it.contribution) }?.takeIf { it > 0 } ?: 1.0
    SectionCard(title = "Why this decision?") {
        Text(
            "Each factor below pushed the prediction up (green, right) or down (red, left). Bar length = how strongly.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        val shown = if (showAll) r.contributions else r.contributions.take(7)
        shown.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ContributionRow(c, maxAbs)
        }
        if (r.contributions.size > 7) {
            Text(
                if (showAll) "Show fewer" else "Show all ${r.contributions.size} factors",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp).clickable { showAll = !showAll },
            )
        }
    }
}

@Composable
private fun ContributionRow(c: Contribution, maxAbs: Double) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(c.value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    c.contribution > 0.02 -> "▲ up"
                    c.contribution < -0.02 -> "▼ down"
                    else -> "neutral"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = when {
                    c.contribution > 0.02 -> Bull
                    c.contribution < -0.02 -> Bear
                    else -> Neutral
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        ScoreBar(c.contribution / maxAbs, height = 6.dp)
        Spacer(Modifier.height(6.dp))
        Text(c.explanation, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TradePlanCard(r: SignalResult, settings: Settings) {
    val plan = r.risk ?: return
    val long = plan.direction > 0
    val sized = sizePosition(plan, settings, r.asset.type)
    fun pct(v: Double) = String.format(Locale.US, "%+.2f%%", (v / plan.entry - 1) * 100)
    SectionCard(title = if (long) "Trade plan · buy, exit within 5 min" else "Trade plan · sell / short, exit within 5 min") {
        if (!long) {
            Text(
                "If you hold it: a short-term drop is expected. If you trade short: plan below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
        }
        LabelValue("Entry (now)", formatPrice(plan.entry))
        LabelValue("Stop loss", "${formatPrice(plan.stopLoss)}  (${pct(plan.stopLoss)})", Bear)
        LabelValue("Target", "${formatPrice(plan.target)}  (${pct(plan.target)})", Bull)
        LabelValue("Time stop", "exit after 5 minutes")
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        LabelValue("Suggested size", fmtUnits(sized.units, r.asset.type))
        LabelValue("Position value", fmtMoney(sized.value))
        LabelValue("Max loss at stop", fmtMoney(sized.maxLoss), Bear)
        Spacer(Modifier.height(6.dp))
        Text(
            "Sized to risk ${String.format(Locale.US, "%.2f", settings.riskPct)}% of a ${fmtMoney(settings.accountSize)} account. ${plan.basis} " +
                "Use limit orders — on a 5-minute trade, slippage and fees matter.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoCard(title: String, subtitle: String?, rows: List<InfoRow>) {
    SectionCard(title = title) {
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
        }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.name, style = MaterialTheme.typography.bodyMedium)
                    if (row.hint.isNotBlank()) {
                        Text(row.hint, style = MaterialTheme.typography.labelSmall,
                            color = if (row.hint.startsWith("Earnings")) Neutral else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(row.value, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ModelCard(m: ModelStats) {
    SectionCard(title = "How reliable is the model?") {
        ModelLine(m)
        Spacer(Modifier.height(8.dp))
        Text(
            "Trained on ${String.format(Locale.US, "%,d", m.trainSamples)} recent 5-minute windows from ${m.symbols} symbols, " +
                "then tested on the newest ${String.format(Locale.US, "%,d", m.testSamples)} windows it had never seen. Retrained every 20 minutes. " +
                "Trained " + DateUtils.getRelativeTimeSpanString(m.trainedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) + ".",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text("Hit rate by prediction strength (unseen data)", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        m.buckets.filter { it.samples > 0 }.forEach { b ->
            LabelValue(
                "${b.label} (${b.samples})",
                String.format(Locale.US, "%.1f%% right · avg %+.3f%%", b.accuracy * 100, b.avgReturnPct),
                when {
                    b.samples < 100 -> Color.Unspecified
                    b.accuracy >= 0.53 -> Bull
                    b.accuracy < 0.5 -> Bear
                    else -> Color.Unspecified
                },
            )
        }
        if (m.signalSamples > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Simulated signals at your confidence threshold: ${m.signalSamples} trades, average ${String.format(Locale.US, "%+.3f%%", m.avgSignalReturnPct)} per trade after spread (before fees).",
                style = MaterialTheme.typography.bodySmall,
                color = if (m.avgSignalReturnPct > 0) Bull else Bear,
            )
        }
    }
}

@Composable
private fun NewsCard(news: List<NewsItem>) {
    val uri = LocalUriHandler.current
    SectionCard(title = "Latest news") {
        if (news.isEmpty()) Text("No recent headlines found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        news.forEachIndexed { idx, n ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = n.link.startsWith("http")) { runCatching { uri.openUri(n.link) } }
                    .padding(vertical = 10.dp),
            ) {
                val (label, color) = when {
                    n.sentiment > 0.15 -> "Positive" to Bull
                    n.sentiment < -0.15 -> "Negative" to Bear
                    else -> "Neutral" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(Modifier.weight(1f)) {
                    Text(n.title, style = MaterialTheme.typography.bodyMedium)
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
                    "Headlines from the last 6 hours nudge the prediction; tap to read.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
