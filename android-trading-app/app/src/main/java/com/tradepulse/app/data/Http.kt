package com.tradepulse.app.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, message: String) : IOException(message)

object Http {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    /** Simple in-memory cookie store (Yahoo needs a session cookie for its quote API). */
    private object MemoryCookies : CookieJar {
        private val store = ConcurrentHashMap<String, Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { store[it.domain + "|" + it.name] = it }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            store.values.removeAll { it.expiresAt < now }
            return store.values.filter { it.matches(url) }
        }

        fun clear() = store.clear()
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .cookieJar(MemoryCookies)
        .build()

    fun clearCookies() = MemoryCookies.clear()

    /** Blocking GET; call from Dispatchers.IO. Responses are transparently gzip-decoded. */
    fun get(url: String, headers: Map<String, String> = emptyMap(), allowError: Boolean = false): String {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, application/xml, text/xml, text/plain, */*")
            .header("Accept-Language", "en-US,en;q=0.9")
        headers.forEach { (k, v) -> b.header(k, v) }
        val req = b.build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (!resp.isSuccessful && !allowError) throw HttpException(resp.code, "HTTP ${resp.code} from ${req.url.host}")
            return body
        }
    }
}
