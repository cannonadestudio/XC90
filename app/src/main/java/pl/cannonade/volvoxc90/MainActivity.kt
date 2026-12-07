package pl.cannonade.volvoxc90

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** Adres volvoxc90://callback?… po powrocie z logowania Volvo ID. */
    private val callback = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        enableEdgeToEdge()
        callback.value = intent?.data
        setContent { AppTheme { App(callback) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        callback.value = intent.data
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Stan aplikacji współdzielony przez ekrany. */
class CarState(ctx: Context) {
    var ready by mutableStateOf(Prefs(ctx).isReady)
    var carName by mutableStateOf(Prefs(ctx).carName)
    var status by mutableStateOf<CarStatus?>(null)
    var location by mutableStateOf<CarLocation?>(null)
    var loading by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null)          // polecenie w toku
    var lastResult by mutableStateOf<String?>(null)

    fun reload(ctx: Context) {
        val p = Prefs(ctx)
        ready = p.isReady
        carName = p.carName
    }
}

@Composable
fun App(callback: MutableState<Uri?>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val state = remember { CarState(ctx) }
    var tab by remember { mutableIntStateOf(if (Prefs(ctx).isReady) 0 else 2) }

    // powrót z logowania Volvo ID
    LaunchedEffect(callback.value) {
        val uri = callback.value ?: return@LaunchedEffect
        if (uri.scheme != "volvoxc90") return@LaunchedEffect
        callback.value = null
        val msg = try {
            val m = VolvoAuth.handleCallback(ctx, uri)
            if (Prefs(ctx).accessToken.isNotBlank()) chooseCar(ctx, state)?.let { "$m $it" } ?: m else m
        } catch (e: Exception) {
            e.message ?: "Błąd logowania"
        }
        state.reload(ctx)
        if (state.ready) tab = 0
        snack.showSnackbar(msg)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.Home, null) }, label = { Text("Auto") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.LocationOn, null) }, label = { Text("Mapa") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Ustawienia") })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> CarScreen(state, scope, snack) { tab = 2 }
                1 -> MapScreen(state, scope, snack)
                else -> SettingsScreen(state, scope, snack)
            }
        }
    }
}

/** Po zalogowaniu: pobiera listę aut z konta Volvo ID i wybiera pierwsze (XC90). */
suspend fun chooseCar(ctx: Context, state: CarState): String? {
    val cars = VolvoApi.vehicles(ctx)
    val p = Prefs(ctx)
    if (cars.isEmpty()) return "Na tym koncie Volvo ID nie ma żadnego auta."
    val car = cars.firstOrNull { it.vin == p.vin } ?: cars.first()
    p.vin = car.vin
    p.carName = car.name
    state.reload(ctx)
    return "Auto: ${car.name}."
}

// =========================================================================================
// Ekran „Auto”: stan + klimatyzacja + zamek
// =========================================================================================

@Composable
fun CarScreen(state: CarState, scope: CoroutineScope, snack: SnackbarHostState, openSettings: () -> Unit) {
    val ctx = LocalContext.current
    var confirmUnlock by remember { mutableStateOf(false) }

    fun refresh() {
        if (state.loading) return
        scope.launch {
            state.loading = true
            try {
                state.status = VolvoApi.status(ctx, Prefs(ctx).vin)
            } catch (e: Exception) {
                snack.showSnackbar(e.message ?: "Błąd")
            } finally {
                state.loading = false
            }
        }
    }

    fun send(command: String, label: String) {
        if (state.busy != null) return
        scope.launch {
            state.busy = label
            state.lastResult = null
            try {
                val r = VolvoApi.command(ctx, Prefs(ctx).vin, command)
                state.lastResult = "$label: ${r.text}"
                if (r.ok && (command == "lock" || command == "unlock")) {
                    delay(4000)      // auto potrzebuje chwili, zanim zgłosi nowy stan zamka
                    state.status = runCatching { VolvoApi.status(ctx, Prefs(ctx).vin) }.getOrDefault(state.status)
                }
            } catch (e: Exception) {
                state.lastResult = "$label: ${e.message}"
            } finally {
                state.busy = null
            }
        }
    }

    LaunchedEffect(state.ready) { if (state.ready && state.status == null) refresh() }

    if (!state.ready) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Najpierw połącz aplikację z kontem Volvo ID.", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = openSettings) { Text("Przejdź do Ustawień") }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.carName.ifBlank { "Volvo XC90" }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(Prefs(ctx).vin, style = MaterialTheme.typography.bodySmall)
            }
            if (state.loading) CircularProgressIndicator(Modifier.size(28.dp))
            else TextButton(onClick = { refresh() }) { Text("Odśwież") }
        }

        StatusCard(state.status)

        // --- klimatyzacja ---
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Klimatyzacja", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Nagrzewa albo chłodzi wnętrze do temperatury ustawionej ostatnio w aucie.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { send("climatization-start", "Klimatyzacja start") },
                        enabled = state.busy == null, modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Włącz") }
                    OutlinedButton(
                        onClick = { send("climatization-stop", "Klimatyzacja stop") },
                        enabled = state.busy == null, modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Wyłącz") }
                }
            }
        }

        // --- zamek ---
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Zamek", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { send("lock", "Zamykanie") },
                        enabled = state.busy == null, modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Zamknij") }
                    FilledTonalButton(
                        onClick = { confirmUnlock = true },
                        enabled = state.busy == null, modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Otwórz") }
                }
            }
        }

        state.busy?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(10.dp))
                Text("$it… auto odpowiada zwykle w 10–60 s")
            }
        }
        state.lastResult?.let { Text(it, fontWeight = FontWeight.Medium) }
    }

    if (confirmUnlock) {
        AlertDialog(
            onDismissRequest = { confirmUnlock = false },
            title = { Text("Otworzyć auto?") },
            text = { Text("Auto zostanie odblokowane zdalnie. Jeśli nikt nie otworzy drzwi, zwykle samo zamknie się po chwili.") },
            confirmButton = {
                Button(onClick = { confirmUnlock = false; send("unlock", "Otwieranie") }) { Text("Otwórz") }
            },
            dismissButton = { TextButton(onClick = { confirmUnlock = false }) { Text("Anuluj") } },
        )
    }
}

