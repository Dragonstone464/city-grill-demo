package com.tradepulse.app.data

import android.content.Context
import com.tradepulse.app.model.AnalysisResult
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.JournalEntry
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.Snapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    allowSpecialFloatingPointValues = true
}

val DEFAULT_WATCHLIST = listOf(
    Asset("AAPL", "Apple Inc.", AssetType.STOCK),
    Asset("MSFT", "Microsoft Corporation", AssetType.STOCK),
    Asset("NVDA", "NVIDIA Corporation", AssetType.STOCK),
    Asset("TSLA", "Tesla, Inc.", AssetType.STOCK),
    Asset("AMZN", "Amazon.com, Inc.", AssetType.STOCK),
    Asset("META", "Meta Platforms, Inc.", AssetType.STOCK),
    Asset("GOOGL", "Alphabet Inc.", AssetType.STOCK),
    Asset("AMD", "Advanced Micro Devices", AssetType.STOCK),
    Asset("SPY", "SPDR S&P 500 ETF", AssetType.STOCK),
    Asset("QQQ", "Invesco QQQ (Nasdaq 100)", AssetType.STOCK),
    Asset("BTC-USD", "Bitcoin USD", AssetType.CRYPTO),
    Asset("ETH-USD", "Ethereum USD", AssetType.CRYPTO),
    Asset("SOL-USD", "Solana USD", AssetType.CRYPTO),
    Asset("XRP-USD", "XRP USD", AssetType.CRYPTO),
    Asset("DOGE-USD", "Dogecoin USD", AssetType.CRYPTO),
)

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("tradepulse", Context.MODE_PRIVATE)

    fun settings(): Settings = sp.getString("settings", null)
        ?.let { runCatching { AppJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()

    fun saveSettings(s: Settings) = sp.edit().putString("settings", AppJson.encodeToString(s)).apply()

    fun watchlist(): List<Asset> = sp.getString("watchlist", null)
        ?.let { runCatching { AppJson.decodeFromString<List<Asset>>(it) }.getOrNull() } ?: DEFAULT_WATCHLIST

    fun saveWatchlist(list: List<Asset>) = sp.edit().putString("watchlist", AppJson.encodeToString(list)).apply()

    var disclaimerAccepted: Boolean
        get() = sp.getBoolean("disclaimer_v1", false)
        set(v) = sp.edit().putBoolean("disclaimer_v1", v).apply()
}

private fun File.writeAtomically(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        writeText(text); tmp.delete()
    }
}

/** Latest analysis results, persisted so the app opens instantly and the worker can diff. */
object ResultStore {
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()
    private var file: File? = null

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "snapshot.json")
        file = f
        if (f.exists()) runCatching { _snapshot.value = AppJson.decodeFromString<Snapshot>(f.readText()) }
    }

    @Synchronized
    fun save(s: Snapshot) {
        _snapshot.value = s
        runCatching { file?.writeAtomically(AppJson.encodeToString(s)) }
    }

    fun removeSymbol(symbol: String) {
        val s = _snapshot.value
        save(s.copy(results = s.results.filterNot { it.asset.symbol == symbol }))
    }
}

/** Paper-trading journal that tracks how every Buy/Sell signal actually performed. */
object JournalStore {
    private val _entries = MutableStateFlow<List<JournalEntry>>(emptyList())
    val entries: StateFlow<List<JournalEntry>> = _entries.asStateFlow()
    private var file: File? = null
    private const val MAX = 300

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "journal.json")
        file = f
        if (f.exists()) runCatching { _entries.value = AppJson.decodeFromString<List<JournalEntry>>(f.readText()) }
    }

    @Synchronized
    private fun save(list: List<JournalEntry>) {
        _entries.value = list
        runCatching { file?.writeAtomically(AppJson.encodeToString(list)) }
    }

    fun clear() = save(emptyList())

    /** Opens an entry on each new Buy/Sell signal and closes it when the signal flips or goes neutral. */
    @Synchronized
    fun update(results: List<AnalysisResult>, nowMs: Long) {
        val list = _entries.value.toMutableList()
        for (r in results) {
            val openIdx = list.indexOfFirst { it.symbol == r.asset.symbol && it.isOpen }
            if (openIdx >= 0 && list[openIdx].signal.direction != r.signal.direction) {
                list[openIdx] = list[openIdx].copy(exitPrice = r.price, exitTime = nowMs)
            }
            val stillOpen = list.any { it.symbol == r.asset.symbol && it.isOpen }
            if (r.signal != Signal.HOLD && !stillOpen) {
                list.add(
                    0,
                    JournalEntry(
                        id = UUID.randomUUID().toString(),
                        symbol = r.asset.symbol,
                        name = r.asset.name,
                        type = r.asset.type,
                        signal = r.signal,
                        confidence = r.confidence,
                        entryPrice = r.price,
                        entryTime = nowMs,
                    )
                )
            }
        }
        save(list.take(MAX))
    }
}
