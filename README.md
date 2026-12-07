# Moje XC90

Aplikacja na Androida (8.0+) do zdalnej obsługi **Volvo XC90 T8 (2016)** przez **oficjalne API Volvo Cars**.
Nie potrzeba żadnego urządzenia w aucie: aplikacja łączy się z serwerami Volvo tak samo jak aplikacja Volvo Cars.

Autor: **Cannonade Łukasz Bełdowski**

## Co umie

| Ekran | Funkcje |
|---|---|
| **Auto** | stan zamka, otwarte drzwi / klapy / okna, paliwo, przebieg · **klimatyzacja: włącz / wyłącz** · **zamknij / otwórz** (otwarcie z potwierdzeniem) |
| **Mapa** | **gdzie stoi auto** (mapa OpenStreetMap) · „Prowadź do auta” (pieszo w Google Maps) · **ustalanie celu**: wyszukiwanie adresu albo przytrzymanie palca na mapie · **„Wyślij do auta”** · nawigacja w Google Maps |
| **Ustawienia** | klucz API, logowanie Volvo ID, token testowy, wybór auta (VIN), wylogowanie |

> **Wysyłanie celu do auta:** publiczne API Volvo nie ma polecenia „wyślij cel do nawigacji”.
> Przycisk **Wyślij do auta** przekazuje więc cel do aplikacji **Volvo Cars** (jej funkcja „Wyślij cel do auta”),
> a jeśli ta go nie przyjmie – otwiera okno *Udostępnij*. Gdy Volvo doda to polecenie do API, zostanie podpięte bezpośrednio.

---

## Konfiguracja krok po kroku

### Krok 1 – repozytorium na GitHubie

1. Na github.com: **+ → New repository** → nazwa **`XC90`** → **Public** → *Create repository*.
   (Publiczne, bo darmowe GitHub Pages z kroku 3 działa tylko dla publicznych repozytoriów.
   W kodzie nie ma żadnych kluczy – wpisujesz je dopiero w aplikacji na telefonie.)
2. Wgraj pliki: **Add file → Upload files** → przeciągnij **całą zawartość** rozpakowanego folderu
   (razem z ukrytym folderem `.github`) → *Commit changes*.
   Z komputera z gitem:
   ```bash
   cd XC90
   git init && git add . && git commit -m "Moje XC90 1.0"
   git branch -M main
   git remote add origin https://github.com/cannonadestudio/XC90.git
   git push -u origin main
   ```

### Krok 2 – automatyczne budowanie APK

Każdy push do `main` uruchamia **GitHub Actions** (`.github/workflows/build.yml`), który buduje APK
i publikuje go w zakładce **Releases**. Stały link do najnowszej wersji (otwórz na telefonie):

```
https://github.com/cannonadestudio/XC90/releases/latest/download/VolvoXC90.apk
```

Jeśli build się nie uruchomi: **Settings → Actions → General → Workflow permissions → Read and write permissions**.

### Krok 3 – strona powrotu z logowania (GitHub Pages)

Volvo ID po zalogowaniu wraca tylko na adres **https** – nie bezpośrednio do aplikacji.
Strona `docs/callback.html` odbiera ten powrót i od razu otwiera aplikację.

**Settings → Pages → Source: Deploy from a branch → Branch: `main`, folder `/docs` → Save.**

Po minucie adres powrotu działa:

```
https://cannonadestudio.github.io/XC90/callback.html
```

### Krok 4 – konto w portalu Volvo

1. Wejdź na **https://developer.volvocars.com** → *Sign in* (przez Google lub GitHub).
2. **Account → API applications → Create application** → nazwa np. `Moje XC90`.
3. Skopiuj **VCC API Key** (Primary) – wpiszesz go w aplikacji.

### Krok 5 – szybki test (bez publikacji, ok. 5 minut)

1. W portalu: **Access token generation tool** → zaznacz zakresy z listy w kroku 6 →
   zaloguj się **swoim Volvo ID** (tym samym co w aplikacji Volvo Cars) → skopiuj token.
