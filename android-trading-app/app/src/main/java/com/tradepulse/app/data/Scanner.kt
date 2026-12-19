package com.tradepulse.app.data

import android.content.Context
import com.tradepulse.app.analysis.Dataset
import com.tradepulse.app.analysis.HORIZON
import com.tradepulse.app.analysis.LogisticModel
import com.tradepulse.app.analysis.MinuteSeries
import com.tradepulse.app.analysis.Predictor
import com.tradepulse.app.analysis.Sentiment
import com.tradepulse.app.analysis.Trainer
import com.tradepulse.app.analysis.TrainedModel
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Contribution
import com.tradepulse.app.model.InfoRow
import com.tradepulse.app.model.Quote
import com.tradepulse.app.model.RiskPlan
import com.tradepulse.app.model.ScanStats
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.SignalResult
import com.tradepulse.app.model.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Two-stage market scanner:
 *  1. every few minutes, a price/volume snapshot of every NYSE + Nasdaq stock (and all Binance crypto pairs);
 *  2. every minute, 1-minute bars for the stocks that are "in play" (unusual volume + movement + liquidity),
 *     fed into the 5-minute prediction model.
 */
object Scanner {
    private val mutex = Mutex()
    private val NY: ZoneId = ZoneId.of("America/New_York")

    @Volatile private var stockQuotes: List<Quote> = emptyList()
    @Volatile private var cryptoQuotes: List<Quote> = emptyList()
    @Volatile private var lastSnapshotAt = 0L
    @Volatile private var universeSize = 0
    private val models = HashMap<AssetType, TrainedModel>()

    const val STOCK_BENCH = "SPY"
    const val CRYPTO_BENCH = "BTC-USD"

    fun marketState(nowMs: Long): String {
        val z = Instant.ofEpochMilli(nowMs).atZone(NY)
        if (z.dayOfWeek == DayOfWeek.SATURDAY || z.dayOfWeek == DayOfWeek.SUNDAY) return "CLOSED"
        val m = z.hour * 60 + z.minute
        return when {
            m < 240 -> "CLOSED"
            m < 570 -> "PRE"
            m < 960 -> "OPEN"
            m < 1200 -> "POST"
            else -> "CLOSED"
        }
    }

    /** Fraction of the regular session that has elapsed (for relative-volume estimates). */
    private fun sessionFraction(nowMs: Long): Double {
        if (marketState(nowMs) != "OPEN") return 1.0
        val z = Instant.ofEpochMilli(nowMs).atZone(NY)
        val m = z.hour * 60 + z.minute - 570
        return (m / 390.0).coerceIn(0.05, 1.0)
    }

    private fun relVol(q: Quote, frac: Double) = if (q.avgVolume > 0) q.volume / (q.avgVolume * frac) else 1.0

    private fun inPlayScore(q: Quote, frac: Double): Double =
        min(relVol(q, frac), 10.0) * 0.6 + min(abs(q.changePct), 25.0) / 4 + ln(max(q.dollarVolume, 1e6) / 1e6) / 2

    private fun reason(q: Quote, frac: Double): String {
        val parts = mutableListOf<String>()
        if (q.type == AssetType.STOCK && q.avgVolume > 0) parts += "Volume ${String.format(Locale.US, "%.1f", relVol(q, frac))}× normal"
        parts += (if (q.changePct >= 0) "+" else "") + String.format(Locale.US, "%.1f%%", q.changePct) + if (q.type == AssetType.CRYPTO) " 24h" else " today"
        parts += "$" + compact(q.dollarVolume) + " traded"
        return parts.joinToString(" · ")
    }

    fun compact(v: Double): String = when {
        v >= 1e12 -> String.format(Locale.US, "%.2fT", v / 1e12)
        v >= 1e9 -> String.format(Locale.US, "%.1fB", v / 1e9)
        v >= 1e6 -> String.format(Locale.US, "%.1fM", v / 1e6)
        v >= 1e3 -> String.format(Locale.US, "%.0fK", v / 1e3)
        else -> String.format(Locale.US, "%.0f", v)
    }

