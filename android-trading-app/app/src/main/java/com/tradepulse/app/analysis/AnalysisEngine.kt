package com.tradepulse.app.analysis

import com.tradepulse.app.model.AnalysisResult
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.BacktestStats
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.IndicatorSnapshot
import com.tradepulse.app.model.NewsItem
import com.tradepulse.app.model.RiskPlan
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.StrategyResult
import com.tradepulse.app.model.Timeframe
import com.tradepulse.app.model.TradingStyle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign

enum class Regime(val label: String) {
    TRENDING_UP("Strong uptrend"),
    TRENDING_DOWN("Strong downtrend"),
    RANGING("Range-bound / choppy"),
    TRANSITIONAL("Transitional (weak trend)"),
}

class Aggregate(val score: Double, val agreement: Double, val bullish: Int, val bearish: Int)

/**
 * Combines many independent strategies across timeframes, adapts their weights to the
 * current market regime, calibrates confidence with a historical backtest and builds a
 * risk-managed trade plan.
 */
object AnalysisEngine {

    const val BUY_THRESHOLD = 0.15
    const val STRONG_THRESHOLD = 0.42

    fun regimeAt(s: Series, i: Int): Regime {
        val a = s.adx.adx[i]
        if (!valid(a)) return Regime.TRANSITIONAL
        return when {
            a >= 25 && s.adx.plusDi[i] > s.adx.minusDi[i] -> Regime.TRENDING_UP
            a >= 25 -> Regime.TRENDING_DOWN
            a < 20 -> Regime.RANGING
            else -> Regime.TRANSITIONAL
        }
    }

    /** Trend tools are trusted in trends; oscillators are trusted in ranges. */
    fun categoryWeight(c: Category, r: Regime): Double = when (r) {
        Regime.TRENDING_UP, Regime.TRENDING_DOWN -> when (c) {
            Category.TREND -> 1.4
            Category.MOMENTUM -> 1.2
            Category.BREAKOUT -> 1.3
            Category.MEAN_REVERSION -> 0.5
            Category.VOLUME -> 1.0
            Category.PATTERN -> 0.8
        }
        Regime.RANGING -> when (c) {
            Category.TREND -> 0.6
            Category.MOMENTUM -> 0.8
            Category.BREAKOUT -> 0.7
            Category.MEAN_REVERSION -> 1.5
            Category.VOLUME -> 1.0
            Category.PATTERN -> 1.1
        }
        Regime.TRANSITIONAL -> 1.0
    }

    fun evaluate(s: Series, i: Int, strategies: List<Strategy>, tf: Timeframe): List<StrategyResult> {
        val regime = regimeAt(s, i)
        return strategies.mapNotNull { st ->
            if (st.intradayOnly && !s.intraday) return@mapNotNull null
            val e = st.evaluate(s, i) ?: return@mapNotNull null
            if (!valid(e.score)) return@mapNotNull null
            StrategyResult(
                id = st.id,
                name = st.name,
                timeframe = tf,
                score = e.score.coerceIn(-1.0, 1.0),
                weight = st.baseWeight * categoryWeight(st.category, regime),
                explanation = e.explanation,
            )
        }
    }

    fun aggregate(results: List<StrategyResult>): Aggregate {
        val totalW = results.sumOf { it.weight }
        if (results.isEmpty() || totalW <= 0) return Aggregate(0.0, 0.0, 0, 0)
        val score = results.sumOf { it.weight * it.score } / totalW
        val active = results.filter { abs(it.score) >= 0.1 }
        val activeW = active.sumOf { it.weight }
        val agreeW = active.filter { sign(it.score) == sign(score) }.sumOf { it.weight }
        return Aggregate(
            score = score,
            agreement = if (activeW > 0) agreeW / activeW else 0.0,
            bullish = results.count { it.score >= 0.1 },
            bearish = results.count { it.score <= -0.1 },
        )
    }

    fun signalFor(score: Double): Signal = when {
        score >= STRONG_THRESHOLD -> Signal.STRONG_BUY
        score >= BUY_THRESHOLD -> Signal.BUY
        score <= -STRONG_THRESHOLD -> Signal.STRONG_SELL
        score <= -BUY_THRESHOLD -> Signal.SELL
        else -> Signal.HOLD
    }

    private fun relativeStrength(asset: Asset, s: Series, bench: List<Candle>?): StrategyResult? {
        if (bench == null || bench.size < 25 || s.n < 25) return null
        val a = (s.close[s.last] / s.close[s.last - 20] - 1) * 100
        val b = (bench.last().close / bench[bench.size - 21].close - 1) * 100
        if (!valid(a, b)) return null
        val diff = a - b
        val benchName = if (asset.type == AssetType.CRYPTO) "Bitcoin" else "the S&P 500 (SPY)"
        val verdict = when {
            diff > 2 -> "outperforming — market leaders tend to keep leading"
            diff < -2 -> "underperforming — laggards tend to keep lagging"
            else -> "moving in line with the market"
        }
        return StrategyResult(
            id = "relative_strength",
            name = "Relative strength vs market",
            timeframe = Timeframe.DAILY,
            score = (diff / 10.0).coerceIn(-1.0, 1.0) * 0.8,
            weight = 1.0,
            explanation = "${fmtPct(a)} over 20 days vs ${fmtPct(b)} for $benchName: $verdict.",
        )
    }

