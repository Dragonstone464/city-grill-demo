package com.tradepulse.app.analysis

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

enum class Category { TREND, MOMENTUM, MEAN_REVERSION, BREAKOUT, VOLUME, PATTERN }

class Eval(val score: Double, val explanation: String)

/** A trading strategy that scores one bar of a series from -1 (sell) to +1 (buy). */
interface Strategy {
    val id: String
    val name: String
    val category: Category
    val baseWeight: Double
    val intradayOnly: Boolean get() = false

    /** Returns null when the strategy has nothing to say (not enough data / no pattern). */
    fun evaluate(s: Series, i: Int): Eval?
}

private fun Series.unit() = if (intraday) "bars" else "days"

private fun Series.ago(k: Int): String = when (k) {
    0 -> "on the latest ${if (intraday) "bar" else "day"}"
    1 -> "1 ${if (intraday) "bar" else "day"} ago"
    else -> "$k ${unit()} ago"
}

/** EMA 9/21 crossover + 50/200 moving-average structure. */
object TrendStrategy : Strategy {
    override val id = "trend"
    override val name = "Trend following (moving averages)"
    override val category = Category.TREND
    override val baseWeight = 1.3

    override fun evaluate(s: Series, i: Int): Eval? {
        if (i < 3 || !valid(s.ema9[i], s.ema21[i], s.ema9[i - 3], s.ema21[i - 3])) return null
        var score = 0.0
        val parts = mutableListOf<String>()
        if (s.ema9[i] > s.ema21[i]) {
            score += 0.35; parts += "EMA 9 is above EMA 21 (short-term uptrend)"
        } else {
            score -= 0.35; parts += "EMA 9 is below EMA 21 (short-term downtrend)"
        }
        for (k in 1..3) {
            val before = s.ema9[i - k] - s.ema21[i - k]
            val after = s.ema9[i - k + 1] - s.ema21[i - k + 1]
            if (before <= 0 && after > 0) {
                score += 0.25; parts += "fresh bullish crossover ${s.ago(k - 1)}"; break
            }
            if (before >= 0 && after < 0) {
                score -= 0.25; parts += "fresh bearish crossover ${s.ago(k - 1)}"; break
            }
        }
        if (valid(s.sma50[i])) {
            if (s.close[i] > s.sma50[i]) {
                score += 0.25; parts += "price is above the 50-period average"
            } else {
                score -= 0.25; parts += "price is below the 50-period average"
            }
        }
        if (valid(s.sma50[i], s.sma200[i])) {
            if (s.sma50[i] > s.sma200[i]) {
                score += 0.2
                parts += if (s.intraday) "50 > 200-period average" else "50-day above 200-day average (\"golden cross\" regime)"
            } else {
                score -= 0.2
                parts += if (s.intraday) "50 < 200-period average" else "50-day below 200-day average (\"death cross\" regime)"
            }
        }
        return Eval(score.coerceIn(-1.0, 1.0), parts.joinToString("; ").replaceFirstChar { it.uppercase() } + ".")
    }
}

/** MACD histogram direction, crossovers and zero-line position. */
object MacdStrategy : Strategy {
    override val id = "macd"
    override val name = "MACD momentum"
    override val category = Category.MOMENTUM
    override val baseWeight = 1.2

    override fun evaluate(s: Series, i: Int): Eval? {
        val h = s.macd.hist
        if (i < 4 || !valid(h[i], h[i - 1], h[i - 3], s.macd.line[i])) return null
        var score = 0.4 * sign(h[i])
        val parts = mutableListOf<String>()
        parts += if (h[i] > 0) "MACD is above its signal line" else "MACD is below its signal line"
        if (h[i] > h[i - 1]) {
            score += 0.2; parts += "histogram rising (momentum improving)"
        } else {
            score -= 0.2; parts += "histogram falling (momentum fading)"
        }
        for (k in 1..3) {
            if (h[i - k] <= 0 && h[i - k + 1] > 0) {
                score += 0.3; parts += "bullish signal-line cross ${s.ago(k - 1)}"; break
            }
            if (h[i - k] >= 0 && h[i - k + 1] < 0) {
                score -= 0.3; parts += "bearish signal-line cross ${s.ago(k - 1)}"; break
            }
        }
        if (s.macd.line[i] > 0) {
            score += 0.1; parts += "MACD above zero"
        } else {
            score -= 0.1; parts += "MACD below zero"
        }
        return Eval(score.coerceIn(-1.0, 1.0), parts.joinToString("; ").replaceFirstChar { it.uppercase() } + ".")
    }
}

