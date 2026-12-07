package pl.cannonade.volvoxc90

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val code: Int, message: String) : Exception(message)

data class Vehicle(val vin: String, val name: String)

data class CarStatus(
    val lock: String?,              // LOCKED / UNLOCKED
    val openDoors: List<String>,
    val openWindows: List<String>,
    val fuelLitres: Double?,
    val odometerKm: Double?,
    val problems: List<String>,     // dane, których nie udało się pobrać
    val fetchedAt: Long = System.currentTimeMillis(),
)

data class CarLocation(val lat: Double, val lon: Double, val heading: Double?, val time: String?)

data class CommandResult(val status: String, val message: String) {
    val ok get() = status in setOf("COMPLETED", "DELIVERED", "SUCCESS", "RUNNING", "WAITING")

    /** Opis wyniku po polsku. */
    val text: String
        get() = (when (status) {
            "COMPLETED", "SUCCESS" -> "Wykonano"
            "DELIVERED", "RUNNING", "WAITING" -> "Polecenie dotarło do auta"
            "REJECTED" -> "Auto odrzuciło polecenie"
            "TIMEOUT" -> "Auto nie odpowiedziało na czas"
            "CAR_OFFLINE", "CAR_IN_SLEEP_MODE" -> "Auto jest offline lub uśpione"
            "NOT_SUPPORTED", "NOT_ALLOWED_PRIVACY_ENABLED" -> "Auto nie obsługuje tego polecenia"
            else -> status
        }) + if (message.isNotBlank() && message != status) " – $message" else ""
}

/**
 * Oficjalne API Volvo Cars (developer.volvocars.com):
 * Connected Vehicle API v2 (stan auta, polecenia) i Location API v1 (pozycja).
 */
object VolvoApi {
    private const val CV = "https://api.volvocars.com/connected-vehicle/v2/vehicles"
    private const val LOC = "https://api.volvocars.com/location/v1/vehicles"