    fun analyze(
        asset: Asset,
        daily: List<Candle>,
        intraday: List<Candle>,
        news: List<NewsItem>,
        benchmarkDaily: List<Candle>?,
        settings: Settings,
        quotePrice: Double?,
        currency: String,
        nowMs: Long = System.currentTimeMillis(),
    ): AnalysisResult {
        require(daily.size >= 30) { "Not enough price history for ${asset.symbol}" }
        val notes = mutableListOf<String>()
        val d = Series(daily, intraday = false)
        val iSeries = if (intraday.size >= 60) Series(intraday, intraday = true) else null
        if (iSeries == null) notes += "Intraday data unavailable — analysis based on daily bars only."

        val dailyResults = evaluate(d, d.last, StrategyBook.daily, Timeframe.DAILY) +
            listOfNotNull(if (benchmarkDaily !== daily) relativeStrength(asset, d, benchmarkDaily) else null)
        val intraResults = iSeries?.let { evaluate(it, it.last, StrategyBook.intraday, Timeframe.INTRADAY) } ?: emptyList()

        val newsAgg = Sentiment.aggregate(news, nowMs)
        val newsResult = if (newsAgg.count > 0) {
            val mood = when {
                newsAgg.score > 0.25 -> "clearly positive"
                newsAgg.score > 0.08 -> "slightly positive"
                newsAgg.score < -0.25 -> "clearly negative"
                newsAgg.score < -0.08 -> "slightly negative"
                else -> "neutral"
            }
            StrategyResult(
                id = "news", name = "News sentiment", timeframe = Timeframe.NEWS,
                score = newsAgg.score, weight = 1.0,
                explanation = "${newsAgg.count} recent headlines: ${newsAgg.positive} positive, ${newsAgg.negative} negative. " +
                    "Overall tone is $mood (recent news weighted more).",
            )
        } else {
            notes += "No recent news found."
            null
        }

        val dAgg = aggregate(dailyResults)
        val iAgg = aggregate(intraResults)

        // Timeframe weights depend on trading style.
        var wIntra = if (settings.style == TradingStyle.DAY) 0.5 else 0.15
        var wDaily = if (settings.style == TradingStyle.DAY) 0.32 else 0.65
        var wNews = if (settings.style == TradingStyle.DAY) 0.18 else 0.2
        if (intraResults.isEmpty()) wIntra = 0.0
        if (newsResult == null) wNews = 0.0
        val wSum = wIntra + wDaily + wNews
        wIntra /= wSum; wDaily /= wSum; wNews /= wSum
        val score = (wIntra * iAgg.score + wDaily * dAgg.score + wNews * (newsResult?.score ?: 0.0)).coerceIn(-1.0, 1.0)
        val signal = signalFor(score)

        // Backtests (technical signals only).
        val backtests = mutableListOf<BacktestStats>()
        Backtester.run(d, horizon = 5, label = "Daily signals", horizonLabel = "5 trading days")?.let { backtests += it }
        iSeries?.let { Backtester.run(it, horizon = 12, label = "Intraday signals", horizonLabel = "1 hour (12 bars)") }?.let { backtests += it }
        val relevantBt = (if (settings.style == TradingStyle.DAY) backtests.lastOrNull() else backtests.firstOrNull())
        val btQuality = backtestQuality(relevantBt, signal)

        val allResults = intraResults + dailyResults + listOfNotNull(newsResult)
        val allAgg = aggregate(allResults)

        // Confidence: strength of the composite score, agreement between strategies,
        // historical hit rate of similar signals, timeframe alignment and data quality.
        val strength = min(1.0, abs(score) / 0.55)
        var conf: Double
        if (signal == Signal.HOLD) {
            conf = 0.35 + 0.3 * (1.0 - abs(score) / BUY_THRESHOLD)
        } else {
            conf = 0.48 * strength + 0.32 * allAgg.agreement + 0.2 * btQuality
            if (intraResults.isNotEmpty() && abs(iAgg.score) > 0.1 && abs(dAgg.score) > 0.1) {
                if (sign(iAgg.score) == sign(dAgg.score)) {
                    conf += 0.07
                    notes += "Intraday and daily timeframes agree."
                } else {
                    conf -= 0.1
                    notes += "Intraday and daily timeframes disagree — lower confidence."
                }
            }
        }
        val atrPct = if (valid(d.atr[d.last])) d.atr[d.last] / d.close[d.last] * 100 else Double.NaN
        if (valid(atrPct) && atrPct > 6) {
            conf *= 0.9
            notes += "Very high volatility (daily ATR ${fmt(atrPct, 1)}%) — wider stops needed."
        }
        var quality = 1.0
        if (iSeries == null && settings.style == TradingStyle.DAY) quality *= 0.85
        if (daily.size < 120) quality *= 0.85
        conf *= quality
        val confidence = round(conf * 100).toInt().coerceIn(5, 95)

        val price = quotePrice?.takeIf { valid(it) && it > 0 } ?: (iSeries?.close?.last() ?: d.close[d.last])
        val prevClose = if (d.n >= 2) d.close[d.n - 2] else price
        val changePct = if (prevClose > 0) (price / prevClose - 1) * 100 else 0.0

        val regime = regimeAt(d, d.last)
        val risk = buildRiskPlan(signal, price, d, iSeries, settings, asset)

        val bullish = allResults.filter { it.score >= 0.2 }.sortedByDescending { it.score * it.weight }
            .map { "${it.name}: ${it.explanation}" }
        val bearish = allResults.filter { it.score <= -0.2 }.sortedBy { it.score * it.weight }
            .map { "${it.name}: ${it.explanation}" }

        val summary = buildSummary(signal, score, allResults, regime, relevantBt)

        val chartIntra = iSeries?.let { s ->
            val take = if (asset.type == AssetType.CRYPTO) 288 else 78
            s.close.takeLast(take)
        } ?: emptyList()

        return AnalysisResult(
            asset = asset,
            price = price,
            changePct = changePct,
            currency = currency,
            signal = signal,
            confidence = confidence,
            score = score,
            summary = summary,
            regime = regime.label,
            bullishFactors = bullish,
            bearishFactors = bearish,
            strategies = allResults.sortedByDescending { abs(it.score) * it.weight },
            risk = risk,
            backtests = backtests,
            news = news.take(15),
            indicators = indicatorSnapshot(d, iSeries),
            chartDaily = d.close.takeLast(130),
            chartIntraday = chartIntra,
            dataNotes = notes,
            updatedAt = nowMs,
        )
    }

