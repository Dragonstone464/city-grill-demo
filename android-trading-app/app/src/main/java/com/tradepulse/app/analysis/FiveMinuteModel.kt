package com.tradepulse.app.analysis

import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.BucketStat
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.Contribution
import com.tradepulse.app.model.ModelStats
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val HORIZON = 5 // minutes

internal fun fmt(x: Double, decimals: Int = 2): String = String.format(Locale.US, "%.${decimals}f", x)
internal fun fmtPct(x: Double, decimals: Int = 2): String =
    (if (x >= 0) "+" else "") + String.format(Locale.US, "%.${decimals}f", x) + "%"

fun formatPrice(p: Double): String = when {
    p.isNaN() -> "—"
    p >= 1000 -> String.format(Locale.US, "%,.2f", p)
    p >= 10 -> String.format(Locale.US, "%.2f", p)
    p >= 1 -> String.format(Locale.US, "%.3f", p)
    p >= 0.01 -> String.format(Locale.US, "%.4f", p)
    else -> String.format(Locale.US, "%.8f", p)
}

private fun clamp(x: Double, lim: Double) = if (x.isNaN() || x.isInfinite()) 0.0 else x.coerceIn(-lim, lim)
private fun ok(vararg xs: Double) = xs.none { it.isNaN() || it.isInfinite() }

/** 1-minute bars with all indicators pre-computed, split into trading sessions. */
class MinuteSeries(val bars: List<Candle>, val crypto: Boolean) {
    val n = bars.size
    val t = LongArray(n) { bars[it].time }
    val o = DoubleArray(n) { bars[it].open }
    val h = DoubleArray(n) { bars[it].high }
    val l = DoubleArray(n) { bars[it].low }
    val c = DoubleArray(n) { bars[it].close }
    val v = DoubleArray(n) { bars[it].volume }

    /** Index of the first bar of the session that contains bar i. */
    val sessionStart = IntArray(n)
    /** Close of the previous session (stocks) / 24 h earlier (crypto). */
    val prevClose = DoubleArray(n) { Double.NaN }

    init {
        var start = 0
        var prevSessClose = Double.NaN
        for (i in 0 until n) {
            val newSession = i > 0 && if (crypto) {
                Math.floorDiv(t[i], 86_400L) != Math.floorDiv(t[i - 1], 86_400L)
            } else t[i] - t[i - 1] > 30 * 60
            if (newSession) {
                prevSessClose = c[i - 1]; start = i
            }
            sessionStart[i] = start
            prevClose[i] = prevSessClose
        }
    }

    val atr = Indicators.atr(h, l, c, 14)
    val rsi7 = Indicators.rsi(c, 7)
    val ema9 = Indicators.ema(c, 9)
    val ema21 = Indicators.ema(c, 21)
    val macd = Indicators.macd(c, 6, 13, 5)
    val bands = Indicators.bollinger(c, 20, 2.0)
    val volSma = Indicators.sma(v, 20)
    val hh30 = Indicators.highestPrev(h, 30)
    val ll30 = Indicators.lowestPrev(l, 30)
    val hasVolume = v.any { it > 0 }

    val vwap = DoubleArray(n).also { out ->
        var pv = 0.0; var vol = 0.0
        for (i in 0 until n) {
            if (i == sessionStart[i]) { pv = 0.0; vol = 0.0 }
            val tp = (h[i] + l[i] + c[i]) / 3
            pv += tp * v[i]; vol += v[i]
            out[i] = if (vol > 0) pv / vol else tp
        }
    }
    val sessHigh = DoubleArray(n).also { out ->
        for (i in 0 until n) out[i] = if (i == sessionStart[i]) h[i] else max(out[i - 1], h[i])
    }
    val sessLow = DoubleArray(n).also { out ->
        for (i in 0 until n) out[i] = if (i == sessionStart[i]) l[i] else min(out[i - 1], l[i])
    }
    private val index = HashMap<Long, Int>(n * 2).also { m -> for (i in 0 until n) m[t[i]] = i }
    fun indexAt(time: Long): Int? = index[time]