/** RSI overbought / oversold mean reversion. */
object RsiStrategy : Strategy {
    override val id = "rsi"
    override val name = "RSI mean reversion"
    override val category = Category.MEAN_REVERSION
    override val baseWeight = 1.0

    override fun evaluate(s: Series, i: Int): Eval? {
        if (i < 1 || !valid(s.rsi[i], s.rsi[i - 1])) return null
        val r = s.rsi[i]
        val prev = s.rsi[i - 1]
        val v = fmt(r, 0)
        return when {
            prev < 30 && r >= 30 -> Eval(0.8, "RSI just climbed back above 30 (now $v) — a classic oversold buy trigger.")
            prev > 70 && r <= 70 -> Eval(-0.8, "RSI just dropped back below 70 (now $v) — a classic overbought sell trigger.")
            r < 20 -> Eval(0.9, "RSI is $v: deeply oversold. Sellers may be exhausted; bounces are likely.")
            r < 30 -> Eval(0.6, "RSI is $v: oversold territory, often followed by a rebound.")
            r < 40 -> Eval(0.2, "RSI is $v: weak but approaching oversold.")
            r > 80 -> Eval(-0.9, "RSI is $v: extremely overbought. Pullback risk is high.")
            r > 70 -> Eval(-0.6, "RSI is $v: overbought territory, gains may stall.")
            r > 60 -> Eval(-0.2, "RSI is $v: strong but getting stretched.")
            else -> Eval(0.0, "RSI is $v: neutral zone, no mean-reversion edge.")
        }
    }
}

/** Bollinger Band position and squeeze detection. */
object BollingerStrategy : Strategy {
    override val id = "bollinger"
    override val name = "Bollinger Bands"
    override val category = Category.MEAN_REVERSION
    override val baseWeight = 0.9

    override fun evaluate(s: Series, i: Int): Eval? {
        val up = s.bands.upper[i]
        val lo = s.bands.lower[i]
        if (!valid(up, lo) || up == lo) return null
        val pb = (s.close[i] - lo) / (up - lo)
        var (score, text) = when {
            pb < 0 -> 0.7 to "Price closed below the lower Bollinger Band — statistically stretched to the downside."
            pb < 0.1 -> 0.4 to "Price is hugging the lower band — near the bottom of its normal range."
            pb > 1 -> -0.7 to "Price closed above the upper Bollinger Band — statistically stretched to the upside."
            pb > 0.9 -> -0.4 to "Price is hugging the upper band — near the top of its normal range."
            else -> (0.5 - pb) * 0.4 to "Price sits at ${fmt(pb * 100, 0)}% of the band range."
        }
        val start = maxOf(0, i - 120)
        var minWidth = Double.POSITIVE_INFINITY
        for (j in start until i) if (valid(s.bandWidth[j])) minWidth = min(minWidth, s.bandWidth[j])
        if (valid(s.bandWidth[i]) && minWidth.isFinite() && s.bandWidth[i] <= minWidth * 1.1) {
            text += " Bands are squeezed to a multi-period low — a large move is likely soon."
            score *= 0.6 // direction of a squeeze breakout is unknown
        }
        return Eval(score, text)
    }
}

/** Stochastic oscillator crossovers in extreme zones. */
object StochasticStrategy : Strategy {
    override val id = "stochastic"
    override val name = "Stochastic oscillator"
    override val category = Category.MEAN_REVERSION
    override val baseWeight = 0.8

    override fun evaluate(s: Series, i: Int): Eval? {
        if (i < 1) return null
        val k = s.stoch.k[i]
        val d = s.stoch.d[i]
        val kp = s.stoch.k[i - 1]
        val dp = s.stoch.d[i - 1]
        if (!valid(k, d, kp, dp)) return null
        val kv = fmt(k, 0)
        return when {
            k < 25 && kp <= dp && k > d -> Eval(0.8, "%K ($kv) crossed above %D in the oversold zone — bullish reversal signal.")
            k > 75 && kp >= dp && k < d -> Eval(-0.8, "%K ($kv) crossed below %D in the overbought zone — bearish reversal signal.")
            k < 20 -> Eval(0.4, "%K is $kv: oversold, waiting for an upward cross.")
            k > 80 -> Eval(-0.4, "%K is $kv: overbought, waiting for a downward cross.")
            k > d -> Eval(0.15, "%K ($kv) above %D: mild upward momentum.")
            else -> Eval(-0.15, "%K ($kv) below %D: mild downward momentum.")
        }
    }
}