@Composable
fun StatusCard(s: CarStatus?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (s == null) {
                Text("Pobieram stan auta…")
                return@Column
            }
            val lockText = when (s.lock) {
                "LOCKED" -> "🔒 Zamknięte"
                "UNLOCKED" -> "🔓 Otwarte"
                null -> "Zamek: brak danych"
                else -> "Zamek: ${s.lock}"
            }
            Text(lockText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(if (s.openDoors.isEmpty()) "Drzwi i klapy zamknięte" else "Otwarte: " + s.openDoors.joinToString(", "))
            Text(if (s.openWindows.isEmpty()) "Okna zamknięte" else "Otwarte okna: " + s.openWindows.joinToString(", "))
            HorizontalDivider()
            s.fuelLitres?.let { Text("Paliwo: %.0f l".format(it)) }
            s.odometerKm?.let { Text("Przebieg: %,.0f km".format(Locale("pl"), it)) }
            Text(
                "Pobrano: " + SimpleDateFormat("HH:mm, d MMM", Locale("pl")).format(Date(s.fetchedAt)),
                style = MaterialTheme.typography.bodySmall,
            )
            if (s.problems.isNotEmpty()) {
                Text(
                    "Nie pobrano: " + s.problems.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// =========================================================================================
// Ekran „Mapa”: gdzie jest auto, wybór celu, nawigacja, wysłanie celu do auta
// =========================================================================================

@Composable
fun MapScreen(state: CarState, scope: CoroutineScope, snack: SnackbarHostState) {
    val ctx = LocalContext.current
    var target by remember { mutableStateOf<Place?>(null) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var focus by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var focusKey by remember { mutableIntStateOf(0) }
    var locating by remember { mutableStateOf(false) }

    fun fly(lat: Double, lon: Double) { focus = lat to lon; focusKey++ }

    fun locateCar() {
        if (!state.ready || locating) return
        scope.launch {
            locating = true
            try {
                val l = VolvoApi.location(ctx, Prefs(ctx).vin)
                state.location = l
                fly(l.lat, l.lon)
            } catch (e: Exception) {
                snack.showSnackbar("Pozycja auta: ${e.message}")
            } finally {
                locating = false
            }
        }
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            try {
                results = Places.search(q)
                if (results.isEmpty()) snack.showSnackbar("Nic nie znaleziono")
            } catch (e: Exception) {
                snack.showSnackbar(e.message ?: "Błąd wyszukiwania")
            }
        }
    }

    LaunchedEffect(state.ready) {
        if (state.location == null) locateCar() else state.location?.let { fly(it.lat, it.lon) }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Szukaj celu (adres, miejsce)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )
        results.take(5).forEach { p ->
            TextButton(
                onClick = { target = p; results = emptyList(); fly(p.lat, p.lon) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            ) { Text(p.label, maxLines = 2, modifier = Modifier.fillMaxWidth()) }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            CarMap(
                car = state.location,
                target = target,
                focus = focus,
                focusKey = focusKey,
                onLongPress = { lat, lon -> target = Place(lat, lon, "Punkt ${Places.coords(lat, lon)}") },
                modifier = Modifier.fillMaxSize(),
            )
            if (locating) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.location?.let { l ->
                Text(
                    "Auto: ${Places.coords(l.lat, l.lon)}" + (l.time?.let { "  ·  $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { locateCar() }, enabled = state.ready, modifier = Modifier.weight(1f)) {
                    Text("Gdzie jest auto")
                }
                OutlinedButton(
                    onClick = { state.location?.let { Places.navigate(ctx, it.lat, it.lon, walking = true) } },
                    enabled = state.location != null, modifier = Modifier.weight(1f),
                ) { Text("Prowadź do auta") }
            }
            if (target == null) {
                Text("Przytrzymaj palec na mapie albo wyszukaj adres, żeby ustawić cel.", style = MaterialTheme.typography.bodySmall)
            } else {
                val t = target!!
                Text("Cel: ${t.label}", maxLines = 2, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { Places.sendToCar(ctx, t) }, modifier = Modifier.weight(1f)) { Text("Wyślij do auta") }
                    OutlinedButton(onClick = { Places.navigate(ctx, t.lat, t.lon) }, modifier = Modifier.weight(1f)) {
                        Text("Google Maps")
                    }
                    TextButton(onClick = { target = null }) { Text("✕") }
                }
            }
        }
    }
}

// =========================================================================================
// Ekran „Ustawienia”: klucze z portalu Volvo, logowanie, wybór auta
// =========================================================================================

@Composable
fun SettingsScreen(state: CarState, scope: CoroutineScope, snack: SnackbarHostState) {
    val ctx = LocalContext.current
    val p = remember { Prefs(ctx) }
    var apiKey by remember { mutableStateOf(p.apiKey) }
    var clientId by remember { mutableStateOf(p.clientId) }
    var clientSecret by remember { mutableStateOf(p.clientSecret) }
    var redirect by remember { mutableStateOf(p.redirectUri) }
    var scopes by remember { mutableStateOf(p.scopes) }
    var testToken by remember { mutableStateOf("") }
    var vin by remember { mutableStateOf(p.vin) }
    var working by remember { mutableStateOf(false) }

    fun save() {
        p.apiKey = apiKey; p.clientId = clientId; p.clientSecret = clientSecret
        p.redirectUri = redirect; p.scopes = scopes
    }

    fun loadCars() {
        scope.launch {
            working = true
            try {
                val msg = chooseCar(ctx, state)
                vin = p.vin
                snack.showSnackbar(msg ?: "OK")
            } catch (e: Exception) {
                snack.showSnackbar(e.message ?: "Błąd")
            } finally {
                working = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Połączenie z Volvo", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            if (state.ready) "✅ Połączono: ${state.carName}" else if (p.hasLogin) "Zalogowano – wybierz auto" else "Nie połączono",
            fontWeight = FontWeight.Medium,
        )

        Text("1. Klucz API z developer.volvocars.com", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(apiKey, { apiKey = it }, label = { Text("VCC API Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Text("2. Logowanie Volvo ID (opublikowana aplikacja w portalu)", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(clientId, { clientId = it }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            clientSecret, { clientSecret = it }, label = { Text("Client Secret") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(redirect, { redirect = it }, label = { Text("Redirect URI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(scopes, { scopes = it }, label = { Text("Zakresy (scopes)") }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                save()
                if (apiKey.isBlank() || clientId.isBlank() || clientSecret.isBlank()) {
                    scope.launch { snack.showSnackbar("Uzupełnij VCC API Key, Client ID i Client Secret") }
                } else {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(VolvoAuth.loginUrl(ctx))))
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Zaloguj przez Volvo ID") }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Text("Szybki test bez publikacji", style = MaterialTheme.typography.titleSmall)
        Text(
            "Wklej token z narzędzia „Access token generation” w portalu Volvo. Działa krótko – do testów, zanim aplikacja zostanie opublikowana.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(testToken, { testToken = it }, label = { Text("Token testowy") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(
            onClick = {
                save()
                p.accessToken = testToken
                p.refreshToken = ""
                p.expiresAt = 0
                testToken = ""
                loadCars()
            },
            enabled = testToken.isNotBlank() && apiKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Użyj tokenu testowego") }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Text("Auto", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(vin, { vin = it }, label = { Text("VIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { save(); loadCars() }, enabled = p.hasLogin && !working, modifier = Modifier.weight(1f)) {
                Text("Pobierz z konta")
            }
            OutlinedButton(
                onClick = { p.vin = vin; state.reload(ctx); scope.launch { snack.showSnackbar("Zapisano VIN") } },
                enabled = vin.isNotBlank(), modifier = Modifier.weight(1f),
            ) { Text("Zapisz VIN") }
        }
        if (working) CircularProgressIndicator(Modifier.size(24.dp))

        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { save(); scope.launch { snack.showSnackbar("Zapisano") } }, modifier = Modifier.weight(1f)) {
                Text("Zapisz")
            }
            OutlinedButton(
                onClick = {
                    p.logout(); vin = ""; state.status = null; state.location = null; state.reload(ctx)
                    scope.launch { snack.showSnackbar("Wylogowano") }
                },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f),
            ) { Text("Wyloguj") }
        }
        TextButton(onClick = { if (!Places.openVolvoApp(ctx)) scope.launch { snack.showSnackbar("Brak aplikacji Volvo Cars") } }) {
            Text("Otwórz aplikację Volvo Cars")
        }
        Spacer(Modifier.height(8.dp))
        Text("Autor: Cannonade Łukasz Bełdowski · wersja 1.0", style = MaterialTheme.typography.bodySmall)
    }
}
