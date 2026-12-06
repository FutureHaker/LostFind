package com.lostfind.mobile

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class Place(val label: String, val lat: Double, val lon: Double)
internal data class Forecast(val temperature: Double, val code: String)
private data class CachedForecast(val forecast: Forecast, val until: Long)

internal object LocationServices {
    private val forecasts = mutableMapOf<String, CachedForecast>()

    suspend fun find(query: String, lang: String): List<Place> = withContext(Dispatchers.IO) {
        val endpoint = "https://geocoding-api.open-meteo.com/v1/search"
        val response = read("$endpoint?name=${Uri.encode(query)}&language=$lang&countryCode=TR&count=7")
        val results = response.optJSONArray("results")
        List(results?.length() ?: 0) { i ->
            val item = checkNotNull(results).getJSONObject(i)
            val label = listOf(item.optString("name"), item.optString("admin1"), item.optString("country"))
                .filter(String::isNotBlank).distinct().joinToString(", ")
            Place(label, item.getDouble("latitude"), item.getDouble("longitude"))
        }
    }

    suspend fun forecast(place: Place): Forecast = withContext(Dispatchers.IO) {
        val lat = String.format(Locale.US, "%.4f", place.lat)
        val lon = String.format(Locale.US, "%.4f", place.lon)
        val key = "$lat,$lon"
        synchronized(forecasts) { forecasts[key] }?.let {
            if (it.until > System.currentTimeMillis()) return@withContext it.forecast
        }
        val response = read("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$lat&lon=$lon")
        val data = response.getJSONObject("properties").getJSONArray("timeseries")
            .getJSONObject(0).getJSONObject("data")
        val temp = data.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")
        val code = data.optJSONObject("next_1_hours")?.optJSONObject("summary")?.optString("symbol_code").orEmpty()
        Forecast(temp, code).also {
            synchronized(forecasts) { forecasts[key] = CachedForecast(it, System.currentTimeMillis() + 10_800_000L) }
        }
    }

    private fun read(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        val contact = BuildConfig.MET_CONTACT.trim()
        connection.setRequestProperty("User-Agent", "LostFind-TBL223/1.0 " + contact)
        return try {
            check(connection.responseCode in 200..299)
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }
}
