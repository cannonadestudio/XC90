package pl.cannonade.volvoxc90

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class Place(val lat: Double, val lon: Double, val label: String)

object Places {
    /** Szukanie adresu / miejsca w OpenStreetMap (Nominatim). */
    suspend fun search(query: String): List<Place> = withContext(Dispatchers.IO) {
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=pl&q=" +
            URLEncoder.encode(query, "UTF-8")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "MojeXC90-Android/1.0 (github.com/cannonadestudio/XC90)")
            if (c.responseCode !in 200..299) throw ApiException(c.responseCode, "Wyszukiwanie niedostępne (${c.responseCode})")
            val arr = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Place(o.getString("lat").toDouble(), o.getString("lon").toDouble(), o.optString("display_name"))
            }
        } finally {
            c.disconnect()
        }
    }

    fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.6f,%.6f", lat, lon)

    /** Nawigacja w Google Maps (samochodem albo pieszo – np. do zaparkowanego auta). */
    fun navigate(ctx: Context, lat: Double, lon: Double, walking: Boolean = false) {
        val mode = if (walking) "w" else "d"
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${coords(lat, lon)}&mode=$mode"))
        try {
            ctx.startActivity(nav)
        } catch (_: ActivityNotFoundException) {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${coords(lat, lon)}?q=${coords(lat, lon)}")))
        }
    }

    /**
     * „Wyślij cel do auta”. Publiczne API Volvo nie ma polecenia wysłania celu do nawigacji,
     * więc cel jest przekazywany do aplikacji Volvo Cars (jej funkcja „Wyślij cel do auta”),
     * a gdy jej nie ma albo nie przyjmuje udostępnień – do zwykłego okna „Udostępnij”.
     */
    fun sendToCar(ctx: Context, place: Place) {
        val text = place.label.ifBlank { "Cel" } + "\nhttps://maps.google.com/?q=" + coords(place.lat, place.lon)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, place.label)
        }
        val volvo = Intent(send).setPackage(VOLVO_APP)
        try {
            ctx.startActivity(volvo)
        } catch (_: ActivityNotFoundException) {
            ctx.startActivity(Intent.createChooser(send, "Wyślij cel do…"))
        }
    }

    fun openVolvoApp(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(VOLVO_APP) ?: return false
        ctx.startActivity(i)
        return true
    }

    const val VOLVO_APP = "se.volvo.vcc"
}