    /** Index k bars back from i, but not before the start of i's session (avoids overnight gaps). */
    fun back(i: Int, k: Int): Int = max(i - k, sessionStart[i])

    /** Bar i+HORIZON exists, is in the same session and there is no data gap. */
    fun hasForward(i: Int): Boolean {
        val j = i + HORIZON
        return j < n && sessionStart[j] == sessionStart[i] && t[j] - t[i] <= (HORIZON + 3) * 60L
    }

    /** Mean absolute 5-minute log return (in %) over the last [lookback] bars. */
    fun typicalMovePct(lookback: Int = 390): Double {
        var s = 0.0; var k = 0
        for (i in max(0, n - lookback - HORIZON) until n - HORIZON) {
            if (!hasForward(i)) continue
            s += abs(ln(c[i + HORIZON] / c[i])); k++
        }
        return if (k > 0) s / k * 100 else Double.NaN
    }
}

/** The model inputs. Every feature is scale-free so one model can be shared by all stocks. */
object Features {
    class Def(val id: String, val label: String)

    val defs = listOf(
        Def("ret1", "Last 1-minute move"),
        Def("ret5", "5-minute momentum"),
        Def("ret15", "15-minute momentum"),
        Def("vwap", "Distance from VWAP"),
        Def("rsi7", "RSI (7) on 1-min"),
        Def("ema", "EMA 9 vs EMA 21"),
        Def("macd", "MACD (6,13,5) histogram"),
        Def("volSurge", "Volume surge"),
        Def("pressure", "Buying / selling pressure"),
        Def("rangePos", "Position in today's range"),
        Def("breakout", "30-minute breakout"),
        Def("boll", "Bollinger position"),
        Def("market", "Market direction (5 min)"),
        Def("relStr", "Strength vs market"),
        Def("dayMove", "Move vs previous close"),
        Def("open", "Opening 30 minutes"),
        Def("close", "Final 30 minutes"),
        Def("vola", "Volatility"),
        Def("momVol", "Momentum × volume"),
    )
    val size = defs.size

