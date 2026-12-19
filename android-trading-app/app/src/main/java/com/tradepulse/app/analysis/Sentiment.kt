package com.tradepulse.app.analysis

import com.tradepulse.app.model.NewsItem
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight finance-specific headline sentiment, inspired by the Loughran–McDonald
 * financial word lists. Runs fully on-device (no API key).
 */
object Sentiment {

    private val positivePhrases = mapOf(
        "beats estimates" to 2.0, "beat estimates" to 2.0, "tops estimates" to 2.0, "beats expectations" to 2.0,
        "better than expected" to 2.0, "raises guidance" to 2.0, "raised guidance" to 2.0, "raises outlook" to 2.0,
        "record revenue" to 2.0, "record profit" to 2.0, "all-time high" to 1.5, "record high" to 1.5,
        "price target raised" to 1.5, "raises price target" to 1.5, "upgraded to buy" to 2.0, "strong buy" to 1.5,
        "share buyback" to 1.5, "stock buyback" to 1.5, "buyback program" to 1.5, "dividend increase" to 1.5,
        "etf approval" to 2.0, "etf approved" to 2.0, "inflows" to 1.0, "short squeeze" to 1.0,
        "fda approval" to 2.0, "wins contract" to 1.5, "strategic partnership" to 1.5,
    )

    private val negativePhrases = mapOf(
        "misses estimates" to 2.0, "missed estimates" to 2.0, "misses expectations" to 2.0, "worse than expected" to 2.0,
        "cuts guidance" to 2.0, "cut guidance" to 2.0, "lowers guidance" to 2.0, "lowers outlook" to 2.0,
        "price target cut" to 1.5, "lowers price target" to 1.5, "downgraded to sell" to 2.0,
        "sec investigation" to 2.0, "class action" to 1.5, "files for bankruptcy" to 3.0, "chapter 11" to 3.0,
        "data breach" to 2.0, "profit warning" to 2.0, "going concern" to 2.5, "outflows" to 1.0,
        "delisted" to 2.0, "accounting irregularities" to 2.5, "guidance cut" to 2.0,
    )

    private val positiveWords = setOf(
        "surge", "surges", "surged", "soar", "soars", "soared", "soaring", "jump", "jumps", "jumped", "rally", "rallies",
        "rallied", "gain", "gains", "gained", "beat", "beats", "upgrade", "upgrades", "upgraded", "bullish", "outperform",
        "outperforms", "growth", "profit", "profits", "profitable", "record", "strong", "stronger", "boost", "boosts",
        "rebound", "rebounds", "climb", "climbs", "climbed", "breakout", "optimistic", "approval", "approves", "approved",
        "wins", "expands", "expansion", "buyback", "innovative", "partnership", "adoption", "accumulate", "accumulating",
        "higher", "rise", "rises", "rising", "rose", "positive", "exceeds", "tops", "recover", "recovers", "recovery",
        "skyrockets", "upbeat", "robust", "milestone", "launches", "breakthrough", "overweight",
    )

    private val negativeWords = setOf(
        "plunge", "plunges", "plunged", "crash", "crashes", "crashed", "drop", "drops", "dropped", "fall", "falls", "fell",
        "falling", "slump", "slumps", "tumble", "tumbles", "tumbled", "sink", "sinks", "sank", "miss", "misses", "missed",
        "downgrade", "downgrades", "downgraded", "bearish", "underperform", "loss", "losses", "weak", "weaker", "weakness",
        "lawsuit", "sued", "probe", "investigation", "fraud", "recall", "layoffs", "layoff", "bankruptcy", "default",
        "hack", "hacked", "exploit", "exploited", "ban", "bans", "banned", "fined", "warning", "warns", "decline",
        "declines", "declined", "lower", "slowdown", "recession", "fears", "fear", "concern", "concerns", "selloff",
        "sell-off", "dump", "dumps", "scandal", "delay", "delays", "halt", "halts", "halted", "negative", "uncertainty",
        "tariff", "tariffs", "resigns", "outage", "liquidation", "liquidations", "underweight", "slashes", "plummets",
    )

    private val negators = setOf(
        "not", "no", "never", "without", "fails", "failed", "didn't", "doesn't", "isn't", "won't", "unlikely", "despite",
    )

    private val tokenRegex = Regex("[^a-z'\\-]+")

    /** Sentiment of one headline in [-1, 1]. */
    fun score(text: String): Double {
        var t = " " + text.lowercase() + " "
        var pos = 0.0
        var neg = 0.0
        for ((p, w) in positivePhrases) if (t.contains(p)) {
            pos += w; t = t.replace(p, " ")
        }
        for ((p, w) in negativePhrases) if (t.contains(p)) {
            neg += w; t = t.replace(p, " ")
        }
        val tokens = t.split(tokenRegex).filter { it.isNotBlank() }
        for ((idx, tok) in tokens.withIndex()) {
            val negated = (max(0, idx - 2) until idx).any { tokens[it] in negators }
            if (tok in positiveWords) {
                if (negated) neg += 1.0 else pos += 1.0
            } else if (tok in negativeWords) {
                if (negated) pos += 0.5 else neg += 1.0
            }
        }
        if (pos + neg == 0.0) return 0.0
        return ((pos - neg) / (pos + neg + 1.0)).coerceIn(-1.0, 1.0)
    }

    class Aggregate(val score: Double, val count: Int, val positive: Int, val negative: Int)

    /** Recency-weighted average sentiment, damped when there are few articles. */
    fun aggregate(items: List<NewsItem>, nowMs: Long): Aggregate {
        if (items.isEmpty()) return Aggregate(0.0, 0, 0, 0)
        var sw = 0.0
        var sum = 0.0
        for (it in items) {
            val ageH = max(0.0, (nowMs - it.publishedAt) / 3_600_000.0)
            val w = exp(-ageH / 36.0)
            sw += w
            sum += w * it.sentiment
        }
        val avg = if (sw > 0) sum / sw else 0.0
        val damp = min(1.0, items.size / 4.0)
        // headline sentiment is noisy: amplify a bit so clearly positive news can matter, then clamp
        val score = (avg * 1.6 * damp).coerceIn(-1.0, 1.0)
        return Aggregate(score, items.size, items.count { it.sentiment > 0.15 }, items.count { it.sentiment < -0.15 })
    }
}
