package com.tradepulse.app.data

import android.util.Xml
import com.tradepulse.app.analysis.Sentiment
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.NewsItem
import org.xmlpull.v1.XmlPullParser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/** Headlines from Yahoo Finance and Google News RSS feeds, scored for sentiment on-device. */
object NewsRepository {

    private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<NewsItem>>>()

    /** News with a per-symbol cache so the 1-minute scanner doesn't refetch feeds every cycle. */
    fun cached(asset: Asset, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): List<NewsItem> {
        cache[asset.symbol]?.let { (t, list) -> if (nowMs - t < maxAgeMs) return list }
        val list = runCatching { fetch(asset, nowMs) }.getOrElse { cache[asset.symbol]?.second ?: emptyList() }
        cache[asset.symbol] = nowMs to list
        return list
    }

    fun fetch(asset: Asset, nowMs: Long = System.currentTimeMillis()): List<NewsItem> {
        val items = mutableListOf<NewsItem>()
        if (asset.type == AssetType.STOCK) {
            runCatching {
                val url = "https://feeds.finance.yahoo.com/rss/2.0/headline?s=${enc(asset.symbol)}&region=US&lang=en-US"
                items += parseRss(Http.get(url), "Yahoo Finance")
            }
        }
        val query = if (asset.type == AssetType.CRYPTO) {
            "${asset.name.removeSuffix(" USD").trim()} crypto ${asset.displaySymbol}"
        } else {
            "${asset.symbol} stock"
        }
        runCatching {
            val url = "https://news.google.com/rss/search?q=${enc(query)}+when:3d&hl=en-US&gl=US&ceid=US:en"
            items += parseRss(Http.get(url), "Google News")
        }
        val seen = HashSet<String>()
        return items
            .filter { nowMs - it.publishedAt in 0..MAX_AGE_MS }
            .sortedByDescending { it.publishedAt }
            .filter { seen.add(it.title.lowercase().filter(Char::isLetterOrDigit).take(50)) }
            .take(25)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss z",
    )

    private fun parseDate(s: String): Long {
        for (f in dateFormats) {
            try {
                return SimpleDateFormat(f, Locale.US).parse(s.trim())?.time ?: continue
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private fun parseRss(xml: String, defaultSource: String): List<NewsItem> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(xml.reader())
        val out = mutableListOf<NewsItem>()
        var inItem = false
        var title = ""
        var link = ""
        var date = ""
        var source = ""
        var tag: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "item") {
                        inItem = true; title = ""; link = ""; date = ""; source = ""
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inItem) {
                    val t = parser.text ?: ""
                    when (tag) {
                        "title" -> title += t
                        "link" -> link += t
                        "pubDate" -> date += t
                        "source" -> source += t
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        inItem = false
                        var cleanTitle = title.trim()
                        var src = source.trim()
                        // Google News titles end with " - Publisher"
                        val dash = cleanTitle.lastIndexOf(" - ")
                        if (defaultSource == "Google News" && dash > 20) {
                            if (src.isBlank()) src = cleanTitle.substring(dash + 3).trim()
                            cleanTitle = cleanTitle.substring(0, dash).trim()
                        }
                        if (cleanTitle.isNotBlank()) {
                            out += NewsItem(
                                title = cleanTitle,
                                link = link.trim(),
                                source = src.ifBlank { defaultSource },
                                publishedAt = parseDate(date),
                                sentiment = Sentiment.score(cleanTitle),
                            )
                        }
                    }
                    tag = null
                }
            }
            event = parser.next()
        }
        return out
    }
}