    suspend fun vehicles(ctx: Context): List<Vehicle> {
        val arr = call(ctx, "GET", CV).optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val vin = arr.getJSONObject(i).getString("vin")
            val name = runCatching { describe(ctx, vin) }.getOrDefault("Volvo")
            Vehicle(vin, name)
        }
    }

    private suspend fun describe(ctx: Context, vin: String): String {
        val d = call(ctx, "GET", "$CV/$vin").optJSONObject("data") ?: return "Volvo"
        val model = d.optJSONObject("descriptions")?.optString("model").orEmpty()
        val year = d.optString("modelYear")
        return listOf(model.ifBlank { "Volvo" }, year).filter { it.isNotBlank() }.joinToString(" ")
    }

    /** Pobiera stan auta. Każda część osobno – brak jednego zakresu nie blokuje reszty. */
    suspend fun status(ctx: Context, vin: String): CarStatus {
        val problems = mutableListOf<String>()
        val doors = runCatchingSuspend(problems, "drzwi") { data(ctx, "$CV/$vin/doors") }
        val windows = runCatchingSuspend(problems, "okna") { data(ctx, "$CV/$vin/windows") }
        val fuel = runCatchingSuspend(problems, "paliwo") { data(ctx, "$CV/$vin/fuel") }
        val odo = runCatchingSuspend(problems, "przebieg") { data(ctx, "$CV/$vin/odometer") }

        return CarStatus(
            lock = doors?.optJSONObject("centralLock")?.optString("value")?.ifBlank { null },
            openDoors = openParts(doors, setOf("centralLock")),
            openWindows = openParts(windows, emptySet()),
            fuelLitres = fuel?.optJSONObject("fuelAmount")?.optDouble("value")?.takeIf { !it.isNaN() },
            odometerKm = odo?.optJSONObject("odometer")?.optDouble("value")?.takeIf { !it.isNaN() },
            problems = problems,
        )
    }

    suspend fun location(ctx: Context, vin: String): CarLocation {
        val d = call(ctx, "GET", "$LOC/$vin/location").optJSONObject("data")
            ?: throw ApiException(0, "Brak danych o pozycji auta.")
        val coords = d.optJSONObject("geometry")?.optJSONArray("coordinates")
            ?: throw ApiException(0, "Auto nie podało pozycji.")
        val props = d.optJSONObject("properties")
        return CarLocation(
            lat = coords.getDouble(1),
            lon = coords.getDouble(0),
            heading = props?.optString("heading")?.toDoubleOrNull(),
            time = props?.optString("timestamp")?.ifBlank { null },
        )
    }

    /** Polecenia: lock, unlock, climatization-start, climatization-stop. Odpowiedź może trwać do ~1 min. */
    suspend fun command(ctx: Context, vin: String, command: String): CommandResult {
        val d = call(ctx, "POST", "$CV/$vin/commands/$command").optJSONObject("data") ?: JSONObject()
        return CommandResult(
            status = d.optString("invokeStatus").ifBlank { "COMPLETED" },
            message = d.optString("message"),
        )
    }

    // ---------------------------------------------------------------------------------------

    private suspend fun data(ctx: Context, url: String): JSONObject =
        call(ctx, "GET", url).optJSONObject("data") ?: JSONObject()

    private suspend fun <T> runCatchingSuspend(problems: MutableList<String>, name: String, block: suspend () -> T): T? =
        try { block() } catch (e: Exception) { problems += "$name: ${e.message}"; null }

    private val partNames = mapOf(
        "frontLeftDoor" to "przednie lewe drzwi", "frontRightDoor" to "przednie prawe drzwi",
        "rearLeftDoor" to "tylne lewe drzwi", "rearRightDoor" to "tylne prawe drzwi",
        "hood" to "maska", "tailgate" to "klapa bagażnika", "tankLid" to "wlew paliwa",
        "frontLeftWindow" to "przednie lewe okno", "frontRightWindow" to "przednie prawe okno",
        "rearLeftWindow" to "tylne lewe okno", "rearRightWindow" to "tylne prawe okno",
        "sunroof" to "szyberdach",
    )

    private fun openParts(obj: JSONObject?, skip: Set<String>): List<String> {
        obj ?: return emptyList()
        val out = mutableListOf<String>()
        for (key in obj.keys()) {
            if (key in skip) continue
            val v = obj.optJSONObject(key)?.optString("value") ?: continue
            if (v == "OPEN" || v == "AJAR") out += partNames[key] ?: key
        }
        return out
    }

    private suspend fun call(ctx: Context, method: String, url: String): JSONObject {
        var token = VolvoAuth.validToken(ctx)
        var r = raw(ctx, method, url, token)
        if (r.first == 401 && Prefs(ctx).refreshToken.isNotBlank()) {
            token = VolvoAuth.validToken(ctx, forceRefresh = true)
            r = raw(ctx, method, url, token)
        }
        if (r.first !in 200..299) throw ApiException(r.first, describeError(r.first, r.second))
        return if (r.second.isBlank()) JSONObject() else JSONObject(r.second)
    }

    private suspend fun raw(ctx: Context, method: String, url: String, token: String): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val p = Prefs(ctx)
            if (p.apiKey.isBlank()) throw ApiException(0, "Brak VCC API Key w Ustawieniach.")
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 20_000
                c.readTimeout = 120_000          // polecenia przez modem auta potrafią trwać
                c.setRequestProperty("accept", "application/json")
                c.setRequestProperty("authorization", "Bearer $token")
                c.setRequestProperty("vcc-api-key", p.apiKey)
                if (method == "POST") {
                    c.doOutput = true
                    c.setRequestProperty("content-type", "application/json")
                    c.outputStream.use { it.write(ByteArray(0)) }   // polecenia nie mają treści
                }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                code to text
            } finally {
                c.disconnect()
            }
        }

    private fun describeError(code: Int, body: String): String {
        val detail = runCatching {
            val j = JSONObject(body)
            val e = j.optJSONObject("error")
            e?.optString("description")?.ifBlank { e.optString("message") } ?: j.optString("message")
        }.getOrNull().orEmpty().ifBlank { body.take(160) }
        val hint = when (code) {
            401 -> "Zaloguj się ponownie"
            403 -> "Brak zgody (zakresu) albo auto nie obsługuje tej funkcji"
            404 -> "Nie znaleziono – sprawdź VIN"
            429 -> "Przekroczony dzienny limit zapytań"
            in 500..599 -> "Błąd po stronie Volvo"
            else -> "Błąd $code"
        }
        return if (detail.isBlank()) hint else "$hint ($detail)"
    }
}