/** Donchian 20-bar channel breakout with volume confirmation. */
object BreakoutStrategy : Strategy {
    override val id = "breakout"
    override val name = "Breakout (20-bar channel)"
    override val category = Category.BREAKOUT
    override val baseWeight = 1.2

    override fun evaluate(s: Series, i: Int): Eval? {
        val hi = s.donHigh[i]
        val lo = s.donLow[i]
        if (!valid(hi, lo)) return null
        val c = s.close[i]
        val volRatio = if (s.hasVolume && valid(s.volSma[i]) && s.volSma[i] > 0) s.volume[i] / s.volSma[i] else 1.0
        val volText = if (s.hasVolume) " Volume is ${fmt(volRatio, 1)}× average" else ""
        return when {
            c > hi && volRatio >= 1.5 -> Eval(0.9, "Broke above the 20-${s.unit()} high (${formatPrice(hi)}) on strong volume.$volText — confirmed breakout.")
            c > hi && volRatio < 1.0 -> Eval(0.35, "Broke above the 20-${s.unit()} high (${formatPrice(hi)}) but on weak volume.$volText — watch for a false breakout.")
            c > hi -> Eval(0.6, "Broke above the 20-${s.unit()} high (${formatPrice(hi)}).$volText.")
            c < lo && volRatio >= 1.5 -> Eval(-0.9, "Broke below the 20-${s.unit()} low (${formatPrice(lo)}) on strong volume.$volText — confirmed breakdown.")
            c < lo && volRatio < 1.0 -> Eval(-0.35, "Broke below the 20-${s.unit()} low (${formatPrice(lo)}) on weak volume.$volText.")
            c < lo -> Eval(-0.6, "Broke below the 20-${s.unit()} low (${formatPrice(lo)}).$volText.")
            else -> {
                val pos = if (hi > lo) (c - lo) / (hi - lo) else 0.5
                Eval((pos - 0.5) * 0.3, "Trading inside its 20-${s.unit()} range (${formatPrice(lo)} – ${formatPrice(hi)}), at ${fmt(pos * 100, 0)}% of the range. No breakout yet.")
            }
        }
    }
}

/** On-Balance Volume trend, volume spikes and price/volume divergence. */
object VolumeStrategy : Strategy {
    override val id = "volume"
    override val name = "Volume & accumulation (OBV)"
    override val category = Category.VOLUME
    override val baseWeight = 0.8

    override fun evaluate(s: Series, i: Int): Eval? {
        if (!s.hasVolume || i < 10 || !valid(s.obvEma[i], s.volSma[i]) || s.volSma[i] <= 0) return null
        var score: Double
        val parts = mutableListOf<String>()
        if (s.obv[i] > s.obvEma[i]) {
            score = 0.4; parts += "On-Balance Volume is above its average (buyers are accumulating)"
        } else {
            score = -0.4; parts += "On-Balance Volume is below its average (sellers are distributing)"
        }
        val ratio = s.volume[i] / s.volSma[i]
        if (ratio > 2.0) {
            if (s.close[i] > s.open[i]) {
                score += 0.4; parts += "volume spike (${fmt(ratio, 1)}× average) on an up-bar"
            } else if (s.close[i] < s.open[i]) {
                score -= 0.4; parts += "volume spike (${fmt(ratio, 1)}× average) on a down-bar"
            }
        }
        val priceChg = s.close[i] - s.close[i - 10]
        val obvChg = s.obv[i] - s.obv[i - 10]
        if (priceChg > 0 && obvChg < 0) {
            score -= 0.3; parts += "bearish divergence: price rose while volume flowed out"
        } else if (priceChg < 0 && obvChg > 0) {
            score += 0.3; parts += "bullish divergence: price fell while volume flowed in"
        }
        return Eval(score.coerceIn(-1.0, 1.0), parts.joinToString("; ").replaceFirstChar { it.uppercase() } + ".")
    }
}

/** ADX trend strength with directional indicators. */
object AdxStrategy : Strategy {
    override val id = "adx"
    override val name = "Trend strength (ADX / DMI)"
    override val category = Category.TREND
    override val baseWeight = 1.0

