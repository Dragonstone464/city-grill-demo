package com.tradepulse.app.data

import android.content.Context
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Candle
import com.tradepulse.app.model.Quote
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun JSONObject.optNum(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key).takeIf { !it.isNaN() } else null

/** Every common stock listed on NYSE, NYSE American, NYSE Arca and Nasdaq (official Nasdaq Trader symbol directory). */
object Universe {
    class Entry(val symbol: String, val name: String, val exchange: String, val etf: Boolean)

    private const val NASDAQ = "https://www.nasdaqtrader.com/dynamic/SymDir/nasdaqlisted.txt"
    private const val OTHER = "https://www.nasdaqtrader.com/dynamic/SymDir/otherlisted.txt"
    private const val MAX_AGE_MS = 20L * 3600 * 1000

    private val junkName = Regex(
        "(?i)\\b(warrants?|rights?|units?|preferred|preference|depositary shares? representing|notes? due|debentures?|" +
            "subordinated|perpetual|trust preferred|when issued|%)\\b|\\bwt\\b"
    )

    @Volatile private var cache: List<Entry>? = null

    fun load(context: Context): List<Entry> {
        cache?.let { return it }
        val dir = context.applicationContext.filesDir
        val fN = File(dir, "nasdaqlisted.txt")
        val fO = File(dir, "otherlisted.txt")
        val fresh = fN.exists() && fO.exists() && System.currentTimeMillis() - fN.lastModified() < MAX_AGE_MS
        if (!fresh) {
            try {
                val n = Http.get(NASDAQ)
                val o = Http.get(OTHER)
                if (n.length > 10_000 && o.length > 10_000) {
                    fN.writeText(n); fO.writeText(o)
                }
            } catch (e: Exception) {
                if (!fN.exists() || !fO.exists()) throw IOException("Could not download the NYSE/Nasdaq symbol list: ${e.message}")
            }
        }
        val list = parse(fN.readText(), fO.readText())
        cache = list
        return list
    }

    fun parse(nasdaqListed: String, otherListed: String): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        nasdaqListed.lineSequence().drop(1).forEach { line ->
            val p = line.split('|')
            if (p.size < 8 || line.startsWith("File Creation")) return@forEach
            // Symbol|Security Name|Market Category|Test Issue|Financial Status|Round Lot Size|ETF|NextShares
            if (p[3] != "N") return@forEach
            add(out, p[0], p[1], "NASDAQ", p[6] == "Y")
        }
        otherListed.lineSequence().drop(1).forEach { line ->
            val p = line.split('|')
            if (p.size < 8 || line.startsWith("File Creation")) return@forEach
            // ACT Symbol|Security Name|Exchange|CQS Symbol|ETF|Round Lot Size|Test Issue|NASDAQ Symbol
            if (p[6] != "N") return@forEach
            val ex = when (p[2]) {
                "N" -> "NYSE"; "A" -> "NYSE American"; "P" -> "NYSE Arca"; else -> return@forEach
            }
            add(out, p[0], p[1], ex, p[4] == "Y")
        }
        return out.values.toList()
    }

    private fun add(out: MutableMap<String, Entry>, rawSymbol: String, name: String, exchange: String, etf: Boolean) {
        val s = rawSymbol.trim()
        if (s.isEmpty() || s.contains('$') || s.contains('^') || s.contains('=')) return
        if (!etf && junkName.containsMatchIn(name)) return
        val yahoo = s.replace('.', '-')
        out[yahoo] = Entry(yahoo, cleanName(name), exchange, etf)
    }

    private fun cleanName(n: String): String =
        n.replace(Regex("\\s*-?\\s*(Class [A-Z] )?(Common Stock|Ordinary Shares|Common Shares|American Depositary Shares).*$", RegexOption.IGNORE_CASE), "")
            .trim().ifEmpty { n.trim() }
}

/** Yahoo Finance access: session cookie + crumb, batch quotes and 1-minute charts. */
object Yahoo {
    @Volatile private var crumb: String? = null
    private val hosts = listOf("query2", "query1")