    /** Raw (unstandardised) features at bar i, or null if not enough history. */
    fun at(s: MinuteSeries, i: Int, mkt: MinuteSeries?): DoubleArray? {
        if (i < 30) return null
        val c = s.c[i]
        val atr = s.atr[i]
        if (!ok(atr, s.rsi7[i], s.ema9[i], s.ema21[i], s.macd.hist[i], s.bands.upper[i]) || atr <= 0 || c <= 0) return null
        val atrPct = atr / c
        val sq5 = sqrt(5.0); val sq15 = sqrt(15.0)
        val r1 = ln(c / s.c[s.back(i, 1)]); val r5 = ln(c / s.c[s.back(i, 5)]); val r15 = ln(c / s.c[s.back(i, 15)])

        val volPrev = s.volSma[i - 1]
        val volSurge = if (s.hasVolume && ok(volPrev)) ln((s.v[i] + 1) / (volPrev + 1)) else 0.0

        var pw = 0.0; var vw = 0.0
        for (k in 0 until 5) {
            val j = i - k
            val rng = s.h[j] - s.l[j]
            val clv = if (rng > 0) ((s.c[j] - s.l[j]) - (s.h[j] - s.c[j])) / rng else 0.0
            val w = if (s.hasVolume) s.v[j] else 1.0
            pw += clv * w; vw += w
        }
        val pressure = if (vw > 0) pw / vw else 0.0

        val sr = s.sessHigh[i] - s.sessLow[i]
        val rangePos = if (sr > 0) (c - s.sessLow[i]) / sr - 0.5 else 0.0
        val breakout = when {
            ok(s.hh30[i]) && c > s.hh30[i] -> 1.0
            ok(s.ll30[i]) && c < s.ll30[i] -> -1.0
            else -> 0.0
        }
        val sd = (s.bands.upper[i] - s.bands.middle[i]) / 2
        val boll = if (sd > 0) (c - s.bands.middle[i]) / (2 * sd) else 0.0

        var mkt5 = 0.0
        if (mkt != null && mkt !== s) {
            val j = mkt.indexAt(s.t[i])
            if (j != null && j >= 5) mkt5 = ln(mkt.c[j] / mkt.c[j - 5]) * 100
        }
        val relStr = (r5 * 100 - mkt5) / (atrPct * 100 * sq5)
        val dayMove = if (ok(s.prevClose[i])) (c / s.prevClose[i] - 1) * 100 / 5 else 0.0
        val minutes = (s.t[i] - s.t[s.sessionStart[i]]) / 60
        val openPhase = if (!s.crypto && minutes < 30) 1.0 else 0.0
        val closePhase = if (!s.crypto && minutes >= 360) 1.0 else 0.0
        val vola = ln(atrPct * 100 / 0.1)
        val r5n = r5 / (atrPct * sq5)

        return doubleArrayOf(
            clamp(r1 / atrPct, 5.0),
            clamp(r5n, 5.0),
            clamp(r15 / (atrPct * sq15), 5.0),
            clamp((c - s.vwap[i]) / atr, 8.0),
            clamp((s.rsi7[i] - 50) / 50, 1.0),
            clamp((s.ema9[i] - s.ema21[i]) / atr, 5.0),
            clamp(s.macd.hist[i] / atr, 5.0),
            clamp(volSurge, 4.0),
            clamp(pressure, 1.0),
            clamp(rangePos, 0.5),
            breakout,
            clamp(boll, 3.0),
            clamp(mkt5 / 0.1, 5.0),
            clamp(relStr, 5.0),
            clamp(dayMove, 4.0),
            openPhase,
            closePhase,
            clamp(vola, 4.0),
            clamp(r5n * max(volSurge, 0.0), 6.0),
        )
    }