    override fun evaluate(s: Series, i: Int): Eval? {
        val a = s.adx.adx[i]
        val p = s.adx.plusDi[i]
        val m = s.adx.minusDi[i]
        if (!valid(a, p, m)) return null
        if (a < 20) return Eval(0.0, "ADX is ${fmt(a, 0)}: no meaningful trend — trend-following signals are unreliable here.")
        val dir = if (p > m) 1.0 else -1.0
        val strength = min(1.0, (a - 20) / 25)
        val word = if (a >= 40) "very strong" else if (a >= 25) "strong" else "developing"
        val side = if (dir > 0) "up" else "down"
        return Eval(dir * (0.3 + 0.6 * strength), "ADX is ${fmt(a, 0)} ($word trend) and +DI ${fmt(p, 0)} vs -DI ${fmt(m, 0)} points $side.")
    }
}

/** Intraday VWAP: the benchmark price institutions use. */
object VwapStrategy : Strategy {
    override val id = "vwap"
    override val name = "VWAP (intraday)"
    override val category = Category.TREND
    override val baseWeight = 1.3
    override val intradayOnly = true

    override fun evaluate(s: Series, i: Int): Eval? {
        val vw = s.vwap ?: return null
        if (!s.hasVolume || i < 6 || !valid(vw[i], vw[i - 6], s.atr[i]) || s.atr[i] <= 0) return null
        val c = s.close[i]
        val dist = (c - vw[i]) / s.atr[i]
        var score = if (c > vw[i]) 0.4 else -0.4
        val parts = mutableListOf(
            if (c > vw[i]) "Price is above VWAP (${formatPrice(vw[i])}) — buyers control the session"
            else "Price is below VWAP (${formatPrice(vw[i])}) — sellers control the session"
        )
        if (vw[i] > vw[i - 6]) {
            score += 0.2; parts += "VWAP is rising"
        } else if (vw[i] < vw[i - 6]) {
            score -= 0.2; parts += "VWAP is falling"
        }
        for (k in 1..3) {
            if (s.close[i - k] < vw[i - k] && s.close[i - k + 1] > vw[i - k + 1]) {
                score += 0.3; parts += "just reclaimed VWAP (bullish)"; break
            }
            if (s.close[i - k] > vw[i - k] && s.close[i - k + 1] < vw[i - k + 1]) {
                score -= 0.3; parts += "just lost VWAP (bearish)"; break
            }
        }
        if (abs(dist) > 3) {
            score -= 0.3 * sign(dist)
            parts += "price is stretched ${fmt(abs(dist), 1)} ATR from VWAP — snap-back risk"
        }
        return Eval(score.coerceIn(-1.0, 1.0), parts.joinToString("; ") + ".")
    }
}

/** Candlestick reversal patterns. */
object CandlestickStrategy : Strategy {
    override val id = "candles"
    override val name = "Candlestick patterns"
    override val category = Category.PATTERN
    override val baseWeight = 0.6

    override fun evaluate(s: Series, i: Int): Eval? {
        if (i < 1) return null
        val o = s.open[i]; val c = s.close[i]; val h = s.high[i]; val l = s.low[i]
        val po = s.open[i - 1]; val pc = s.close[i - 1]
        val body = abs(c - o)
        val range = h - l
        if (range <= 0) return null
        val upperWick = h - maxOf(o, c)
        val lowerWick = minOf(o, c) - l
        val trendUp = valid(s.sma20[i]) && c > s.sma20[i]
        val trendDown = valid(s.sma20[i]) && c < s.sma20[i]
        return when {
            pc < po && c > o && o <= pc && c >= po && body > abs(pc - po) ->
                Eval(0.6, "Bullish engulfing: the last candle fully swallowed the previous red candle — buyers took over.")
            pc > po && c < o && o >= pc && c <= po && body > abs(pc - po) ->
                Eval(-0.6, "Bearish engulfing: the last candle fully swallowed the previous green candle — sellers took over.")
            trendDown && lowerWick >= 2 * body && upperWick <= body && body / range < 0.35 ->
                Eval(0.5, "Hammer after a decline: sellers pushed price down but buyers drove it back up.")
            trendUp && upperWick >= 2 * body && lowerWick <= body && body / range < 0.35 ->
                Eval(-0.5, "Shooting star after a rally: buyers pushed up but sellers slammed it back down.")
            else -> null
        }
    }
}

object StrategyBook {
    val daily: List<Strategy> = listOf(
        TrendStrategy, MacdStrategy, RsiStrategy, BollingerStrategy, StochasticStrategy,
        BreakoutStrategy, VolumeStrategy, AdxStrategy, CandlestickStrategy,
    )
    val intraday: List<Strategy> = daily + VwapStrategy
}