    private suspend fun refreshSnapshot(context: Context, settings: Settings, errors: MutableList<String>) {
        val universe = try {
            Universe.load(context)
        } catch (e: Exception) {
            errors += e.message ?: "Symbol list unavailable"; emptyList()
        }
        val pool = universe.filter { settings.includeEtfs || !it.etf }
        val names = pool.associate { it.symbol to it.name }
        val quotes = ArrayList<Quote>(pool.size)
        var yahooFailed = false
        for (chunk in pool.map { it.symbol }.chunked(1000)) {
            try {
                quotes += Yahoo.quotes(chunk, names = names)
            } catch (e: Exception) {
                yahooFailed = true
                errors += "Yahoo quotes: ${e.message}"
                break
            }
            delay(250)
        }
        if (quotes.isEmpty() || yahooFailed) {
            try {
                val nq = NasdaqScreener.all()
                val allowed = if (pool.isEmpty()) null else pool.map { it.symbol }.toHashSet()
                val have = quotes.map { it.symbol }.toHashSet()
                quotes += nq.filter { (allowed == null || it.symbol in allowed) && it.symbol !in have }
            } catch (e: Exception) {
                errors += "Nasdaq screener: ${e.message}"
            }
        }
        if (quotes.isNotEmpty()) {
            stockQuotes = quotes
            universeSize = max(pool.size, quotes.size)
        }
        if (settings.includeCrypto) {
            try {
                cryptoQuotes = Binance.snapshot()
            } catch (e: Exception) {
                errors += "Crypto: ${e.message}"
            }
        } else cryptoQuotes = emptyList()
        if (quotes.isNotEmpty() || cryptoQuotes.isNotEmpty()) lastSnapshotAt = System.currentTimeMillis()
    }