    @Synchronized
    private fun crumb(refresh: Boolean = false): String {
        if (!refresh) crumb?.let { return it }
        Http.clearCookies()
        runCatching { Http.get("https://fc.yahoo.com", allowError = true) }
        var last: Exception? = null
        for (h in hosts) {
            try {
                val c = Http.get("https://$h.finance.yahoo.com/v1/test/getcrumb").trim()
                if (c.isNotEmpty() && !c.startsWith("{") && c.length < 40) {
                    crumb = c; return c
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw IOException("Yahoo login failed: ${last?.message ?: "no crumb"}")
    }

    /** Batch quotes, up to ~1000 symbols per request. */
    fun quotes(symbols: List<String>, etfs: Set<String> = emptySet(), names: Map<String, String> = emptyMap()): List<Quote> {
        if (symbols.isEmpty()) return emptyList()
        var lastErr: Exception? = null
        for (attempt in 0..1) {
            val c = crumb(refresh = attempt > 0)
            for (h in hosts) {
                try {
                    val url = "https://$h.finance.yahoo.com/v7/finance/quote?crumb=${enc(c)}&symbols=${symbols.joinToString(",") { enc(it) }}"
                    return parseQuotes(Http.get(url), names)
                } catch (e: HttpException) {
                    lastErr = e
                    if (e.code == 401 || e.code == 403) break // refresh crumb
                } catch (e: Exception) {
                    lastErr = e
                }
            }
        }
        throw lastErr ?: IOException("Quote request failed")
    }

    private fun parseQuotes(body: String, names: Map<String, String>): List<Quote> {
        val arr = JSONObject(body).getJSONObject("quoteResponse").optJSONArray("result") ?: return emptyList()
        val out = ArrayList<Quote>(arr.length())
        for (i in 0 until arr.length()) {
            val q = arr.optJSONObject(i) ?: continue
            val symbol = q.optString("symbol")
            val price = q.optNum("regularMarketPrice") ?: continue
            if (symbol.isEmpty() || price <= 0) continue
            val vol = q.optNum("regularMarketVolume") ?: 0.0
            val earnings = q.optNum("earningsTimestamp")?.toLong()
            out += Quote(
                symbol = symbol,
                name = q.optString("shortName").ifBlank { q.optString("longName") }.ifBlank { names[symbol] ?: symbol }
                    .replace(Regex("\\s+"), " ").trim(),
                type = if (q.optString("quoteType") == "CRYPTOCURRENCY") AssetType.CRYPTO else AssetType.STOCK,
                price = price,
                changePct = q.optNum("regularMarketChangePercent") ?: 0.0,
                volume = vol,
                avgVolume = q.optNum("averageDailyVolume10Day") ?: q.optNum("averageDailyVolume3Month") ?: 0.0,
                dollarVolume = price * vol,
                bid = q.optNum("bid") ?: 0.0,
                ask = q.optNum("ask") ?: 0.0,
                marketCap = q.optNum("marketCap") ?: 0.0,
                exchange = q.optString("fullExchangeName"),
                prevClose = q.optNum("regularMarketPreviousClose") ?: 0.0,
                dayHigh = q.optNum("regularMarketDayHigh") ?: 0.0,
                dayLow = q.optNum("regularMarketDayLow") ?: 0.0,
                trailingPE = q.optNum("trailingPE"),
                forwardPE = q.optNum("forwardPE"),
                eps = q.optNum("epsTrailingTwelveMonths"),
                analystRating = q.optString("averageAnalystRating").ifBlank { null },
                earningsTime = earnings,
                fiftyTwoWeekHigh = q.optNum("fiftyTwoWeekHigh"),
                fiftyTwoWeekLow = q.optNum("fiftyTwoWeekLow"),
                fiftyDayAvg = q.optNum("fiftyDayAverage"),
                twoHundredDayAvg = q.optNum("twoHundredDayAverage"),
            )
        }
        return out
    }

    /** 1-minute bars. With [sinceSec] only bars from that time on are requested (incremental update). */
    fun minuteBars(symbol: String, sinceSec: Long?): List<Candle> {
        val now = System.currentTimeMillis() / 1000
        val range = if (sinceSec == null) "range=5d" else "period1=${sinceSec}&period2=${now + 60}"
        var last: Exception? = null
        for (h in hosts) {
            try {
                val url = "https://$h.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?$range&interval=1m&includePrePost=false"
                return parseChart(Http.get(url))
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("No bars for $symbol")
    }

    private fun parseChart(body: String): List<Candle> {
        val root = JSONObject(body).getJSONObject("chart")
        val result = root.optJSONArray("result")?.optJSONObject(0)
            ?: throw IOException(root.optJSONObject("error")?.optString("description") ?: "No data")
        val ts = result.optJSONArray("timestamp") ?: return emptyList()
        val quote = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
        val o = quote.optJSONArray("open") ?: JSONArray()
        val h = quote.optJSONArray("high") ?: JSONArray()
        val l = quote.optJSONArray("low") ?: JSONArray()
        val c = quote.optJSONArray("close") ?: JSONArray()
        val v = quote.optJSONArray("volume") ?: JSONArray()
        val out = ArrayList<Candle>(ts.length())
        for (i in 0 until ts.length()) {
            if (i >= c.length() || o.isNull(i) || h.isNull(i) || l.isNull(i) || c.isNull(i)) continue
            val close = c.getDouble(i)
            if (close.isNaN() || close <= 0) continue
            out += Candle(ts.getLong(i), o.getDouble(i), h.getDouble(i), l.getDouble(i), close,
                if (i < v.length() && !v.isNull(i)) v.getDouble(i) else 0.0)
        }
        return out
    }

    /** Symbol search for the pinned list. */
    fun search(query: String): List<Asset> {
        if (query.isBlank()) return emptyList()
        val url = "https://query2.finance.yahoo.com/v1/finance/search?q=${enc(query.trim())}&quotesCount=12&newsCount=0"
        val quotes = JSONObject(Http.get(url)).optJSONArray("quotes") ?: return emptyList()
        val out = mutableListOf<Asset>()
        for (i in 0 until quotes.length()) {
            val q = quotes.optJSONObject(i) ?: continue
            val symbol = q.optString("symbol")
            if (symbol.isBlank()) continue
            val type = when (q.optString("quoteType")) {
                "CRYPTOCURRENCY" -> AssetType.CRYPTO
                "EQUITY", "ETF" -> AssetType.STOCK
                else -> continue
            }
            if (type == AssetType.STOCK && symbol.contains('.')) continue // foreign listings
            if (type == AssetType.CRYPTO && !symbol.endsWith("-USD")) continue
            val name = q.optString("shortname").ifBlank { q.optString("longname") }.ifBlank { symbol }
                .trim().replace(Regex("\\s+"), " ")
            out += Asset(symbol, name, type)
        }
        return out
    }
}

/** Nasdaq.com screener: whole US market in one request. Used when Yahoo quotes are unavailable. */
object NasdaqScreener {
    fun all(): List<Quote> {
        val body = Http.get(
            "https://api.nasdaq.com/api/screener/stocks?tableonly=true&limit=10000&download=true",
            headers = mapOf("Origin" to "https://www.nasdaq.com", "Referer" to "https://www.nasdaq.com/"),
        )
        val rows = JSONObject(body).getJSONObject("data").getJSONArray("rows")
        fun num(s: String) = s.replace("$", "").replace(",", "").replace("%", "").trim().toDoubleOrNull()
        val out = ArrayList<Quote>(rows.length())
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val price = num(r.optString("lastsale")) ?: continue
            val vol = num(r.optString("volume")) ?: 0.0
            out += Quote(
                symbol = r.optString("symbol").trim().replace('/', '-').replace('.', '-'),
                name = r.optString("name"),
                type = AssetType.STOCK,
                price = price,
                changePct = num(r.optString("pctchange")) ?: 0.0,
                volume = vol,
                dollarVolume = price * vol,
                marketCap = num(r.optString("marketCap")) ?: 0.0,
            )
        }
        return out
    }
}

/** Binance public API: whole crypto market snapshot and 1-minute klines. */
object Binance {
    private val hosts = listOf("api.binance.com", "api.binance.us")
    @Volatile private var workingHost: String? = null

    private val stable = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "BUSD", "USDP", "USD1", "PYUSD", "EUR", "EURI", "AEUR", "XUSD", "USDE", "RLUSD")

    /** Pairs quoted in other stablecoins (e.g. ONEBUSD) must not be mistaken for USD pairs. */
    private val otherQuotes = listOf("BUSD", "TUSD", "FDUSD", "USDC", "USDP", "DAI")

    private fun <T> withHost(block: (String) -> T): T {
        var last: Exception? = null
        for (h in listOfNotNull(workingHost) + hosts.filter { it != workingHost }) {
            try {
                val r = block(h); workingHost = h; return r
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("Binance unavailable")
    }

    fun snapshot(): List<Quote> = withHost { host ->
        val arr = JSONArray(Http.get("https://$host/api/v3/ticker/24hr"))
        val out = mutableMapOf<String, Quote>()
        for (i in 0 until arr.length()) {
            val t = arr.getJSONObject(i)
            val pair = t.optString("symbol")
            if (otherQuotes.any { pair.endsWith(it) }) continue
            val quote = listOf("USDT", "USD").firstOrNull { pair.endsWith(it) } ?: continue
            val base = pair.removeSuffix(quote)
            if (base.isEmpty() || base in stable || base.endsWith("UP") || base.endsWith("DOWN") ||
                base.endsWith("BULL") || base.endsWith("BEAR")
            ) continue
            val price = t.optString("lastPrice").toDoubleOrNull() ?: continue
            if (price <= 0) continue
            val qv = t.optString("quoteVolume").toDoubleOrNull() ?: 0.0
            val symbol = "$base-USD"
            val existing = out[symbol]
            if (existing != null && existing.dollarVolume >= qv) continue
            val bid = t.optString("bidPrice").toDoubleOrNull() ?: 0.0
            val ask = t.optString("askPrice").toDoubleOrNull() ?: 0.0
            out[symbol] = Quote(
                symbol = symbol,
                name = base,
                type = AssetType.CRYPTO,
                price = price,
                changePct = t.optString("priceChangePercent").toDoubleOrNull() ?: 0.0,
                volume = t.optString("volume").toDoubleOrNull() ?: 0.0,
                dollarVolume = qv,
                bid = bid,
                ask = ask,
                prevClose = t.optString("prevClosePrice").toDoubleOrNull() ?: 0.0,
                dayHigh = t.optString("highPrice").toDoubleOrNull() ?: 0.0,
                dayLow = t.optString("lowPrice").toDoubleOrNull() ?: 0.0,
                exchange = if (host.endsWith(".us")) "Binance.US" else "Binance",
                pair = pair,
            )
        }
        out.values.toList()
    }

    fun minuteBars(pair: String, sinceSec: Long?): List<Candle> = withHost { host ->
        val start = sinceSec?.let { "&startTime=${it * 1000}" } ?: ""
        val arr = JSONArray(Http.get("https://$host/api/v3/klines?symbol=$pair&interval=1m&limit=1000$start"))
        (0 until arr.length()).map { i ->
            val k = arr.getJSONArray(i)
            Candle(k.getLong(0) / 1000, k.getString(1).toDouble(), k.getString(2).toDouble(),
                k.getString(3).toDouble(), k.getString(4).toDouble(), k.getString(5).toDouble())
        }
    }
}

/** In-memory 1-minute bar cache with incremental updates. Only completed bars are returned. */
object BarCache {
    private val bars = ConcurrentHashMap<String, List<Candle>>()
    private val lastUsed = ConcurrentHashMap<String, Long>()
    private const val MAX_BARS = 2400

    fun get(symbol: String): List<Candle> = bars[symbol] ?: emptyList()

    /** Updates bars for [q] and returns the completed bars. */
    fun update(q: Quote, nowSec: Long): List<Candle> {
        lastUsed[q.symbol] = nowSec
        val have = bars[q.symbol]
        val since = have?.lastOrNull()?.time?.minus(120)
        val fresh = if (q.type == AssetType.CRYPTO && q.pair != null) Binance.minuteBars(q.pair, since)
        else Yahoo.minuteBars(q.symbol, since)
        val merged = if (have == null || since == null) fresh else {
            val firstNew = fresh.firstOrNull()?.time ?: Long.MAX_VALUE
            have.filter { it.time < firstNew } + fresh
        }
        val trimmed = if (merged.size > MAX_BARS) merged.takeLast(MAX_BARS) else merged
        bars[q.symbol] = trimmed
        return completed(trimmed, nowSec)
    }

    fun completed(list: List<Candle>, nowSec: Long): List<Candle> =
        if (list.isNotEmpty() && list.last().time + 60 > nowSec) list.dropLast(1) else list

    fun evictOlderThan(sec: Long) {
        val cutoff = System.currentTimeMillis() / 1000 - sec
        lastUsed.filterValues { it < cutoff }.keys.forEach { bars.remove(it); lastUsed.remove(it) }
    }

    fun all(): Map<String, List<Candle>> = bars
}
