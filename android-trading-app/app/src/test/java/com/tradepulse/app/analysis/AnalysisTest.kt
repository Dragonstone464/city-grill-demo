package com.tradepulse.app.analysis

import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.NewsItem
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.TradingStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class IndicatorsTest {
    @Test
    fun smaAndEma() {
        val v = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        val sma = Indicators.sma(v, 3)
        assertTrue(sma[1].isNaN())
        assertEquals(2.0, sma[2], 1e-9)
        assertEquals(4.0, sma[4], 1e-9)
        val ema = Indicators.ema(v, 3)
        assertEquals(2.0, ema[2], 1e-9)
        assertEquals(3.0, ema[3], 1e-9) // 4*0.5 + 2*0.5
    }

    @Test
    fun rsiExtremes() {
        val up = DoubleArray(30) { 100.0 + it }
        assertEquals(100.0, Indicators.rsi(up)[29], 1e-9)
        val down = DoubleArray(30) { 100.0 - it }
        assertEquals(0.0, Indicators.rsi(down)[29], 1e-9)
    }

    @Test
    fun adxDetectsTrend() {
        val n = 120
        val c = DoubleArray(n) { 100.0 + it * 1.0 }
        val h = DoubleArray(n) { c[it] + 0.5 }
        val l = DoubleArray(n) { c[it] - 0.5 }
        val adx = Indicators.adx(h, l, c)
        assertTrue(adx.adx[n - 1] > 25)
        assertTrue(adx.plusDi[n - 1] > adx.minusDi[n - 1])
    }

    @Test
    fun vwapEqualsTypicalPriceForSingleBar() {
        val vw = Indicators.vwap(longArrayOf(0L), doubleArrayOf(11.0), doubleArrayOf(9.0), doubleArrayOf(10.0), doubleArrayOf(100.0))
        assertEquals(10.0, vw[0], 1e-9)
    }
}

class SentimentTest {
    @Test
    fun scoresHeadlines() {
        assertTrue(Sentiment.score("Apple beats estimates, raises guidance as iPhone sales surge") > 0.5)
        assertTrue(Sentiment.score("Tesla shares plunge after SEC investigation and downgrade") < -0.5)
        assertEquals(0.0, Sentiment.score("Company to hold annual meeting on Tuesday"), 1e-9)
        assertTrue(Sentiment.score("Stock does not rally despite upgrade") < Sentiment.score("Stock rallies after upgrade"))
    }
}

class EngineTest {
    private fun candles(n: Int, f: (Int) -> Double, stepSec: Long = 86_400): List<Candle> = (0 until n).map { i ->
        val c = f(i)
        val o = f(maxOf(0, i - 1))
        Candle(1_700_000_000L + i * stepSec, o, maxOf(o, c) * 1.004, minOf(o, c) * 0.996, c, 1_000_000.0 + (i % 7) * 50_000)
    }

    private val asset = Asset("TEST", "Test Corp", AssetType.STOCK)

    @Test
    fun uptrendIsBuy() {
        val daily = candles(250, { 100.0 * Math.pow(1.004, it.toDouble()) + sin(it / 3.0) })
        val intra = candles(300, { 200.0 + it * 0.05 + sin(it / 5.0) * 0.2 }, stepSec = 300)
        val r = AnalysisEngine.analyze(asset, daily, intra, emptyList(), null, Settings(), null, "USD")
        assertTrue("expected buy but was ${r.signal} (${r.score})", r.signal.isBuy)
        assertTrue(r.confidence in 5..95)
        val plan = r.risk!!
        assertTrue(plan.stopLoss < plan.entry && plan.target1 > plan.entry)
        assertTrue(r.bullishFactors.isNotEmpty())
        assertTrue(r.backtests.isNotEmpty())
    }

    @Test
    fun downtrendIsSell() {
        val daily = candles(250, { 300.0 * Math.pow(0.995, it.toDouble()) + sin(it / 3.0) })
        val intra = candles(300, { 100.0 - it * 0.04 + sin(it / 5.0) * 0.2 }, stepSec = 300)
        val r = AnalysisEngine.analyze(asset, daily, intra, emptyList(), null, Settings(style = TradingStyle.SWING), null, "USD")
        assertTrue("expected sell but was ${r.signal} (${r.score})", r.signal.isSell)
        assertTrue(r.risk!!.stopLoss > r.risk!!.entry)
    }

    @Test
    fun newsMovesScore() {
        val daily = candles(250, { 100.0 + sin(it / 4.0) * 3 })
        val now = daily.last().time * 1000
        val good = (1..6).map { NewsItem("Record revenue, beats estimates", "", "x", now - it * 3_600_000L, Sentiment.score("Record revenue, beats estimates")) }
        val bad = (1..6).map { NewsItem("Shares plunge on fraud probe", "", "x", now - it * 3_600_000L, Sentiment.score("Shares plunge on fraud probe")) }
        val rGood = AnalysisEngine.analyze(asset, daily, emptyList(), good, null, Settings(), null, "USD", now)
        val rBad = AnalysisEngine.analyze(asset, daily, emptyList(), bad, null, Settings(), null, "USD", now)
        assertTrue(rGood.score > rBad.score)
        assertTrue(rGood.strategies.any { it.id == "news" })
    }

    @Test
    fun signalThresholds() {
        assertEquals(Signal.STRONG_BUY, AnalysisEngine.signalFor(0.6))
        assertEquals(Signal.HOLD, AnalysisEngine.signalFor(0.05))
        assertEquals(Signal.SELL, AnalysisEngine.signalFor(-0.2))
    }
}