    suspend fun scan(context: Context, forceSnapshot: Boolean = false): Snapshot = mutex.withLock {
        withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            ResultStore.init(context)
            JournalStore.init(context)
            val prefs = Prefs(context)
            val settings = prefs.settings()
            val pinned = prefs.pinned()
            val errors = mutableListOf<String>()
            val state = marketState(t0)

            if (forceSnapshot || stockQuotes.isEmpty() || t0 - lastSnapshotAt >= settings.snapshotIntervalMin * 60_000L ||
                (settings.includeCrypto && cryptoQuotes.isEmpty())
            ) refreshSnapshot(context, settings, errors)

            val frac = sessionFraction(t0)
            val stocks = stockQuotes
                .filter { it.price >= settings.minPrice && it.dollarVolume >= settings.minDollarVolumeM * 1e6 }
                .filter { state != "OPEN" || it.spreadPct == 0.0 || it.spreadPct <= 0.6 }
                .sortedByDescending { inPlayScore(it, frac) }
                .take(settings.maxStocks)
            val cryptoMin = if (cryptoQuotes.firstOrNull()?.exchange == "Binance.US") 0.5e6 else 5e6
            val cryptos = if (settings.includeCrypto) cryptoQuotes
                .filter { it.dollarVolume >= cryptoMin }
                .sortedByDescending { inPlayScore(it, 1.0) }
                .take(settings.maxCrypto) else emptyList()

            // Pinned symbols: take from the snapshot, otherwise quote them directly.
            val bySymbol = (stockQuotes + cryptoQuotes).associateBy { it.symbol }
            val pinnedQuotes = mutableListOf<Quote>()
            val missingStocks = mutableListOf<String>()
            for (a in pinned) {
                val q = bySymbol[a.symbol]
                if (q != null) pinnedQuotes += q
                else if (a.type == AssetType.STOCK) missingStocks += a.symbol
                else errors += "${a.displaySymbol} is not traded on Binance"
            }
            if (missingStocks.isNotEmpty()) runCatching { pinnedQuotes += Yahoo.quotes(missingStocks) }
                .onFailure { errors += "Pinned quotes: ${it.message}" }

            val selected = LinkedHashMap<String, Quote>()
            (pinnedQuotes + stocks + cryptos).forEach { selected.putIfAbsent(it.symbol, it) }
            val benches = listOfNotNull(
                if (selected.values.any { it.type == AssetType.STOCK }) bySymbol[STOCK_BENCH] ?: runCatching { Yahoo.quotes(listOf(STOCK_BENCH)).firstOrNull() }.getOrNull() else null,
                if (selected.values.any { it.type == AssetType.CRYPTO }) bySymbol[CRYPTO_BENCH] else null,
            )
            val toFetch = LinkedHashMap(selected).apply { benches.forEach { putIfAbsent(it.symbol, it) } }

            // Stage 2: 1-minute bars.
            val nowSec = t0 / 1000
            val gate = Semaphore(6)
            val barsBySymbol = coroutineScope {
                toFetch.values.map { q ->
                    async {
                        gate.withPermit {
                            q.symbol to runCatching { BarCache.update(q, nowSec) }
                                .onFailure { e -> synchronized(errors) { errors += "${q.symbol}: ${e.message}" } }
                                .getOrNull()
                        }
                    }
                }.awaitAll()
            }.toMap()
            BarCache.evictOlderThan(3 * 3600)

            // Train / refresh models (walk-forward evaluated).
            val quoteFor = toFetch
            for (type in AssetType.entries) {
                val existing = models[type]
                val stale = existing == null || t0 - existing.stats.trainedAt > 20 * 60_000L
                if (!stale) continue
                if (toFetch.values.none { it.type == type }) continue
                val bench = if (type == AssetType.STOCK) STOCK_BENCH else CRYPTO_BENCH
                val samples = withContext(Dispatchers.Default) {
                    val cached = BarCache.all()
                    val mkt = cached[bench]?.let { MinuteSeries(BarCache.completed(it, nowSec), type == AssetType.CRYPTO) }
                    cached.filterKeys { sym -> (quoteFor[sym]?.type ?: if (sym.endsWith("-USD")) AssetType.CRYPTO else AssetType.STOCK) == type }
                        .mapValues { (sym, bars) ->
                            val q = quoteFor[sym]
                            val cost = if (q != null && q.spreadPct > 0 && q.spreadPct < 1 && (type == AssetType.CRYPTO || state == "OPEN")) q.spreadPct else 0.02
                            Dataset.build(MinuteSeries(BarCache.completed(bars, nowSec), type == AssetType.CRYPTO), mkt, cost)
                        }
                }
                val trained = withContext(Dispatchers.Default) { Trainer.train(samples, type, settings.minConfidence, t0) }
                if (trained != null) models[type] = trained
                else if (existing == null) errors += "Not enough ${type.name.lowercase()} history yet to train the model."
            }

            // Predict.
            val stockMkt = barsBySymbol[STOCK_BENCH]?.let { MinuteSeries(it, false) }
            val cryptoMkt = barsBySymbol[CRYPTO_BENCH]?.let { MinuteSeries(it, true) }
            val pinnedSet = pinned.map { it.symbol }.toSet()
            val results = coroutineScope {
                selected.values.map { q ->
                    async {
                        val bars = barsBySymbol[q.symbol] ?: return@async null
                        val model = models[q.type] ?: return@async null
                        runCatching {
                            buildResult(q, bars, model, if (q.type == AssetType.CRYPTO) cryptoMkt else stockMkt,
                                settings, state, frac, q.symbol in pinnedSet, t0)
                        }.onFailure { e -> synchronized(errors) { errors += "${q.symbol}: ${e.message}" } }.getOrNull()
                    }
                }.awaitAll().filterNotNull()
            }

            val snapshot = Snapshot(
                results = results,
                stats = ScanStats(
                    universeSize = universeSize,
                    quotedCount = stockQuotes.size,
                    inPlayCount = stocks.size,
                    cryptoCount = cryptos.size,
                    analysedCount = results.size,
                    marketState = state,
                    lastSnapshotAt = lastSnapshotAt,
                    lastScanAt = t0,
                    durationMs = System.currentTimeMillis() - t0,
                    errors = errors.distinct().take(12),
                ),
                models = models.values.map { it.stats },
                updatedAt = t0,
            )
            if (results.isEmpty() && errors.isNotEmpty() && ResultStore.snapshot.value.results.isNotEmpty()) {
                // Keep showing the previous results, but surface the problem.
                val old = ResultStore.snapshot.value
                ResultStore.save(old.copy(stats = snapshot.stats.copy(analysedCount = old.results.size)))
                throw IllegalStateException(errors.first())
            }
            ResultStore.save(snapshot)
            JournalStore.update(results, settings.minConfidence, t0)
            snapshot
        }
    }

    private fun buildResult(
        q: Quote,
        bars: List<com.tradepulse.app.model.Candle>,
        tm: TrainedModel,
        mkt: MinuteSeries?,
        s: Settings,
        state: String,
        frac: Double,
        pinned: Boolean,
        nowMs: Long,
    ): SignalResult? {
        val crypto = q.type == AssetType.CRYPTO
        val series = MinuteSeries(bars, crypto)
        if (series.n < 40) return null
        val marketName = if (crypto) "Bitcoin" else "the S&P 500 (SPY)"
        val pred = Predictor.predict(tm.model, series, if (q.symbol == STOCK_BENCH || q.symbol == CRYPTO_BENCH) null else mkt, marketName)
            ?: return null
        val asset = Asset(q.symbol, q.name, q.type)
        val notes = mutableListOf<String>()

        // News: a small, explicit adjustment on top of the price model (recent headlines only).
        val news = NewsRepository.cached(asset, 10 * 60_000L, nowMs)
        val recent = news.filter { nowMs - it.publishedAt < 6 * 3600_000L }
        val agg = Sentiment.aggregate(recent, nowMs)
        val newsAdj = 0.3 * agg.score
        val contributions = pred.contributions.toMutableList()
        if (agg.count > 0) {
            contributions += Contribution(
                "news", "News sentiment (last 6 h)", String.format(Locale.US, "%+.2f", agg.score), newsAdj,
                "${agg.count} headlines in the last 6 hours: ${agg.positive} positive, ${agg.negative} negative.",
            )
        }
        val pUp = LogisticModel.sigmoid(pred.baseLogit + newsAdj)
        val dir = if (pUp >= 0.5) 1 else -1
        val conf = tm.calibrated(pUp)
        val confPct = round(conf * 100).toInt()
        val typical = series.typicalMovePct().takeIf { !it.isNaN() } ?: 0.0
        val expected = dir * (2 * conf - 1) * typical
        val spread = if (crypto || state == "OPEN") q.spreadPct else 0.0

        val lastBar = bars.last()
        val barClose = (lastBar.time + 60) * 1000
        val fresh = nowMs - barClose < 4 * 60_000L
        val actionable = (crypto || state == "OPEN") && fresh
        if (!crypto && state != "OPEN") notes += "US market is ${stateLabel(state).lowercase()} — prediction is based on the last session and is not actionable."
        else if (!fresh) notes += "Latest 1-minute bar is ${(nowMs - barClose) / 60_000} min old — data may be delayed."

        var signal = when {
            confPct < s.minConfidence -> Signal.HOLD
            dir > 0 -> if (confPct >= s.minConfidence + 5) Signal.STRONG_BUY else Signal.BUY
            else -> if (confPct >= s.minConfidence + 5) Signal.STRONG_SELL else Signal.SELL
        }
        if (signal != Signal.HOLD && spread > 0 && abs(expected) < spread) {
            notes += "Expected move (${String.format(Locale.US, "%.3f%%", abs(expected))}) is smaller than the bid/ask spread (${String.format(Locale.US, "%.3f%%", spread)}), so the trade would not pay for itself."
            signal = Signal.HOLD
        }

        val price = lastBar.close
        val atr = series.atr[series.n - 1].takeIf { !it.isNaN() } ?: (price * typical / 100)
        val riskUnit = max(1.5 * atr, price * typical / 100)
        val risk = if (signal == Signal.HOLD) null else RiskPlan(
            direction = dir,
            entry = price,
            stopLoss = price - dir * riskUnit,
            target = price + dir * riskUnit,
            riskPerUnit = riskUnit,
            basis = "Stop and target are one typical 5-minute move (min. 1.5× the 1-minute ATR) away. " +
                "If neither is hit, close the trade when the 5 minutes are up.",
        )

        val drivers = contributions.filter { it.contribution * dir > 0 }.sortedByDescending { abs(it.contribution) }.take(2)
            .joinToString(" and ") { it.label.lowercase() }
        val time = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone(if (crypto) "UTC" else "America/New_York") }
        val window = "${time.format(Date(barClose))}–${time.format(Date(barClose + HORIZON * 60_000L))} ${if (crypto) "UTC" else "ET"}"
        val summary = if (signal == Signal.HOLD) {
            "No tradeable edge for $window. The model leans ${if (dir > 0) "up" else "down"}, but predictions like this were right only $confPct% of the time on recent unseen data."
        } else {
            "Expects a ${if (dir > 0) "rise" else "drop"} of about ${String.format(Locale.US, "%.2f%%", abs(expected))} for $window. " +
                "Predictions like this were right $confPct% of the time on recent unseen data." +
                (if (drivers.isNotEmpty()) " Main drivers: $drivers." else "")
        }

        val start = max(0, series.n - 90)
        return SignalResult(
            asset = asset,
            price = price,
            changePct = q.changePct,
            signal = signal,
            probabilityUp = pUp,
            confidence = confPct,
            expectedMovePct = expected,
            typicalMovePct = typical,
            spreadPct = spread,
            barTime = lastBar.time,
            validUntil = barClose + HORIZON * 60_000L,
            inPlayReason = reason(q, frac),
            summary = summary,
            contributions = contributions.sortedByDescending { abs(it.contribution) },
            risk = risk,
            news = news.take(12),
            fundamentals = fundamentals(q, nowMs),
            context = listOfNotNull(
                InfoRow("Exchange", q.exchange.ifBlank { if (crypto) "Binance" else "US" }),
                if (!crypto && q.avgVolume > 0) InfoRow("Relative volume", String.format(Locale.US, "%.1f×", relVol(q, frac)), "Today's volume vs. normal for this time of day") else null,
                InfoRow("Traded today", "$" + compact(q.dollarVolume)),
                if (spread > 0) InfoRow("Bid / ask spread", String.format(Locale.US, "%.3f%%", spread), "Cost of getting in and out") else null,
                InfoRow("Typical 5-min move", String.format(Locale.US, "%.2f%%", typical), "Average absolute 5-minute change"),
            ),
            chart = series.c.copyOfRange(start, series.n).toList(),
            chartVwap = series.vwap.copyOfRange(start, series.n).toList(),
            notes = notes,
            pinned = pinned,
            actionable = actionable,
            updatedAt = nowMs,
        )
    }

    fun stateLabel(state: String) = when (state) {
        "OPEN" -> "Open"
        "PRE" -> "Pre-market"
        "POST" -> "After hours"
        else -> "Closed"
    }

    private fun fundamentals(q: Quote, nowMs: Long): List<InfoRow> {
        if (q.type == AssetType.CRYPTO) return emptyList()
        val out = mutableListOf<InfoRow>()
        if (q.marketCap > 0) out += InfoRow("Market cap", "$" + compact(q.marketCap))
        q.trailingPE?.let { out += InfoRow("P/E (trailing)", String.format(Locale.US, "%.1f", it)) }
        q.forwardPE?.let { out += InfoRow("P/E (forward)", String.format(Locale.US, "%.1f", it)) }
        q.eps?.let { out += InfoRow("EPS (12 months)", String.format(Locale.US, "%.2f", it)) }
        q.analystRating?.let { out += InfoRow("Analyst rating", it, "1 = Strong Buy … 5 = Sell") }
        q.earningsTime?.let { t ->
            val days = (t * 1000 - nowMs) / 86_400_000.0
            val date = SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(t * 1000))
            val hint = when {
                abs(days) < 1 -> "Earnings today — expect big, fast moves"
                days in 0.0..7.0 -> "Earnings within a week"
                else -> ""
            }
            if (days > -3) out += InfoRow("Next earnings", date, hint)
        }
        val hi = q.fiftyTwoWeekHigh; val lo = q.fiftyTwoWeekLow
        if (hi != null && lo != null && hi > lo) {
            out += InfoRow("52-week range", "${formatPrice(lo)} – ${formatPrice(hi)}",
                String.format(Locale.US, "Price at %.0f%% of the range", (q.price - lo) / (hi - lo) * 100))
        }
        q.fiftyDayAvg?.let { out += InfoRow("vs 50-day average", String.format(Locale.US, "%+.1f%%", (q.price / it - 1) * 100)) }
        q.twoHundredDayAvg?.let { out += InfoRow("vs 200-day average", String.format(Locale.US, "%+.1f%%", (q.price / it - 1) * 100)) }
        return out
    }
}
