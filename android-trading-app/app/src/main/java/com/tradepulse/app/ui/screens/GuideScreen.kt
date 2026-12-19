package com.tradepulse.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import com.tradepulse.app.ui.theme.Bear
import com.tradepulse.app.ui.theme.Bull

private class GuideEntry(val title: String, val what: String, val buy: String, val sell: String, val bestIn: String)

private val strategies = listOf(
    GuideEntry(
        "Trend following (EMA 9/21, SMA 50/200)",
        "Prices tend to keep moving in the direction of the trend. Fast averages crossing slow averages mark trend changes.",
        "EMA 9 crosses above EMA 21; price above SMA 50; SMA 50 above SMA 200 (golden cross).",
        "EMA 9 crosses below EMA 21; price below SMA 50; death cross.",
        "Trending markets (ADX > 25).",
    ),
    GuideEntry(
        "MACD momentum",
        "Difference between the 12- and 26-period EMAs versus its 9-period signal line. Measures acceleration.",
        "MACD crosses above the signal line, histogram rising, ideally above zero.",
        "MACD crosses below the signal line, histogram falling.",
        "Trending markets; confirms trend entries.",
    ),
    GuideEntry(
        "RSI mean reversion",
        "The Relative Strength Index (0–100) shows when a move has gone too far, too fast.",
        "RSI below 30 (oversold), especially when it climbs back above 30.",
        "RSI above 70 (overbought), especially when it falls back below 70.",
        "Range-bound markets. In strong trends RSI can stay extreme for a long time — the app lowers its weight then.",
    ),
    GuideEntry(
        "Bollinger Bands",
        "Bands two standard deviations around a 20-period average. ~95% of closes fall inside them. A squeeze (narrow bands) precedes big moves.",
        "Close below the lower band in a range.",
        "Close above the upper band in a range.",
        "Ranges for reversals; squeezes warn of breakouts.",
    ),
    GuideEntry(
        "Stochastic oscillator",
        "Where the close sits within the recent high–low range. %K crossing %D gives timing signals.",
        "%K crosses above %D below 20–25.",
        "%K crosses below %D above 75–80.",
        "Choppy, sideways markets.",
    ),
    GuideEntry(
        "Breakout (Donchian 20-bar channel)",
        "When price escapes its recent range on high volume, a new move often begins (the 'Turtle' rule).",
        "Close above the 20-bar high with volume ≥ 1.5× average.",
        "Close below the 20-bar low with high volume.",
        "Transitions from range to trend. Low-volume breakouts often fail.",
    ),
    GuideEntry(
        "VWAP (day trading)",
        "Volume-weighted average price of the session — the benchmark institutions trade against.",
        "Price above a rising VWAP, or reclaiming VWAP from below.",
        "Price below a falling VWAP, or losing VWAP.",
        "Intraday only. Price stretched > 3 ATR from VWAP tends to snap back.",
    ),
    GuideEntry(
        "Volume & On-Balance Volume",
        "Volume confirms price. OBV adds volume on up days and subtracts it on down days to reveal accumulation.",
        "OBV rising above its average; volume spike on a green bar; bullish divergence.",
        "OBV falling; volume spike on a red bar; price up while OBV falls (divergence).",
        "All markets, as confirmation.",
    ),
    GuideEntry(
        "ADX / DMI trend strength",
        "ADX measures how strong a trend is (not its direction); +DI and -DI show direction.",
        "ADX > 25 with +DI above -DI.",
        "ADX > 25 with -DI above +DI.",
        "Used to detect the market regime and re-weight all other strategies.",
    ),
    GuideEntry(
        "Candlestick patterns",
        "Single- and two-bar patterns that show a shift in control between buyers and sellers.",
        "Bullish engulfing; hammer after a decline.",
        "Bearish engulfing; shooting star after a rally.",
        "At support/resistance, with confirmation.",
    ),
    GuideEntry(
        "Relative strength vs market",
        "Compares the asset's 20-day return with the S&P 500 (stocks) or Bitcoin (crypto).",
        "Outperforming the benchmark — leaders tend to keep leading.",
        "Underperforming the benchmark.",
        "Picking the strongest names in a rising market.",
    ),
    GuideEntry(
        "News sentiment",
        "Recent headlines from Yahoo Finance and Google News scored with a finance-specific word list (earnings beats, downgrades, lawsuits, ETF approvals…). Newer news counts more.",
        "Clearly positive news flow.",
        "Clearly negative news flow.",
        "Catalyst-driven moves; never trade on a headline alone.",
    ),
)

private val rules = listOf(
    "Risk at most 1–2% of your account on a single trade. The trade plan sizes positions for you.",
    "Always set a stop loss before entering. The app places it 2–2.5× ATR away so normal noise doesn't stop you out.",
    "Aim for at least 1.5–2× reward for every 1× risk. Take partial profits at target 1 and move your stop to break-even.",
    "Trade with the higher-timeframe trend. Confidence is higher when intraday and daily signals agree.",
    "Avoid the first 5–15 minutes after the US open (15:30 CET / 9:30 ET) and major news releases — spreads and whipsaws are worst then.",
    "Never average down on a losing day trade. Cut losers fast, let winners run.",
    "In the US, the Pattern Day Trader rule requires $25,000 in a margin account to make 4+ day trades in 5 business days.",
    "Keep a journal. The Track record tab paper-trades every signal so you can verify the edge before using real money.",
    "Stop trading for the day after hitting a pre-set maximum daily loss (e.g. 3% of the account).",
    "Crypto trades 24/7 and is far more volatile than stocks — use smaller positions.",
)

@Composable
fun GuideScreen(onBack: () -> Unit) {
    ScreenScaffold(
        title = "Strategy guide",
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard(title = "How TradePulse decides") {
                    Text(
                        "1. Downloads 1 year of daily bars and 5 days of 5-minute bars, plus recent headlines.\n" +
                            "2. Detects the market regime with ADX (trending vs range-bound).\n" +
                            "3. Runs 12 independent strategies; each votes from −1 (sell) to +1 (buy). Trend tools get more weight in trends, oscillators more in ranges.\n" +
                            "4. Blends intraday, daily and news votes according to your trading style.\n" +
                            "5. Confidence combines signal strength, how many strategies agree, whether timeframes align and how often similar signals were right in a backtest.\n" +
                            "6. Builds a trade plan with stop loss, targets and position size from volatility (ATR).",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item { Text("Strategies", style = MaterialTheme.typography.titleMedium) }
            items(strategies, key = { it.title }) { g ->
                SectionCard(title = g.title) {
                    Text(g.what, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("Buy: ${g.buy}", color = Bull, style = MaterialTheme.typography.bodySmall)
                    Text("Sell: ${g.sell}", color = Bear, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("Works best: ${g.bestIn}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionCard(title = "Day-trading rules of thumb") {
                    rules.forEachIndexed { i, r ->
                        Text("${i + 1}. $r", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp))
                    }
                }
            }
            item {
                Text(
                    "No strategy wins every time. Most retail day traders lose money; treat signals as a second opinion, not a guarantee.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}