2. Zainstaluj APK, otwórz **Ustawienia** → wpisz **VCC API Key** → wklej token w **Token testowy** →
   **Użyj tokenu testowego**. Aplikacja sama znajdzie Twoje XC90.
3. Sprawdź na ekranie **Auto**: odśwież stan, włącz i wyłącz klimatyzację, zamknij auto.

Token testowy wygasa po krótkim czasie – do codziennego używania zrób krok 6.

### Krok 6 – stałe logowanie (publikacja aplikacji w portalu)

1. W portalu przy swojej aplikacji: **Publish**.
2. **Redirect URI:** `https://cannonadestudio.github.io/XC90/callback.html`
3. **Zakresy (scopes)** – zaznacz:

   | Zakres | Do czego |
   |---|---|
   | `openid`, `conve:vehicle_relation` | lista aut na koncie |
   | `conve:lock`, `conve:unlock`, `conve:lock_status` | zamek |
   | `conve:climatization_start_stop` | klimatyzacja |
   | `conve:doors_status`, `conve:windows_status` | drzwi i okna |
   | `conve:fuel_status`, `conve:odometer_status` | paliwo, przebieg |
   | `location:read` | pozycja auta (Location API) |

4. Po publikacji skopiuj **Client ID** i **Client Secret**.
5. W aplikacji → **Ustawienia**: wpisz Client ID, Client Secret (Redirect URI i zakresy są już wpisane) →
   **Zaloguj przez Volvo ID** → zaloguj się → wrócisz do aplikacji, która sama wybierze auto.

Jeśli w portalu zaznaczysz inne zakresy niż w aplikacji, popraw pole **Zakresy** w Ustawieniach,
żeby listy były takie same – inaczej Volvo ID odrzuci logowanie (`invalid_scope`).

---

## Dobrze wiedzieć

- **Czas odpowiedzi:** polecenia idą przez modem auta; odpowiedź przychodzi zwykle po 10–60 s.
  „Polecenie dotarło do auta” oznacza, że auto je przyjęło.
- **Sesja Volvo ID** nie trwa wiecznie (odświeżanie działa, ale po kilku miesiącach trzeba zalogować się ponownie).
  Aplikacja wtedy poprosi o logowanie.
- **Limit zapytań:** portal Volvo ma dzienny limit na klucz API. Aplikacja nie odpytuje auta w tle – tylko gdy klikasz.
- **Łączność 3G:** XC90 z 2016 r. łączy się z Volvo przez modem 3G. Po wyłączeniu 3G przez operatorów
  zdalne funkcje (także w aplikacji Volvo Cars) mogą przestać działać – wtedy zostaje adapter OBD lub własny moduł 4G.
- **Bezpieczeństwo:** klucze i tokeny są zapisane tylko w telefonie (bez kopii zapasowej).
  Klucz podpisu `app/debug.keystore` jest jawny – służy tylko do tego, żeby kolejne wersje instalowały się jako aktualizacja.
- **Budowanie lokalnie:** Android Studio → *File → Open* → folder projektu → *Run*.

## Pliki

| Plik | Co robi |
|---|---|
| `VolvoAuth.kt` | logowanie Volvo ID (OAuth2 + PKCE), odświeżanie tokenu |
| `VolvoApi.kt` | Connected Vehicle API v2 (stan, polecenia) i Location API v1 |
| `Places.kt` | wyszukiwanie adresów (OpenStreetMap), nawigacja, wysyłanie celu |
| `CarMap.kt` | mapa MapLibre z pozycją auta i celem |
| `MainActivity.kt` | ekrany Auto / Mapa / Ustawienia |
| `docs/callback.html` | strona powrotu z logowania (GitHub Pages) |

## Historia wersji

- **1.0** – pierwsza wersja: stan auta, klimatyzacja, zamek, pozycja auta na mapie, wybór i wysyłanie celu,
  logowanie Volvo ID i token testowy.