    /** Plain-language description of one feature's current value. */
    fun describe(idx: Int, x: DoubleArray, s: MinuteSeries, i: Int, marketName: String): Pair<String, String> {
        val c = s.c[i]
        val atrPct = s.atr[i] / c * 100
        return when (defs[idx].id) {
            "ret1" -> fmtPct((c / s.c[s.back(i, 1)] - 1) * 100) to "The last 1-minute candle moved ${fmtPct((c / s.c[s.back(i, 1)] - 1) * 100)}."
            "ret5" -> fmtPct((c / s.c[s.back(i, 5)] - 1) * 100) to "Price moved ${fmtPct((c / s.c[s.back(i, 5)] - 1) * 100)} over the last 5 minutes."
            "ret15" -> fmtPct((c / s.c[s.back(i, 15)] - 1) * 100) to "Price moved ${fmtPct((c / s.c[s.back(i, 15)] - 1) * 100)} over the last 15 minutes."
            "vwap" -> "${fmt(x[idx], 1)} ATR" to "Price is ${fmt(abs(x[idx]), 1)} ATR ${if (x[idx] >= 0) "above" else "below"} VWAP (${formatPrice(s.vwap[i])}) — " +
                (if (x[idx] >= 0) "buyers" else "sellers") + " control today's session" +
                (if (abs(x[idx]) > 3) ", but the move is stretched." else ".")
            "rsi7" -> fmt(s.rsi7[i], 0) to "RSI(7) on the 1-minute chart is ${fmt(s.rsi7[i], 0)}" +
                when { s.rsi7[i] > 80 -> " — overbought."; s.rsi7[i] < 20 -> " — oversold."; else -> "." }
            "ema" -> (if (x[idx] >= 0) "above" else "below") to "EMA 9 is ${if (x[idx] >= 0) "above" else "below"} EMA 21 on the 1-minute chart (short-term ${if (x[idx] >= 0) "uptrend" else "downtrend"})."
            "macd" -> fmt(x[idx], 2) to "1-minute MACD histogram is ${if (x[idx] >= 0) "positive" else "negative"}" +
                (if (i > 0 && ok(s.macd.hist[i - 1])) ", ${if (s.macd.hist[i] > s.macd.hist[i - 1]) "rising" else "falling"}." else ".")
            "volSurge" -> "${fmt(exp(x[idx]), 1)}×" to "Last minute's volume is ${fmt(exp(x[idx]), 1)}× the 20-minute average."
            "pressure" -> fmt(x[idx], 2) to "Recent candles closed near their ${if (x[idx] >= 0) "highs" else "lows"} on volume — ${if (x[idx] >= 0) "buying" else "selling"} pressure."
            "rangePos" -> "${fmt((x[idx] + 0.5) * 100, 0)}%" to "Trading at ${fmt((x[idx] + 0.5) * 100, 0)}% of today's range (${formatPrice(s.sessLow[i])} – ${formatPrice(s.sessHigh[i])})."
            "breakout" -> when {
                x[idx] > 0 -> "new high" to "Just broke above its 30-minute high (${formatPrice(s.hh30[i])})."
                x[idx] < 0 -> "new low" to "Just broke below its 30-minute low (${formatPrice(s.ll30[i])})."
                else -> "inside" to "Trading inside its 30-minute range."
            }
            "boll" -> "${fmt(x[idx] * 2, 1)} σ" to "Price is ${fmt(abs(x[idx] * 2), 1)} standard deviations ${if (x[idx] >= 0) "above" else "below"} its 20-minute mean."
            "market" -> fmtPct(x[idx] * 0.1) to "$marketName moved ${fmtPct(x[idx] * 0.1)} in the last 5 minutes."
            "relStr" -> fmt(x[idx], 1) to "${if (x[idx] >= 0) "Stronger" else "Weaker"} than $marketName over the last 5 minutes."
            "dayMove" -> fmtPct(x[idx] * 5, 1) to "${fmtPct(x[idx] * 5, 1)} versus the previous close."
            "open" -> (if (x[idx] > 0) "yes" else "no") to if (x[idx] > 0) "Opening 30 minutes — the most volatile part of the day." else "Not in the opening period."
            "close" -> (if (x[idx] > 0) "yes" else "no") to if (x[idx] > 0) "Final 30 minutes before the close." else "Not in the closing period."
            "vola" -> "${fmt(atrPct, 2)}%/min" to "Typical 1-minute range (ATR) is ${fmt(atrPct, 2)}% of the price."
            "momVol" -> fmt(x[idx], 1) to if (abs(x[idx]) > 0.5) "The 5-minute move is backed by above-average volume." else "Recent move is not confirmed by volume."
            else -> fmt(x[idx]) to ""
        }
    }
}

class Sample(val x: DoubleArray, val y: Int, val time: Long, val fwdPct: Double, val costPct: Double)

/** Builds training samples: features at bar i, label = price higher 5 minutes later. */
object Dataset {
    fun build(s: MinuteSeries, mkt: MinuteSeries?, costPct: Double, maxSamples: Int = 1600): List<Sample> {
        val out = ArrayList<Sample>()
        for (i in 30 until s.n - HORIZON) {
            if (!s.hasForward(i)) continue
            val fwd = s.c[i + HORIZON] / s.c[i] - 1
            if (fwd == 0.0) continue // flat ticks carry no direction
            val x = Features.at(s, i, mkt) ?: continue
            out += Sample(x, if (fwd > 0) 1 else 0, s.t[i], fwd * 100, costPct)
        }
        return if (out.size > maxSamples) out.takeLast(maxSamples) else out
    }
}

