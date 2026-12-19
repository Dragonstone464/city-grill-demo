package com.tradepulse.app.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Classic technical indicators. Every function returns an array aligned with the input,
 * holding NaN where not enough history exists yet.
 */
object Indicators {

    private fun nanArray(n: Int) = DoubleArray(n) { Double.NaN }

    fun sma(v: DoubleArray, p: Int): DoubleArray {
        val out = nanArray(v.size)
        if (p <= 0) return out
        var sum = 0.0
        var count = 0
        for (i in v.indices) {
            val x = v[i]
            if (x.isNaN()) {
                sum = 0.0; count = 0; continue
            }
            sum += x
            count++
            if (count > p) {
                sum -= v[i - p]
                count = p
            }
            if (count == p) out[i] = sum / p
        }
        return out
    }

    fun ema(v: DoubleArray, p: Int): DoubleArray {
        val out = nanArray(v.size)
        val start = v.indexOfFirst { !it.isNaN() }
        if (p <= 0 || start < 0 || v.size - start < p) return out
        var seed = 0.0
        for (i in start until start + p) seed += v[i]
        var prev = seed / p
        out[start + p - 1] = prev
        val k = 2.0 / (p + 1)
        for (i in start + p until v.size) {
            val x = v[i]
            if (!x.isNaN()) prev = x * k + prev * (1 - k)
            out[i] = prev
        }
        return out
    }

    /** Wilder's RSI. */
    fun rsi(c: DoubleArray, p: Int = 14): DoubleArray {
        val out = nanArray(c.size)
        if (c.size <= p) return out
        var gain = 0.0
        var loss = 0.0
        for (i in 1..p) {
            val d = c[i] - c[i - 1]
            if (d > 0) gain += d else loss -= d
        }
        gain /= p
        loss /= p
        out[p] = rsiOf(gain, loss)
        for (i in p + 1 until c.size) {
            val d = c[i] - c[i - 1]
            gain = (gain * (p - 1) + max(d, 0.0)) / p
            loss = (loss * (p - 1) + max(-d, 0.0)) / p
            out[i] = rsiOf(gain, loss)
        }
        return out
    }

    private fun rsiOf(g: Double, l: Double): Double =
        if (l == 0.0) (if (g == 0.0) 50.0 else 100.0) else 100.0 - 100.0 / (1.0 + g / l)

    class Macd(val line: DoubleArray, val signal: DoubleArray, val hist: DoubleArray)

    fun macd(c: DoubleArray, fast: Int = 12, slow: Int = 26, sig: Int = 9): Macd {
        val f = ema(c, fast)
        val s = ema(c, slow)
        val line = DoubleArray(c.size) { if (f[it].isNaN() || s[it].isNaN()) Double.NaN else f[it] - s[it] }
        val signal = ema(line, sig)
        val hist = DoubleArray(c.size) {
            if (line[it].isNaN() || signal[it].isNaN()) Double.NaN else line[it] - signal[it]
        }
        return Macd(line, signal, hist)
    }

    class Bands(val upper: DoubleArray, val middle: DoubleArray, val lower: DoubleArray)

    fun bollinger(c: DoubleArray, p: Int = 20, k: Double = 2.0): Bands {
        val mid = sma(c, p)
        val upper = nanArray(c.size)
        val lower = nanArray(c.size)
        for (i in p - 1 until c.size) {
            if (i < 0 || mid[i].isNaN()) continue
            var ss = 0.0
            for (j in i - p + 1..i) {
                val d = c[j] - mid[i]
                ss += d * d
            }
            val sd = sqrt(ss / p)
            upper[i] = mid[i] + k * sd
            lower[i] = mid[i] - k * sd
        }
        return Bands(upper, mid, lower)
    }

    fun trueRange(h: DoubleArray, l: DoubleArray, c: DoubleArray): DoubleArray =
        DoubleArray(c.size) { i ->
            if (i == 0) h[0] - l[0]
            else max(h[i] - l[i], max(abs(h[i] - c[i - 1]), abs(l[i] - c[i - 1])))
        }

    /** Wilder's Average True Range. */
    fun atr(h: DoubleArray, l: DoubleArray, c: DoubleArray, p: Int = 14): DoubleArray {
        val out = nanArray(c.size)
        if (c.size <= p) return out
        val tr = trueRange(h, l, c)
        var a = 0.0
        for (i in 1..p) a += tr[i]
        a /= p
        out[p] = a
        for (i in p + 1 until c.size) {
            a = (a * (p - 1) + tr[i]) / p
            out[i] = a
        }
        return out
    }