    private fun backtestQuality(bt: BacktestStats?, signal: Signal): Double {
        if (bt == null) return 0.5
        val (n, hit) = if (signal.isSell) bt.shortSignals to bt.shortHitRate else bt.longSignals to bt.longHitRate
        if (n < 8) return 0.5
        return ((hit - 0.4) / 0.3).coerceIn(0.0, 1.0)
    }

    private fun buildRiskPlan(signal: Signal, price: Double, d: Series, i: Series?, s: Settings, asset: Asset): RiskPlan? {
        if (signal == Signal.HOLD) return null
        val useIntra = s.style == TradingStyle.DAY && i != null && valid(i.atr[i.last]) && i.atr[i.last] > 0
        val atr = if (useIntra) i!!.atr[i.last] else d.atr[d.last]
        if (!valid(atr) || atr <= 0) return null
        val mult = if (useIntra) 2.5 else 2.0
        val riskPerUnit = atr * mult
        val dir = signal.direction
        val stop = price - dir * riskPerUnit
        val t1 = price + dir * riskPerUnit * 1.5
        val t2 = price + dir * riskPerUnit * 3.0
        val riskCash = s.accountSize * s.riskPct / 100.0
        var size = riskCash / riskPerUnit
        val maxAffordable = s.accountSize / price
        size = min(size, maxAffordable)
        if (asset.type == AssetType.STOCK) size = floor(size)
        val basis = if (useIntra) "Stop = ${fmt(mult, 1)}× 5-minute ATR (${formatPrice(atr)}). Targets at 1.5R and 3R."
        else "Stop = ${fmt(mult, 1)}× daily ATR (${formatPrice(atr)}). Targets at 1.5R and 3R."
        return RiskPlan(
            direction = dir,
            entry = price,
            stopLoss = stop,
            target1 = t1,
            target2 = t2,
            riskPerUnit = riskPerUnit,
            positionSize = size,
            positionValue = size * price,
            maxLoss = size * riskPerUnit,
            basis = basis,
        )
    }