/** L2-regularised logistic regression with standardised inputs. Interpretable: weight × input = contribution. */
class LogisticModel(val w: DoubleArray, val b: Double, val mean: DoubleArray, val std: DoubleArray) {
    fun z(x: DoubleArray) = DoubleArray(x.size) { (x[it] - mean[it]) / std[it] }
    fun logit(x: DoubleArray): Double {
        val z = z(x); var s = b
        for (k in z.indices) s += w[k] * z[k]
        return s
    }
    fun prob(x: DoubleArray) = sigmoid(logit(x))
    fun contributions(x: DoubleArray): DoubleArray {
        val z = z(x); return DoubleArray(z.size) { w[it] * z[it] }
    }

    companion object {
        fun sigmoid(v: Double) = 1.0 / (1.0 + exp(-v))

        fun fit(samples: List<Sample>, l2: Double = 2e-3, iterations: Int = 300): LogisticModel {
            val d = Features.size
            val n = samples.size
            val mean = DoubleArray(d)
            val std = DoubleArray(d)
            for (s in samples) for (k in 0 until d) mean[k] += s.x[k]
            for (k in 0 until d) mean[k] /= n
            for (s in samples) for (k in 0 until d) { val e = s.x[k] - mean[k]; std[k] += e * e }
            for (k in 0 until d) std[k] = sqrt(std[k] / n).takeIf { it > 1e-9 } ?: 1.0
            val zs = Array(n) { i -> DoubleArray(d) { (samples[i].x[it] - mean[it]) / std[it] } }
            val ys = IntArray(n) { samples[it].y }

            val w = DoubleArray(d)
            var b = 0.0
            // Adam
            val mW = DoubleArray(d); val vW = DoubleArray(d)
            var mB = 0.0; var vB = 0.0
            val lr = 0.05; val b1 = 0.9; val b2 = 0.999; val eps = 1e-8
            val g = DoubleArray(d)
            for (it in 1..iterations) {
                g.fill(0.0); var gb = 0.0
                for (i in 0 until n) {
                    val z = zs[i]
                    var s = b
                    for (k in 0 until d) s += w[k] * z[k]
                    val err = sigmoid(s) - ys[i]
                    for (k in 0 until d) g[k] += err * z[k]
                    gb += err
                }
                for (k in 0 until d) {
                    val gk = g[k] / n + l2 * w[k]
                    mW[k] = b1 * mW[k] + (1 - b1) * gk
                    vW[k] = b2 * vW[k] + (1 - b2) * gk * gk
                    val mh = mW[k] / (1 - Math.pow(b1, it.toDouble()))
                    val vh = vW[k] / (1 - Math.pow(b2, it.toDouble()))
                    w[k] -= lr * mh / (sqrt(vh) + eps)
                }
                val gbn = gb / n
                mB = b1 * mB + (1 - b1) * gbn
                vB = b2 * vB + (1 - b2) * gbn * gbn
                b -= lr * (mB / (1 - Math.pow(b1, it.toDouble()))) / (sqrt(vB / (1 - Math.pow(b2, it.toDouble()))) + eps)
            }
            return LogisticModel(w, b, mean, std)
        }
    }
}

class TrainedModel(val model: LogisticModel, val stats: ModelStats) {
    /**
     * Honest confidence: how often predictions of the same direction and strength were right on
     * unseen data, shrunk toward 50 % when there are few samples.
     */
    fun calibrated(p: Double): Double {
        val dir = if (p >= 0.5) 1 else -1
        val strength = if (dir > 0) p else 1 - p
        val b = stats.buckets.firstOrNull { it.direction == dir && strength >= it.lo && strength < it.hi }
            ?: return 0.5
        return (b.hits + 50.0) / (b.samples + 100.0)
    }
}

object Trainer {
    const val MIN_SAMPLES = 1500
    private val edges = doubleArrayOf(0.5, 0.52, 0.54, 0.56, 0.58, 0.6, 1.01)

