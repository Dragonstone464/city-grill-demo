package com.tradepulse.app.ui.screens

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.model.Settings
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.DisclaimerText
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import java.util.Locale

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun <T> Choice(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Text(label)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(text(o)) }) }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun ToggleRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title); Hint(hint)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel, onOpenGuide: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var accountText by remember { mutableStateOf(String.format(Locale.US, "%.0f", s.accountSize)) }
    var risk by remember(s.riskPct) { mutableFloatStateOf(s.riskPct.toFloat()) }
    var minConf by remember(s.minConfidence) { mutableFloatStateOf(s.minConfidence.toFloat()) }
    var notifyConf by remember(s.notifyThreshold) { mutableFloatStateOf(s.notifyThreshold.toFloat()) }
    fun set(f: (Settings) -> Settings) = vm.updateSettings(f(s))

    ScreenScaffold(title = "Settings") { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard(title = "Live scanner") {
                    ToggleRow(
                        "Scan in the background",
                        "Keeps scanning with the screen off (shows a permanent notification). Pauses while the US market is closed unless crypto is on.",
                        s.liveScanner,
                    ) { vm.setLiveScanner(it) }
                    Spacer(Modifier.height(10.dp))
                    Choice("Update 5-minute signals every", listOf(30, 60, 120), s.scanIntervalSec, { if (it < 60) "$it s" else "${it / 60} min" }) { v -> set { it.copy(scanIntervalSec = v) } }
                    Choice("Re-scan the whole market every", listOf(3, 5, 10), s.snapshotIntervalMin, { "$it min" }) { v -> set { it.copy(snapshotIntervalMin = v) } }
                    Hint("A full market scan downloads about 3 MB. Every 5 minutes ≈ 230 MB per trading day — use Wi-Fi if your data plan is limited.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("Battery optimisation settings") }
                    Hint("Exclude TradePulse from battery optimisation so Android doesn't pause the scanner.")
                }
            }
            item {
                SectionCard(title = "Which stocks to analyse") {
                    Hint("Every scan checks all NYSE and Nasdaq stocks, then analyses the most active ones minute by minute.")
                    Spacer(Modifier.height(10.dp))
                    Choice("Analyse the top … stocks in play", listOf(10, 20, 30, 45, 60), s.maxStocks, { "$it" }) { v -> set { it.copy(maxStocks = v) } }
                    Choice("Minimum price", listOf(1.0, 2.0, 5.0, 10.0), s.minPrice, { "$" + String.format(Locale.US, "%.0f", it) }) { v -> set { it.copy(minPrice = v) } }
                    Choice("Minimum traded today", listOf(1.0, 5.0, 20.0, 100.0), s.minDollarVolumeM, { "$" + String.format(Locale.US, "%.0f", it) + "M" }) { v -> set { it.copy(minDollarVolumeM = v) } }
                    ToggleRow("Include ETFs", "Index and sector funds (SPY, QQQ, leveraged ETFs…)", s.includeEtfs) { v -> set { it.copy(includeEtfs = v) } }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow("Include crypto", "Scans all Binance coins around the clock", s.includeCrypto) { v -> set { it.copy(includeCrypto = v) } }
                    if (s.includeCrypto) {
                        Spacer(Modifier.height(8.dp))
                        Choice("Analyse the top … coins", listOf(5, 10, 20), s.maxCrypto, { "$it" }) { v -> set { it.copy(maxCrypto = v) } }
                    }
                }
            }
            item {
                SectionCard(title = "Signals") {
                    Text("Show Buy / Sell at ≥ ${minConf.toInt()}% confidence")
                    Slider(
                        value = minConf, onValueChange = { minConf = it.toInt().toFloat() },
                        onValueChangeFinished = { set { it.copy(minConfidence = minConf.toInt()) } },
                        valueRange = 51f..65f,
                    )
                    Hint("Confidence is the model's measured hit rate on unseen data. 50% = coin flip. Higher threshold = fewer but better signals.")
                    Spacer(Modifier.height(12.dp))
                    ToggleRow("Notifications", "Alert me for new live signals (they disappear when the 5 minutes are over)", s.notificationsEnabled) { v -> set { it.copy(notificationsEnabled = v) } }
                    if (s.notificationsEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Text("Only notify at ≥ ${notifyConf.toInt()}% confidence")
                        Slider(
                            value = notifyConf, onValueChange = { notifyConf = it.toInt().toFloat() },
                            onValueChangeFinished = { set { it.copy(notifyThreshold = notifyConf.toInt()) } },
                            valueRange = 51f..70f,
                        )
                    }
                }
            }
            item {
                SectionCard(title = "Risk management") {
                    OutlinedTextField(
                        value = accountText,
                        onValueChange = { t ->
                            accountText = t.filter { it.isDigit() || it == '.' }
                            accountText.toDoubleOrNull()?.takeIf { it > 0 }?.let { v -> set { it.copy(accountSize = v) } }
                        },
                        label = { Text("Account size (USD)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Risk per trade: ${String.format(Locale.US, "%.2f", risk)}% of account")
                    Slider(
                        value = risk,
                        onValueChange = { risk = (Math.round(it * 4) / 4f) },
                        onValueChangeFinished = { set { it.copy(riskPct = risk.toDouble()) } },
                        valueRange = 0.25f..2f,
                    )
                    Hint("Scalpers usually risk 0.25–1% per trade. Trade plans size every position from this.")
                }
            }
            item {
                SectionCard(title = "Learn") {
                    Hint("How the scanner and the 5-minute model work, and the rules of short-term trading.")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onOpenGuide) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                        Text("  How it works")
                    }
                }
            }
            item {
                SectionCard(title = "About") {
                    Text(
                        "TradePulse 2.0 · Data: Nasdaq Trader symbol directory, Yahoo Finance (real-time Nasdaq prices, 1-minute bars, fundamentals), " +
                            "Binance (crypto), Yahoo Finance & Google News (headlines). Free public sources — no guarantee of completeness or timeliness.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    DisclaimerText()
                }
            }
        }
    }
}
