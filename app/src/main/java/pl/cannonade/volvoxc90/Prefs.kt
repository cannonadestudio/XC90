package pl.cannonade.volvoxc90

import android.content.Context
import android.content.SharedPreferences

/**
 * Ustawienia i dane logowania. Wszystko zostaje tylko w telefonie (prywatne SharedPreferences,
 * bez kopii zapasowej – allowBackup=false). W repozytorium nie ma żadnych kluczy.
 */
class Prefs(ctx: Context) {
    private val p: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("volvo", Context.MODE_PRIVATE)

    private fun s(key: String, def: String = "") = p.getString(key, def) ?: def
    private fun put(key: String, v: String) = p.edit().putString(key, v).apply()

    // --- z portalu developer.volvocars.com ---
    var apiKey: String get() = s("apiKey"); set(v) = put("apiKey", v.trim())
    var clientId: String get() = s("clientId"); set(v) = put("clientId", v.trim())
    var clientSecret: String get() = s("clientSecret"); set(v) = put("clientSecret", v.trim())
    var redirectUri: String get() = s("redirectUri", DEFAULT_REDIRECT); set(v) = put("redirectUri", v.trim())
    var scopes: String get() = s("scopes", DEFAULT_SCOPES); set(v) = put("scopes", v.trim().replace(Regex("\\s+"), " "))

    // --- tokeny Volvo ID ---
    var accessToken: String get() = s("accessToken"); set(v) = put("accessToken", v.trim())
    var refreshToken: String get() = s("refreshToken"); set(v) = put("refreshToken", v.trim())
    var expiresAt: Long
        get() = p.getLong("expiresAt", 0L)
        set(v) = p.edit().putLong("expiresAt", v).apply()

    // --- logowanie w toku (PKCE) – zapisane, bo Android może zamknąć aplikację w trakcie ---
    var pkceVerifier: String get() = s("pkceVerifier"); set(v) = put("pkceVerifier", v)
    var oauthState: String get() = s("oauthState"); set(v) = put("oauthState", v)

    // --- wybrane auto ---
    var vin: String get() = s("vin"); set(v) = put("vin", v.trim())
    var carName: String get() = s("carName"); set(v) = put("carName", v)

    val hasLogin get() = accessToken.isNotBlank() || refreshToken.isNotBlank()
    val isReady get() = apiKey.isNotBlank() && hasLogin && vin.isNotBlank()

    fun logout() {
        p.edit().remove("accessToken").remove("refreshToken").remove("expiresAt")
            .remove("vin").remove("carName").apply()
    }

    companion object {
        /** Strona z repozytorium (GitHub Pages, folder docs) – przekazuje kod z Volvo ID do aplikacji. */
        const val DEFAULT_REDIRECT = "https://cannonadestudio.github.io/XC90/callback.html"

        /** Zakresy zgody – muszą być zaznaczone także przy publikacji aplikacji w portalu Volvo. */
        const val DEFAULT_SCOPES =
            "openid conve:vehicle_relation conve:lock conve:unlock conve:lock_status " +
                "conve:doors_status conve:windows_status conve:climatization_start_stop " +
                "conve:fuel_status conve:odometer_status location:read"
    }
}
