package com.tradepulse.app.analysis

import com.tradepulse.app.model.Candle
import java.util.Locale

/** A candle series with every indicator pre-computed once, so strategies can be evaluated at any bar. */
class Series(val candles: List<Candle>, val intraday: Boolean) {
    val n = candles.size
    val last = n - 1
    val time = LongArray(n) { candles[it].time }
    val open = DoubleArray(n) { candles[it].open }
    val high = DoubleArray(n) { candles[it].high }
    val low = DoubleArray(n) { candles[it].low }
    val close = DoubleArray(n) { candles[it].close }
    val volume = DoubleArray(n) { candles[it].volume }

    val ema9 = Indicators.ema(close, 9)
    val ema21 = Indicators.ema(close, 21)
    val sma20 = Indicators.sma(close, 20)
    val sma50 = Indicators.sma(close, 50)
    val sma200 = Indicators.sma(close, 200)
    val rsi = Indicators.rsi(close, 14)
    val macd = Indicators.macd(close)
    val bands = Indicators.bollinger(close, 20, 2.0)
    val bandWidth = DoubleArray(n) {
        val m = bands.middle[it]
        if (m.isNaN() || m == 0.0) Double.NaN else (bands.upper[it] - bands.lower[it]) / m
    }
    val atr = Indicators.atr(high, low, close, 14)
    val stoch = Indicators.stochastic(high, low, close, 14, 3)
    val adx = Indicators.adx(high, low, close, 14)
    val obv = Indicators.obv(close, volume)
    val obvEma = Indicators.ema(obv, 20)
    val volSma = Indicators.sma(volume, 20)
    val donHigh = Indicators.highestPrev(high, 20)
    val donLow = Indicators.lowestPrev(low, 20)
    val vwap: DoubleArray? = if (intraday) Indicators.vwap(time, high, low, close, volume) else null

    val hasVolume: Boolean = volume.any { it > 0.0 }
}

internal fun valid(vararg xs: Double) = xs.none { it.isNaN() || it.isInfinite() }

internal fun fmt(x: Double, decimals: Int = 2): String = String.format(Locale.US, "%.${decimals}f", x)

internal fun fmtPct(x: Double, decimals: Int = 1): String =
    (if (x >= 0) "+" else "") + String.format(Locale.US, "%.${decimals}f", x) + "%"

fun formatPrice(p: Double): String = when {
    p.isNaN() -> "—"
    p >= 1000 -> String.format(Locale.US, "%,.2f", p)
    p >= 10 -> String.format(Locale.US, "%.2f", p)
    p >= 1 -> String.format(Locale.US, "%.3f", p)
    p >= 0.01 -> String.format(Locale.US, "%.4f", p)
    else -> String.format(Locale.US, "%.8f", p)
}