    class Stoch(val k: DoubleArray, val d: DoubleArray)

    fun stochastic(h: DoubleArray, l: DoubleArray, c: DoubleArray, p: Int = 14, smooth: Int = 3): Stoch {
        val k = nanArray(c.size)
        for (i in p - 1 until c.size) {
            if (i < 0) continue
            var hh = Double.NEGATIVE_INFINITY
            var ll = Double.POSITIVE_INFINITY
            for (j in i - p + 1..i) {
                hh = max(hh, h[j]); ll = min(ll, l[j])
            }
            k[i] = if (hh == ll) 50.0 else 100.0 * (c[i] - ll) / (hh - ll)
        }
        return Stoch(k, sma(k, smooth))
    }

    class Adx(val adx: DoubleArray, val plusDi: DoubleArray, val minusDi: DoubleArray)

    /** Wilder's Average Directional Index with +DI / -DI. */
    fun adx(h: DoubleArray, l: DoubleArray, c: DoubleArray, p: Int = 14): Adx {
        val n = c.size
        val adx = nanArray(n)
        val pdi = nanArray(n)
        val mdi = nanArray(n)
        if (n <= 2 * p) return Adx(adx, pdi, mdi)
        val tr = trueRange(h, l, c)
        val dx = nanArray(n)
        var sTr = 0.0
        var sP = 0.0
        var sM = 0.0
        for (i in 1 until n) {
            val up = h[i] - h[i - 1]
            val down = l[i - 1] - l[i]
            val pdm = if (up > down && up > 0) up else 0.0
            val mdm = if (down > up && down > 0) down else 0.0
            if (i <= p) {
                sTr += tr[i]; sP += pdm; sM += mdm
            } else {
                sTr = sTr - sTr / p + tr[i]
                sP = sP - sP / p + pdm
                sM = sM - sM / p + mdm
            }
            if (i >= p) {
                val pd = if (sTr == 0.0) 0.0 else 100.0 * sP / sTr
                val md = if (sTr == 0.0) 0.0 else 100.0 * sM / sTr
                pdi[i] = pd
                mdi[i] = md
                dx[i] = if (pd + md == 0.0) 0.0 else 100.0 * abs(pd - md) / (pd + md)
            }
        }
        var a = 0.0
        for (i in p until 2 * p) a += dx[i]
        a /= p
        adx[2 * p - 1] = a
        for (i in 2 * p until n) {
            a = (a * (p - 1) + dx[i]) / p
            adx[i] = a
        }
        return Adx(adx, pdi, mdi)
    }

    /** On-Balance Volume. */
    fun obv(c: DoubleArray, v: DoubleArray): DoubleArray {
        val out = DoubleArray(c.size)
        for (i in 1 until c.size) {
            out[i] = out[i - 1] + when {
                c[i] > c[i - 1] -> v[i]
                c[i] < c[i - 1] -> -v[i]
                else -> 0.0
            }
        }
        return out
    }

    /** Volume-weighted average price, reset at each UTC day. */
    fun vwap(times: LongArray, h: DoubleArray, l: DoubleArray, c: DoubleArray, v: DoubleArray): DoubleArray {
        val out = nanArray(c.size)
        var day = Long.MIN_VALUE
        var pv = 0.0
        var vol = 0.0
        for (i in c.indices) {
            val d = Math.floorDiv(times[i], 86_400L)
            if (d != day) {
                day = d; pv = 0.0; vol = 0.0
            }
            val tp = (h[i] + l[i] + c[i]) / 3.0
            pv += tp * v[i]
            vol += v[i]
            out[i] = if (vol > 0) pv / vol else tp
        }
        return out
    }

    /** Highest value of the previous [p] bars (excluding the current bar) — Donchian upper band. */
    fun highestPrev(h: DoubleArray, p: Int): DoubleArray {
        val out = nanArray(h.size)
        for (i in p until h.size) {
            var m = Double.NEGATIVE_INFINITY
            for (j in i - p until i) m = max(m, h[j])
            out[i] = m
        }
        return out
    }

    /** Lowest value of the previous [p] bars (excluding the current bar) — Donchian lower band. */
    fun lowestPrev(l: DoubleArray, p: Int): DoubleArray {
        val out = nanArray(l.size)
        for (i in p until l.size) {
            var m = Double.POSITIVE_INFINITY
            for (j in i - p until i) m = min(m, l[j])
            out[i] = m
        }
        return out
    }
}
