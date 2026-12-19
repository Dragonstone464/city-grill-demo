package com.tradepulse.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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

private val sections = listOf(
    "1 · Scanning the whole market" to
        "Every few minutes TradePulse downloads the official list of all NYSE, NYSE American, NYSE Arca and Nasdaq stocks " +
        "(about 7,000 common stocks) and fetches a real-time quote for every one of them in batches. Crypto: all coins traded on Binance.",
    "2 · Finding the stocks in play" to
        "Day traders only trade what is moving. Each stock gets an 'in play' score from its relative volume (today's volume vs. " +
        "normal for this time of day), the size of today's move and how much money is changing hands. Stocks under your minimum price " +
        "or liquidity, or with wide bid/ask spreads, are skipped. The top ones (30 by default) plus your pinned symbols go to step 3.",
    "3 · Reading the 1-minute chart" to
        "For each candidate the app loads the last 5 days of 1-minute candles and computes 19 short-term inputs: 1-, 5- and 15-minute " +
        "momentum, distance from VWAP, RSI(7), EMA 9/21, a fast MACD(6,13,5), volume surges, buying/selling pressure (where candles " +
        "close within their range, weighted by volume), position in the day's range, 30-minute breakouts, Bollinger position, the " +
        "market's own 5-minute move (SPY or Bitcoin), relative strength vs. the market, the move vs. yesterday's close, the opening " +
        "and closing half hours, and volatility.",
    "4 · Learning what predicts the next 5 minutes" to
        "Instead of fixed rules, a logistic-regression model learns from tens of thousands of recent 5-minute windows which inputs " +
        "actually preceded rises or drops. It is retrained every 20 minutes so it adapts to today's market. Because the model is " +
        "linear, every prediction can be explained: each input's push up or down is shown in 'Why this decision?'.",
    "5 · Honest confidence" to
        "Before the model is used, it is tested on the newest 20% of the data, which it never saw during training. The confidence " +
        "you see is the hit rate of similar predictions in that test (for example: 'when it predicted a rise this strongly, it was " +
        "right 56% of the time'). 50% means coin flip.",
    "6 · News and fundamentals" to
        "Headlines from the last 6 hours (Yahoo Finance, Google News) are scored for sentiment and nudge the prediction. " +
        "Fundamentals (market cap, P/E, EPS, analyst rating, earnings date, 52-week range, 50/200-day averages) are shown as " +
        "context. They matter a lot over months but very little over 5 minutes, except earnings days, which bring big, fast moves.",
    "7 · From prediction to signal" to
        "A Buy or Sell appears only when the confidence reaches your threshold and the expected move is bigger than the bid/ask " +
        "spread, so the trade can pay for itself. Each signal is valid for the next 5 minutes. The Track record tab then checks " +
        "every signal against the real price 5 minutes later.",
)

private val rules = listOf(
    "Short-term price moves are mostly noise. Even professional high-frequency firms are right only slightly more than half the time; they profit from huge volume and very low costs.",
    "Fees and spread decide whether 5-minute trading pays off. A 0.05% spread plus commission can wipe out an edge of a few percent in hit rate. Use a zero-commission broker and limit orders.",
    "Check the Track record for at least a few days before trading real money. If 'Right' stays near 50%, there is no edge.",
    "Risk at most 0.25–1% of your account per trade and always use the stop loss. Stop for the day after a fixed loss (e.g. 2%).",
    "The first 5–15 minutes after the open (15:30 German time) and big news releases (CPI, Fed, earnings) are the most volatile. Spreads widen and signals are less reliable.",
    "In the US, the Pattern Day Trader rule requires $25,000 in a margin account to make more than 3 day trades in 5 business days.",
    "Profits from frequent trading are taxable. In Germany, capital gains tax applies to every closed trade.",
)

@Composable
fun GuideScreen(onBack: () -> Unit) {
    ScreenScaffold(
        title = "How it works",
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(sections, key = { it.first }) { (title, body) ->
                SectionCard(title = title) { Text(body, style = MaterialTheme.typography.bodyMedium) }
            }
            item {
                SectionCard(title = "Rules for 5-minute trading") {
                    rules.forEachIndexed { i, r ->
                        Text("${i + 1}. $r", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
            item {
                Text(
                    "No model can reliably predict the next 5 minutes. Treat signals as a statistical tilt, not a certainty.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}
