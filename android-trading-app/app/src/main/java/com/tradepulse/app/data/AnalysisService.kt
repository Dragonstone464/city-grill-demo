package com.tradepulse.app.data

import android.content.Context
import com.tradepulse.app.analysis.AnalysisEngine
import com.tradepulse.app.model.AnalysisResult
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Fetches data and runs the analysis for the whole watchlist. Shared by the UI and the background worker. */
object AnalysisService {
    private val mutex = Mutex()

    suspend fun refresh(context: Context): Snapshot = mutex.withLock {
        withContext(Dispatchers.IO) {
            ResultStore.init(context)
            JournalStore.init(context)
            val prefs = Prefs(context)
            val settings = prefs.settings()
            val assets = prefs.watchlist()
            val now = System.currentTimeMillis()

            val spy = if (assets.any { it.type == AssetType.STOCK }) {
                runCatching { MarketDataRepository.daily(Asset("SPY", "SPY", AssetType.STOCK)).candles }.getOrNull()
            } else null
            val btc = if (assets.any { it.type == AssetType.CRYPTO }) {
                runCatching { MarketDataRepository.daily(Asset("BTC-USD", "Bitcoin", AssetType.CRYPTO)).candles }.getOrNull()
            } else null

            val gate = Semaphore(4)
            val outcomes = coroutineScope {
                assets.map { asset ->
                    async {
                        gate.withPermit {
                            asset to runCatching {
                                analyzeOne(asset, settings, if (asset.type == AssetType.CRYPTO) btc else spy, now)
                            }
                        }
                    }
                }.awaitAll()
            }

            val previous = ResultStore.snapshot.value.results.associateBy { it.asset.symbol }
            val errors = mutableMapOf<String, String>()
            val results = outcomes.mapNotNull { (asset, res) ->
                res.getOrElse { e ->
                    errors[asset.symbol] = e.message ?: e.javaClass.simpleName
                    previous[asset.symbol] // keep the last good analysis if this refresh failed
                }
            }
            if (results.isEmpty() && errors.isNotEmpty()) {
                throw IllegalStateException("Could not load market data. Check your internet connection.")
            }
            val snapshot = Snapshot(results = results, updatedAt = now, errors = errors)
            ResultStore.save(snapshot)
            JournalStore.update(results.filter { it.updatedAt == now }, now)
            snapshot
        }
    }

    private fun analyzeOne(asset: Asset, settings: Settings, benchmark: List<Candle>?, now: Long): AnalysisResult {
        val daily = MarketDataRepository.daily(asset)
        val intraday = runCatching { MarketDataRepository.intraday(asset) }.getOrNull()
        val news = runCatching { NewsRepository.fetch(asset, now) }.getOrDefault(emptyList())
        val named = if (daily.name != null && asset.name == asset.symbol) asset.copy(name = daily.name) else asset
        return AnalysisEngine.analyze(
            asset = named,
            daily = daily.candles,
            intraday = intraday?.candles ?: emptyList(),
            news = news,
            benchmarkDaily = if (benchmark != null && asset.symbol in setOf("SPY", "BTC-USD")) daily.candles else benchmark,
            settings = settings,
            quotePrice = intraday?.price ?: daily.price,
            currency = daily.currency,
            nowMs = now,
        )
    }
}
