package pl.cannonade.volvoxc90

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Logowanie Volvo ID: OAuth2 „authorization code” + PKCE (S256) + client secret.
 *
 * 1. [loginUrl] otwiera stronę logowania Volvo ID w przeglądarce.
 * 2. Volvo wraca na redirect URI (strona docs/callback.html), która od razu otwiera
 *    aplikację adresem volvoxc90://callback?code=…&state=…
 * 3. [handleCallback] wymienia kod na access token i refresh token.
 */
object VolvoAuth {
    private const val AUTH_URL = "https://volvoid.eu.volvocars.com/as/authorization.oauth2"
    private const val TOKEN_URL = "https://volvoid.eu.volvocars.com/as/token.oauth2"

    private val refreshLock = Mutex()

    fun loginUrl(ctx: Context): String {
        val p = Prefs(ctx)
        val verifier = randomString(64)
        val state = randomString(24)
        p.pkceVerifier = verifier
        p.oauthState = state
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        return AUTH_URL +
            "?response_type=code" +
            "&client_id=" + enc(p.clientId) +
            "&redirect_uri=" + enc(p.redirectUri) +
            "&scope=" + enc(p.scopes) +
            "&state=" + enc(state) +
            "&code_challenge=" + enc(challenge) +
            "&code_challenge_method=S256"
    }

    /** Zwraca komunikat dla użytkownika. */
    suspend fun handleCallback(ctx: Context, uri: Uri): String {
        val p = Prefs(ctx)
        uri.getQueryParameter("error")?.let { err ->
            val desc = uri.getQueryParameter("error_description").orEmpty()
            return "Volvo ID odmówiło logowania: $err $desc".trim()
        }
        val code = uri.getQueryParameter("code") ?: return "Brak kodu logowania w odpowiedzi Volvo ID."
        if (uri.getQueryParameter("state") != p.oauthState) {
            return "Odpowiedź logowania nie pasuje do tej sesji – zaloguj się jeszcze raz."
        }
        tokenRequest(
            ctx,
            "grant_type=authorization_code" +
                "&code=" + enc(code) +
                "&redirect_uri=" + enc(p.redirectUri) +
                "&code_verifier=" + enc(p.pkceVerifier)
        )
        p.pkceVerifier = ""
        p.oauthState = ""
        return "Zalogowano do Volvo ID."
    }

    /** Ważny access token (odświeża, gdy zostało < 2 min). */
    suspend fun validToken(ctx: Context, forceRefresh: Boolean = false): String = refreshLock.withLock {
        val p = Prefs(ctx)
        val soon = System.currentTimeMillis() + 120_000
        val expired = p.expiresAt in 1..soon
        if ((forceRefresh || expired) && p.refreshToken.isNotBlank()) {
            tokenRequest(ctx, "grant_type=refresh_token&refresh_token=" + enc(p.refreshToken))
        }
        if (p.accessToken.isBlank()) throw ApiException(401, "Nie jesteś zalogowany – przejdź do Ustawień.")
        p.accessToken
    }

    private suspend fun tokenRequest(ctx: Context, body: String) = withContext(Dispatchers.IO) {
        val p = Prefs(ctx)
        if (p.clientId.isBlank() || p.clientSecret.isBlank()) {
            throw ApiException(0, "Brak Client ID / Client Secret w Ustawieniach.")
        }
        val c = URL(TOKEN_URL).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.doOutput = true
            val basic = Base64.encodeToString("${p.clientId}:${p.clientSecret}".toByteArray(), Base64.NO_WRAP)
            c.setRequestProperty("Authorization", "Basic $basic")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                if (code == 400 || code == 401) {
                    // refresh token wygasł (sesja Volvo ID trwa ograniczony czas) – trzeba zalogować się od nowa
                    p.accessToken = ""; p.refreshToken = ""; p.expiresAt = 0
                }
                throw ApiException(code, "Logowanie Volvo ID nie powiodło się ($code): ${text.take(200)}")
            }
            val j = JSONObject(text)
            p.accessToken = j.getString("access_token")
            j.optString("refresh_token").takeIf { it.isNotBlank() }?.let { p.refreshToken = it }
            val sec = j.optLong("expires_in", 1800)
            p.expiresAt = System.currentTimeMillis() + sec * 1000
        } finally {
            c.disconnect()
        }
    }

    private fun randomString(len: Int): String {
        val bytes = ByteArray(len)
        SecureRandom().nextBytes(bytes)
        return b64url(bytes).take(len)
    }

    private fun b64url(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
