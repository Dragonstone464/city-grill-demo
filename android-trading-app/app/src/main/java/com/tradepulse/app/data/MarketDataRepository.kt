package com.tradepulse.app.data

import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.Candle
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Free, key-less market data: Yahoo Finance chart API (stocks, ETFs, crypto),
 * with Binance public klines as a fallback for crypto.
 */
object MarketDataRepository {

    class Chart(val candles: List<Candle>, val currency: String, val name: String?, val price: Double?)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun daily(asset: Asset): Chart = fetch(asset, range = "1y", interval = "1d", binanceInterval = "1d", binanceLimit = 365)

    fun intraday(asset: Asset): Chart = fetch(asset, range = "5d", interval = "5m", binanceInterval = "5m", binanceLimit = 1000)

    private fun fetch(asset: Asset, range: String, interval: String, binanceInterval: String, binanceLimit: Int): Chart {
        val errors = mutableListOf<String>()
        for (host in listOf("query1", "query2")) {
            try {
                val chart = yahoo(host, asset.symbol, range, interval)
                if (chart.candles.isNotEmpty()) return chart
            } catch (e: Exception) {
                errors += "Yahoo: ${e.message}"
            }
        }
        if (asset.type == AssetType.CRYPTO) {
            for (host in listOf("api.binance.com", "api.binance.us")) {
                try {
                    return binance(host, asset.symbol, binanceInterval, binanceLimit)
                } catch (e: Exception) {
                    errors += "Binance: ${e.message}"
                }
            }
        }
        throw IOException(errors.distinct().joinToString("; ").ifBlank { "No data for ${asset.symbol}" })
    }

    private fun yahoo(host: String, symbol: String, range: String, interval: String): Chart {
        val url = "https://$host.finance.yahoo.com/v8/finance/chart/${enc(symbol)}?range=$range&interval=$interval&includePrePost=false"
        val root = JSONObject(Http.get(url)).getJSONObject("chart")
        val result = root.optJSONArray("result")?.optJSONObject(0)
            ?: throw IOException(root.optJSONObject("error")?.optString("description") ?: "No data")
        val meta = result.getJSONObject("meta")
        val ts = result.optJSONArray("timestamp") ?: JSONArray()
        val quote = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
        val o = quote.optJSONArray("open") ?: JSONArray()
        val h = quote.optJSONArray("high") ?: JSONArray()
        val l = quote.optJSONArray("low") ?: JSONArray()
        val c = quote.optJSONArray("close") ?: JSONArray()
        val v = quote.optJSONArray("volume") ?: JSONArray()
        val candles = ArrayList<Candle>(ts.length())
        for (i in 0 until ts.length()) {
            if (i >= c.length() || o.isNull(i) || h.isNull(i) || l.isNull(i) || c.isNull(i)) continue
            val close = c.getDouble(i)
            if (close.isNaN() || close <= 0) continue
            candles += Candle(
                time = ts.getLong(i),
                open = o.getDouble(i),
                high = h.getDouble(i),
                low = l.getDouble(i),
                close = close,
                volume = if (i < v.length() && !v.isNull(i)) v.getDouble(i) else 0.0,
            )
        }
        val name = meta.optString("longName").ifBlank { meta.optString("shortName") }.ifBlank { null }
        val price = meta.optDouble("regularMarketPrice").takeIf { !it.isNaN() && it > 0 }
        return Chart(candles, meta.optString("currency").ifBlank { "USD" }, name, price)
    }

    private fun binance(host: String, symbol: String, interval: String, limit: Int): Chart {
        val pair = symbol.substringBefore("-").uppercase() + "USDT"
        val arr = JSONArray(Http.get("https://$host/api/v3/klines?symbol=$pair&interval=$interval&limit=$limit"))
        val candles = (0 until arr.length()).map { i ->
            val k = arr.getJSONArray(i)
            Candle(
                time = k.getLong(0) / 1000,
                open = k.getString(1).toDouble(),
                high = k.getString(2).toDouble(),
                low = k.getString(3).toDouble(),
                close = k.getString(4).toDouble(),
                volume = k.getString(5).toDouble(),
            )
        }
        if (candles.isEmpty()) throw IOException("No Binance data for $pair")
        return Chart(candles, "USD", null, candles.last().close)
    }

    /** Symbol search for the watchlist screen. */
    fun search(query: String): List<Asset> {
        if (query.isBlank()) return emptyList()
        val url = "https://query1.finance.yahoo.com/v1/finance/search?q=${enc(query.trim())}&quotesCount=12&newsCount=0"
        val quotes = JSONObject(Http.get(url)).optJSONArray("quotes") ?: return emptyList()
        val out = mutableListOf<Asset>()
        for (i in 0 until quotes.length()) {
            val q = quotes.optJSONObject(i) ?: continue
            val symbol = q.optString("symbol")
            if (symbol.isBlank()) continue
            val type = when (q.optString("quoteType")) {
                "CRYPTOCURRENCY" -> AssetType.CRYPTO
                "EQUITY", "ETF", "INDEX", "MUTUALFUND" -> AssetType.STOCK
                else -> continue
            }
            val name = q.optString("shortname").ifBlank { q.optString("longname") }.ifBlank { symbol }.trim().replace(Regex("\\s+"), " ")
            out += Asset(symbol, name, type)
        }
        return out
    }
}