    /**
     * Walk-forward evaluation: train on the older 80 % of samples, measure accuracy on the newest 20 %
     * (data the model has never seen), then refit on everything for live use.
     */
    fun train(samplesBySymbol: Map<String, List<Sample>>, type: AssetType, minConfidence: Int, nowMs: Long): TrainedModel? {
        val all = samplesBySymbol.values.flatten()
        if (all.size < MIN_SAMPLES) return null
        val pool = if (all.size > 60_000) all.sortedBy { it.time }.takeLast(60_000) else all
        val times = pool.map { it.time }.sorted()
        val cutoff = times[(times.size * 0.8).toInt()]
        val train = pool.filter { it.time < cutoff }
        val test = pool.filter { it.time >= cutoff }
        if (train.size < MIN_SAMPLES / 2 || test.size < 200) return null

        val evalModel = LogisticModel.fit(train)
        val nb = edges.size - 1
        val n = Array(2) { IntArray(nb) }
        val hit = Array(2) { IntArray(nb) }
        val ret = Array(2) { DoubleArray(nb) }
        var correct = 0
        val probs = DoubleArray(test.size)
        test.forEachIndexed { idx, s ->
            val p = evalModel.prob(s.x)
            probs[idx] = p
            val up = p >= 0.5
            val right = up == (s.y == 1)
            if (right) correct++
            val strength = if (up) p else 1 - p
            val d = if (up) 0 else 1
            val bi = (0 until nb).first { strength < edges[it + 1] }
            n[d][bi]++
            if (right) hit[d][bi]++
            ret[d][bi] += (if (up) s.fwdPct else -s.fwdPct) - s.costPct
        }
        val buckets = (0 until 2).flatMap { d ->
            (0 until nb).map { k ->
                BucketStat(if (d == 0) 1 else -1, edges[k], edges[k + 1], n[d][k], hit[d][k],
                    if (n[d][k] > 0) ret[d][k] / n[d][k] else 0.0)
            }
        }
        val live = LogisticModel.fit(pool)
        val stats0 = ModelStats(
            type = type, trainedAt = nowMs, trainSamples = train.size, testSamples = test.size,
            symbols = samplesBySymbol.count { it.value.isNotEmpty() },
            testAccuracy = correct.toDouble() / test.size,
            baseRateUp = test.count { it.y == 1 }.toDouble() / test.size,
            buckets = buckets, avgSignalReturnPct = 0.0, signalSamples = 0,
        )
        // Simulated signals: test predictions whose calibrated confidence clears the user's threshold.
        val tmp = TrainedModel(evalModel, stats0)
        var sigN = 0; var sigRet = 0.0
        test.forEachIndexed { idx, s ->
            val p = probs[idx]
            if (tmp.calibrated(p) * 100 >= minConfidence) {
                sigN++; sigRet += (if (p >= 0.5) s.fwdPct else -s.fwdPct) - s.costPct
            }
        }
        return TrainedModel(live, stats0.copy(avgSignalReturnPct = if (sigN > 0) sigRet / sigN else 0.0, signalSamples = sigN))
    }
}

class Prediction(
    val probabilityUp: Double,
    val contributions: List<Contribution>,
    val baseLogit: Double,
)

object Predictor {
    fun predict(m: LogisticModel, s: MinuteSeries, mkt: MinuteSeries?, marketName: String): Prediction? {
        val i = s.n - 1
        val x = Features.at(s, i, mkt) ?: return null
        val contrib = m.contributions(x)
        val list = Features.defs.indices.map { k ->
            val (value, text) = Features.describe(k, x, s, i, marketName)
            Contribution(Features.defs[k].id, Features.defs[k].label, value, contrib[k], text)
        }.sortedByDescending { abs(it.contribution) }
        return Prediction(m.prob(x), list, m.logit(x))
    }
}
