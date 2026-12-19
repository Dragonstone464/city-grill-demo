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

/** One OHLCV bar. [time] is epoch seconds (UTC). */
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
    HOLD("Hold", 0),
    SELL("Sell", -1),
    STRONG_SELL("Strong Sell", -1);

    val isBuy get() = direction > 0
    val isSell get() = direction < 0
}

@Serializable
enum class Timeframe(val label: String) {
    INTRADAY("Intraday · 5 min"),
    DAILY("Daily"),
    NEWS("News"),
}

@Serializable
data class StrategyResult(
    val id: String,
    val name: String,
    val timeframe: Timeframe,
    /** -1 (very bearish) .. +1 (very bullish). */
    val score: Double,
    /** Effective weight after market-regime adjustment. */
    val weight: Double,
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
    val target1: Double,
    val target2: Double,
    val riskPerUnit: Double,
    val positionSize: Double,
    val positionValue: Double,
    val maxLoss: Double,
    val basis: String,
)

@Serializable
data class BacktestStats(
    val label: String,
    val horizonLabel: String,
    val longSignals: Int,
    val longHitRate: Double,
    val longAvgReturnPct: Double,
    val shortSignals: Int,
    val shortHitRate: Double,
    val shortAvgReturnPct: Double,
)

@Serializable
data class IndicatorSnapshot(val name: String, val value: String, val hint: String)

@Serializable
data class AnalysisResult(
    val asset: Asset,
    val price: Double,
    val changePct: Double,
    val currency: String,
    val signal: Signal,
    val confidence: Int,
    val score: Double,
    val summary: String,
    val regime: String,
    val bullishFactors: List<String>,
    val bearishFactors: List<String>,
    val strategies: List<StrategyResult>,
    val risk: RiskPlan?,
    val backtests: List<BacktestStats>,
    val news: List<NewsItem>,
    val indicators: List<IndicatorSnapshot>,
    val chartDaily: List<Double>,
    val chartIntraday: List<Double>,
    val dataNotes: List<String>,
    val updatedAt: Long,
)

@Serializable
data class Snapshot(
    val results: List<AnalysisResult> = emptyList(),
    val updatedAt: Long = 0L,
    val errors: Map<String, String> = emptyMap(),
)

/** A paper-trade record created whenever a Buy/Sell signal appears, closed when it flips. */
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
enum class TradingStyle(val label: String, val description: String) {
    DAY("Day trading", "Focus on 5-minute charts, VWAP and intraday momentum. Positions closed same day."),
    SWING("Swing trading", "Focus on daily trends over several days to weeks."),
}

@Serializable
data class Settings(
    val style: TradingStyle = TradingStyle.DAY,
    val accountSize: Double = 10_000.0,
    val riskPct: Double = 1.0,
    val refreshMinutes: Int = 30,
    val notificationsEnabled: Boolean = true,
    val notifyThreshold: Int = 65,
)
