package com.prep.app.data

import android.content.Context
import com.prep.app.logic.PollenDay
import com.prep.app.logic.PollenParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * Pollen, from Google's Pollen API, cached in `cache/prep/pollen.json`.
 *
 * The forecast changes once a day, so it is fetched at most every [MAX_AGE_MS] for a given place and
 * served from the cache otherwise — including when the network or the key is missing, so a card
 * that showed pollen this morning still shows it on the subway. The cache lives in `cache/` because
 * it is regenerable by definition and the archive leaves that directory out.
 */
class PollenRepository(context: Context, private val key: PollenKey) {

    enum class Status { NO_KEY, OK, FAILED }

    data class Result(val days: List<PollenDay>, val status: Status, val message: String? = null) {
        fun forDate(date: LocalDate): PollenDay? = days.firstOrNull { it.date == date }
    }

    private val cacheFile = File(File(context.applicationContext.cacheDir, "prep"), "pollen.json")

    suspend fun load(latitude: Double, longitude: Double, force: Boolean = false): Result = withContext(Dispatchers.IO) {
        val cached = readCache(latitude, longitude)
        val apiKey = key.read()
        if (apiKey == null) return@withContext Result(cached?.second.orEmpty(), Status.NO_KEY)
        if (!force && cached != null && System.currentTimeMillis() - cached.first < MAX_AGE_MS) {
            return@withContext Result(cached.second, Status.OK)
        }
        try {
            val body = get(url(apiKey, latitude, longitude))
            val days = PollenParser.parse(body)
            writeCache(latitude, longitude, body)
            Result(days, Status.OK)
        } catch (e: Exception) {
            Result(cached?.second.orEmpty(), Status.FAILED, e.message)
        }
    }

    private fun url(apiKey: String, lat: Double, lon: Double) = String.format(
        Locale.US,
        "https://pollen.googleapis.com/v1/forecast:lookup?key=%s&location.latitude=%.4f&location.longitude=%.4f&days=3&plantsDescription=false&languageCode=en",
        URLEncoder.encode(apiKey, "UTF-8"), lat, lon
    )

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                // Never echo the URL: it carries the key.
                throw IllegalStateException(
                    when (code) {
                        400, 403 -> "Google refused the pollen key ($code)"
                        429 -> "Pollen quota reached for today"
                        else -> "Pollen request failed ($code)"
                    }
                )
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** (fetchedAt, days) when the cache is for roughly this place (within ~5 km). */
    private fun readCache(lat: Double, lon: Double): Pair<Long, List<PollenDay>>? = runCatching {
        if (!cacheFile.exists()) return null
        val o = JSONObject(cacheFile.readText())
        if (abs(o.getDouble("lat") - lat) > 0.05 || abs(o.getDouble("lon") - lon) > 0.05) return null
        o.getLong("fetchedAt") to PollenParser.parse(o.getString("body"))
    }.getOrNull()

    private fun writeCache(lat: Double, lon: Double, body: String) {
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeText(
            JSONObject()
                .put("lat", lat).put("lon", lon)
                .put("fetchedAt", System.currentTimeMillis())
                .put("body", body)
                .toString()
        )
    }

    companion object {
        const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    }
}