    private fun buildSummary(signal: Signal, score: Double, all: List<StrategyResult>, regime: Regime, bt: BacktestStats?): String {
        val bulls = all.count { it.score >= 0.1 }
        val bears = all.count { it.score <= -0.1 }
        if (signal == Signal.HOLD) {
            return "No clear edge: $bulls bullish vs $bears bearish signals. Market is ${regime.label.lowercase()}. " +
                "Best action: wait for confirmation."
        }
        val agree = if (signal.isBuy) bulls else bears
        val dirWord = if (signal.isBuy) "bullish" else "bearish"
        val top = all.filter { sign(it.score) == sign(score) }.maxByOrNull { abs(it.score) * it.weight }
        val btText = bt?.let {
            val (n, hit) = if (signal.isBuy) it.longSignals to it.longHitRate else it.shortSignals to it.shortHitRate
            if (n >= 8) " Similar past signals were right ${fmt(hit * 100, 0)}% of the time." else ""
        } ?: ""
        return "$agree of ${bulls + bears} active signals are $dirWord. Market is ${regime.label.lowercase()}." +
            (top?.let { " Strongest factor: ${it.name.lowercase()}." } ?: "") + btText
    }

    private fun indicatorSnapshot(d: Series, i: Series?): List<IndicatorSnapshot> {
        val out = mutableListOf<IndicatorSnapshot>()
        val k = d.last
        if (valid(d.rsi[k])) out += IndicatorSnapshot("RSI (14, daily)", fmt(d.rsi[k], 1), "<30 oversold · >70 overbought")
        if (valid(d.macd.hist[k])) out += IndicatorSnapshot("MACD histogram", fmt(d.macd.hist[k], 3), if (d.macd.hist[k] > 0) "Bullish momentum" else "Bearish momentum")
        if (valid(d.adx.adx[k])) out += IndicatorSnapshot("ADX (14)", fmt(d.adx.adx[k], 1), "<20 no trend · >25 trending")
        if (valid(d.atr[k])) out += IndicatorSnapshot("ATR (daily)", "${fmt(d.atr[k] / d.close[k] * 100, 2)}%", "Average daily move")
        if (valid(d.stoch.k[k])) out += IndicatorSnapshot("Stochastic %K", fmt(d.stoch.k[k], 1), "<20 oversold · >80 overbought")
        if (valid(d.sma50[k])) out += IndicatorSnapshot("Price vs SMA 50", fmtPct((d.close[k] / d.sma50[k] - 1) * 100), "Distance from 50-day average")
        if (valid(d.sma200[k])) out += IndicatorSnapshot("Price vs SMA 200", fmtPct((d.close[k] / d.sma200[k] - 1) * 100), "Long-term trend")
        if (d.hasVolume && valid(d.volSma[k]) && d.volSma[k] > 0) out += IndicatorSnapshot("Volume vs 20d avg", "${fmt(d.volume[k] / d.volSma[k], 2)}×", "Today so far vs average")
        if (valid(d.donLow[k], d.donHigh[k])) out += IndicatorSnapshot("20-day range", "${formatPrice(d.donLow[k])} – ${formatPrice(d.donHigh[k])}", "Support – resistance")
        if (i != null) {
            val j = i.last
            if (valid(i.rsi[j])) out += IndicatorSnapshot("RSI (14, 5 min)", fmt(i.rsi[j], 1), "Intraday momentum")
            val vw = i.vwap
            if (vw != null && valid(vw[j]) && vw[j] > 0) out += IndicatorSnapshot("Price vs VWAP", fmtPct((i.close[j] / vw[j] - 1) * 100, 2), "Above = buyers in control")
        }
        return out
    }
}

/** Replays the technical strategy stack over history to measure how often its signals were right. */
object Backtester {
    fun run(s: Series, horizon: Int, label: String, horizonLabel: String, warmup: Int = 50): BacktestStats? {
        if (s.n < warmup + horizon + 20) return null
        val strategies = if (s.intraday) StrategyBook.intraday else StrategyBook.daily
        val tf = if (s.intraday) Timeframe.INTRADAY else Timeframe.DAILY
        var longN = 0; var longWin = 0; var longRet = 0.0
        var shortN = 0; var shortWin = 0; var shortRet = 0.0
        for (i in warmup until s.n - horizon) {
            val agg = AnalysisEngine.aggregate(AnalysisEngine.evaluate(s, i, strategies, tf))
            val fwd = s.close[i + horizon] / s.close[i] - 1
            if (!valid(fwd)) continue
            if (agg.score >= AnalysisEngine.BUY_THRESHOLD) {
                longN++; if (fwd > 0) longWin++; longRet += fwd
            } else if (agg.score <= -AnalysisEngine.BUY_THRESHOLD) {
                shortN++; if (fwd < 0) shortWin++; shortRet -= fwd
            }
        }
        return BacktestStats(
            label = label,
            horizonLabel = horizonLabel,
            longSignals = longN,
            longHitRate = if (longN > 0) longWin.toDouble() / longN else 0.0,
            longAvgReturnPct = if (longN > 0) longRet / longN * 100 else 0.0,
            shortSignals = shortN,
            shortHitRate = if (shortN > 0) shortWin.toDouble() / shortN else 0.0,
            shortAvgReturnPct = if (shortN > 0) shortRet / shortN * 100 else 0.0,
        )
    }
}
