package com.tradepulse.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class AssetType { STOCK, CRYPTO }

@Serializable
data class Asset(val symbol: String, val name: String, val type: AssetType) {
    /** "BTC-USD" -> "BTC", "AAPL" -> "AAPL". */
    val displaySymbol: String
        get() = if (type == AssetType.CRYPTO) symbol.substringBefore("-") else symbol
}

/** One OHLCV bar. [time] is the bar's open time in epoch seconds (UTC). */
data class Candle(
    val time: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
)

@Serializable
enum class Signal(val label: String, val direction: Int) {
    STRONG_BUY("Strong Buy", 1),
    BUY("Buy", 1),
    HOLD("No edge", 0),
    SELL("Sell", -1),
    STRONG_SELL("Strong Sell", -1);

    val isBuy get() = direction > 0
    val isSell get() = direction < 0
}

/** One row of the whole-market snapshot (price + fundamentals). */
@Serializable
data class Quote(
    val symbol: String,
    val name: String,
    val type: AssetType,
    val price: Double,
    val changePct: Double,
    val volume: Double,
    val avgVolume: Double = 0.0,
    val dollarVolume: Double = price * volume,
    val bid: Double = 0.0,
    val ask: Double = 0.0,
    val marketCap: Double = 0.0,
    val exchange: String = "",
    val prevClose: Double = 0.0,
    val dayHigh: Double = 0.0,
    val dayLow: Double = 0.0,
    val trailingPE: Double? = null,
    val forwardPE: Double? = null,
    val eps: Double? = null,
    val analystRating: String? = null,
    val earningsTime: Long? = null,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null,
    val fiftyDayAvg: Double? = null,
    val twoHundredDayAvg: Double? = null,
    /** Exchange pair used for crypto bars, e.g. BTCUSDT. */
    val pair: String? = null,
) {
    val spreadPct: Double
        get() = if (bid > 0 && ask > 0 && ask >= bid && price > 0) (ask - bid) / price * 100 else 0.0
}

/** How much one model input pushed the prediction up (+) or down (−), in log-odds. */
@Serializable
data class Contribution(
    val id: String,
    val label: String,
    val value: String,
    val contribution: Double,
    val explanation: String,
)

@Serializable
data class NewsItem(
    val title: String,
    val link: String,
    val source: String,
    val publishedAt: Long,
    /** -1 .. +1 */
    val sentiment: Double,
)

@Serializable
data class RiskPlan(
    val direction: Int,
    val entry: Double,
    val stopLoss: Double,
    val target: Double,
    val riskPerUnit: Double,
    val basis: String,
)

@Serializable
data class InfoRow(val name: String, val value: String, val hint: String = "")

/** A 5-minute prediction for one asset. */
@Serializable
data class SignalResult(
    val asset: Asset,
    val price: Double,
    val changePct: Double,
    val signal: Signal,
    /** Model probability that the price is higher in 5 minutes. */
    val probabilityUp: Double,
    /** Probability of the predicted direction, in percent. */
    val confidence: Int,
    /** Expected 5-minute move in percent (signed). */
    val expectedMovePct: Double,
    /** Typical absolute 5-minute move in percent (volatility). */
    val typicalMovePct: Double,
    val spreadPct: Double,
    val barTime: Long,
    val validUntil: Long,
    val inPlayReason: String,
    val summary: String,
    val contributions: List<Contribution>,
    val risk: RiskPlan?,
    val news: List<NewsItem>,
    val fundamentals: List<InfoRow>,
    val context: List<InfoRow>,
    val chart: List<Double>,
    val chartVwap: List<Double>,
    val notes: List<String>,
    val pinned: Boolean,
    val actionable: Boolean,
    val updatedAt: Long,
)

/** Out-of-sample hit rate for predictions in one direction and probability range. */
@Serializable
data class BucketStat(
    val direction: Int,
    val lo: Double,
    val hi: Double,
    val samples: Int,
    val hits: Int,
    val avgReturnPct: Double,
) {
    val accuracy: Double get() = if (samples > 0) hits.toDouble() / samples else 0.0
    val label: String get() = "${(if (direction > 0) "Up" else "Down")} ${(lo * 100).toInt()}–${if (hi >= 1) "100" else (hi * 100).toInt().toString()}%"
}

@Serializable
data class ModelStats(
    val type: AssetType,
    val trainedAt: Long,
    val trainSamples: Int,
    val testSamples: Int,
    val symbols: Int,
    /** Share of test samples where the direction was predicted correctly. */
    val testAccuracy: Double,
    /** Share of "up" outcomes in the test set (what always guessing "up" would score). */
    val baseRateUp: Double,
    val buckets: List<BucketStat>,
    /** Average 5-minute return per test signal at the default threshold, after spread. */
    val avgSignalReturnPct: Double,
    val signalSamples: Int,
)

@Serializable
data class ScanStats(
    val universeSize: Int = 0,
    val quotedCount: Int = 0,
    val inPlayCount: Int = 0,
    val cryptoCount: Int = 0,
    val analysedCount: Int = 0,
    val marketState: String = "CLOSED",
    val lastSnapshotAt: Long = 0L,
    val lastScanAt: Long = 0L,
    val durationMs: Long = 0L,
    val errors: List<String> = emptyList(),
)

@Serializable
data class Snapshot(
    val results: List<SignalResult> = emptyList(),
    val stats: ScanStats = ScanStats(),
    val models: List<ModelStats> = emptyList(),
    val updatedAt: Long = 0L,
)

/** A paper trade opened on each Buy/Sell signal and resolved 5 minutes later. */
@Serializable
data class JournalEntry(
    val id: String,
    val symbol: String,
    val name: String,
    val type: AssetType,
    val signal: Signal,
    val confidence: Int,
    val entryPrice: Double,
    val entryTime: Long,
    val resolveAt: Long,
    val expectedMovePct: Double,
    val exitPrice: Double? = null,
    val exitTime: Long? = null,
) {
    val isOpen get() = exitPrice == null

    /** Return in percent, sign-adjusted so a correct Sell call is positive. */
    fun returnPct(currentPrice: Double?): Double? {
        val exit = exitPrice ?: currentPrice ?: return null
        if (entryPrice <= 0.0) return null
        return (exit / entryPrice - 1.0) * 100.0 * signal.direction
    }
}

@Serializable
data class Settings(
    val liveScanner: Boolean = false,
    val scanIntervalSec: Int = 60,
    val snapshotIntervalMin: Int = 5,
    val minPrice: Double = 2.0,
    val minDollarVolumeM: Double = 5.0,
    val maxStocks: Int = 30,
    val includeEtfs: Boolean = false,
    val includeCrypto: Boolean = true,
    val maxCrypto: Int = 10,
    val minConfidence: Int = 55,
    val notificationsEnabled: Boolean = true,
    val notifyThreshold: Int = 60,
    val accountSize: Double = 10_000.0,
    val riskPct: Double = 0.5,
)
