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
import androidx.compose.foundation.lazy.LazyColumn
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
import com.tradepulse.app.model.TradingStyle
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.DisclaimerText
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import java.util.Locale

@Composable
fun SettingsScreen(vm: MainViewModel, onOpenGuide: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var accountText by remember { mutableStateOf(String.format(Locale.US, "%.0f", s.accountSize)) }
    var risk by remember(s.riskPct) { mutableFloatStateOf(s.riskPct.toFloat()) }
    var threshold by remember(s.notifyThreshold) { mutableFloatStateOf(s.notifyThreshold.toFloat()) }

    ScreenScaffold(title = "Settings") { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard(title = "Trading style") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TradingStyle.entries.forEach { st ->
                            FilterChip(selected = s.style == st, onClick = { vm.updateSettings(s.copy(style = st)) }, label = { Text(st.label) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(s.style.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard(title = "Risk management") {
                    OutlinedTextField(
                        value = accountText,
                        onValueChange = { t ->
                            accountText = t.filter { it.isDigit() || it == '.' }
                            accountText.toDoubleOrNull()?.takeIf { it > 0 }?.let { vm.updateSettings(s.copy(accountSize = it)) }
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
                        onValueChangeFinished = { vm.updateSettings(s.copy(riskPct = risk.toDouble())) },
                        valueRange = 0.25f..3f,
                    )
                    Text(
                        "Professionals rarely risk more than 1–2% per trade. Position sizes in each trade plan follow this setting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                SectionCard(title = "Background scanning") {
                    Text("Scan the watchlist every:")
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60, 120).forEach { m ->
                            FilterChip(
                                selected = s.refreshMinutes == m,
                                onClick = { vm.updateSettings(s.copy(refreshMinutes = m)) },
                                label = { Text(if (m < 60) "$m min" else "${m / 60} h") },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Signal notifications")
                            Text(
                                "Alert me when a new Buy/Sell appears",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = s.notificationsEnabled, onCheckedChange = { vm.updateSettings(s.copy(notificationsEnabled = it)) })
                    }
                    if (s.notificationsEnabled) {
                        Spacer(Modifier.height(8.dp))
                        Text("Only notify at ≥ ${threshold.toInt()}% confidence")
                        Slider(
                            value = threshold,
                            onValueChange = { threshold = it },
                            onValueChangeFinished = { vm.updateSettings(s.copy(notifyThreshold = threshold.toInt())) },
                            valueRange = 40f..90f,
                            steps = 9,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Android may delay background work to save battery. For the most reliable scans, " +
                            "exclude TradePulse from battery optimisation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("Open battery settings") }
                }
            }
            item {
                SectionCard(title = "Learn") {
                    Text(
                        "How every strategy works, when it's reliable and the day-trading rules the app follows.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onOpenGuide) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                        Text("  Strategy guide")
                    }
                }
            }
            item {
                SectionCard(title = "About") {
                    Text("TradePulse 1.0 · data: Yahoo Finance, Binance, Google News (free public feeds, may be delayed).", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    DisclaimerText()
                }
            }
        }
    }
}
