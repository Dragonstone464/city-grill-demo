package com.tradepulse.app.analysis

import com.tradepulse.app.data.Universe
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.JournalEntry
import com.tradepulse.app.model.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.random.Random

class IndicatorsTest {
    @Test
    fun smaAndEma() {
        val v = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(2.0, Indicators.sma(v, 3)[2], 1e-9)
        assertEquals(3.0, Indicators.ema(v, 3)[3], 1e-9)
    }

    @Test
    fun rsiExtremes() {
        assertEquals(100.0, Indicators.rsi(DoubleArray(30) { 100.0 + it })[29], 1e-9)
        assertEquals(0.0, Indicators.rsi(DoubleArray(30) { 100.0 - it })[29], 1e-9)
    }
}

class SentimentTest {
    @Test
    fun scoresHeadlines() {
        assertTrue(Sentiment.score("Apple beats estimates, raises guidance as iPhone sales surge") > 0.5)
        assertTrue(Sentiment.score("Tesla shares plunge after SEC investigation and downgrade") < -0.5)
        assertEquals(0.0, Sentiment.score("Company to hold annual meeting on Tuesday"), 1e-9)
    }
}

class ModelTest {
    /** Two sessions of synthetic 1-minute bars per day; prices follow a random walk with a planted momentum effect. */
    private fun bars(seed: Int, days: Int = 5, momentum: Double = 0.0): List<Candle> {
        val rnd = Random(seed)
        val out = ArrayList<Candle>()
        var p = 100.0
        var prevRet = 0.0
        for (d in 0 until days) {
            val dayStart = 1_800_000_000L + d * 86_400L + 14 * 3600 + 30 * 60
            for (m in 0 until 390) {
                val r = momentum * prevRet + rnd.nextDouble(-1.0, 1.0) * 0.001
                val o = p
                p *= 1 + r
                out += Candle(dayStart + m * 60, o, maxOf(o, p) * 1.0003, minOf(o, p) * 0.9997, p, 1000.0 + rnd.nextInt(500))
                prevRet = r
            }
        }
        return out
    }

    @Test
    fun sessionsAndForwardWindowRespectGaps() {
        val s = MinuteSeries(bars(1, days = 2), crypto = false)
        assertEquals(390, s.sessionStart[390])
        assertFalse(s.hasForward(388)) // would cross into the next day
        assertTrue(s.hasForward(100))
        assertEquals(s.c[389], s.prevClose[400], 1e-12)
    }

    @Test
    fun featuresAreFinite() {
        val s = MinuteSeries(bars(2), crypto = false)
        val x = Features.at(s, s.n - 1, null)
        assertNotNull(x)
        assertEquals(Features.size, x!!.size)
        assertTrue(x.all { !it.isNaN() && !it.isInfinite() })
    }

    @Test
    fun learnsPlantedMomentumAndCalibrates() {
        val data = (1..12).associate { "S$it" to Dataset.build(MinuteSeries(bars(it, momentum = 0.35), false), null, 0.0) }
        val tm = Trainer.train(data, AssetType.STOCK, 55, 0L)
        assertNotNull(tm)
        val stats = tm!!.stats
        assertTrue("accuracy ${stats.testAccuracy}", stats.testAccuracy > 0.54)
        // Calibrated confidence stays between 0 and 1 and grows with model probability.
        assertTrue(tm.calibrated(0.75) >= tm.calibrated(0.51) - 0.02)
        assertTrue(tm.calibrated(0.9) in 0.0..1.0)
    }

    @Test
    fun noEdgeOnPureNoise() {
        val data = (1..12).associate { "N$it" to Dataset.build(MinuteSeries(bars(100 + it), false), null, 0.0) }
        val tm = Trainer.train(data, AssetType.STOCK, 55, 0L)!!
        assertTrue("noise accuracy ${tm.stats.testAccuracy}", tm.stats.testAccuracy < 0.54)
    }

    @Test
    fun predictionExplainsItself() {
        val series = (1..8).associate { "S$it" to MinuteSeries(bars(it, momentum = 0.3), false) }
        val tm = Trainer.train(series.mapValues { Dataset.build(it.value, null, 0.0) }, AssetType.STOCK, 55, 0L)!!
        val p = Predictor.predict(tm.model, series.getValue("S1"), null, "SPY")!!
        assertEquals(Features.size, p.contributions.size)
        assertTrue(p.contributions.all { it.explanation.isNotBlank() })
        assertTrue(p.probabilityUp in 0.0..1.0)
    }
}

class UniverseTest {
    @Test
    fun parsesSymbolDirectories() {
        val nasdaq = """
            Symbol|Security Name|Market Category|Test Issue|Financial Status|Round Lot Size|ETF|NextShares
            AAPL|Apple Inc. - Common Stock|Q|N|N|100|N|N
            ABCDW|Abc Corp - Warrants|G|N|N|100|N|N
            ZTEST|Test Issue|Q|Y|N|100|N|N
            QQQ|Invesco QQQ Trust|G|N|N|100|Y|N
            File Creation Time: 1219202600:00|||||||
        """.trimIndent()
        val other = """
            ACT Symbol|Security Name|Exchange|CQS Symbol|ETF|Round Lot Size|Test Issue|NASDAQ Symbol
            BRK.B|Berkshire Hathaway Inc. Class B Common Stock|N|BRK.B|N|100|N|BRK.B
            ABR${'$'}D|Arbor Preferred|N|ABRpD|N|100|N|ABR-D
            SPY|SPDR S&P 500|P|SPY|Y|100|N|SPY
            XYZ|Cboe listed|Z|XYZ|N|100|N|XYZ
        """.trimIndent()
        val u = Universe.parse(nasdaq, other).associateBy { it.symbol }
        assertTrue("AAPL" in u)
        assertEquals("Apple Inc.", u["AAPL"]!!.name)
        assertTrue("BRK-B" in u)
        assertFalse("ABCDW" in u)
        assertFalse("ZTEST" in u)
        assertFalse(u.keys.any { it.startsWith("ABR") })
        assertFalse("XYZ" in u)
        assertTrue(u["QQQ"]!!.etf && u["SPY"]!!.etf)
    }
}

class JournalTest {
    @Test
    fun returnIsSignAdjusted() {
        val e = JournalEntry("1", "X", "X", AssetType.STOCK, Signal.SELL, 60, 100.0, 0L, 300_000L, -0.1, exitPrice = 99.0)
        assertEquals(1.0, e.returnPct(null)!!, 1e-9)
    }
}

@Suppress("unused")
private fun wave(i: Int) = sin(i / 3.0)
