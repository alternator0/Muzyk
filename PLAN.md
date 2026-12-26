# Plan architektury i realizacji aplikacji **Muzyk**

> **Cel dokumentu:** Kompletna specyfikacja produktu, architektura kodu oraz podział pracy na **Faza 0 (Fundament — wykonywana przez większego agenta)** oraz **Fazy 1–3 (równoległa realizacja przez Orkiestratora i Subagentów z rozłączną własnością plików)**, aż po **Fazę 4 (Integracja, testy i instalacja APK)**.

---

## 1. Wizja produktu i twarde wymagania użytkownika

Aplikacja Android (Kotlin + Jetpack Compose, Material 3) dla młodszych dzieci uczących się gry na cyfrowym pianinie podłączonym kablem USB-MIDI do telefonu lub tabletu. Ma być **prosta, spokojna, czytelna, bez podpowiedzi na nutach**, ale z przemyślaną progresją zaczerpniętą z gier mobilnych.

### 1.1. Katalog utworów, poziomy i schowek „Inne”
- **Dynamiczne poziomy z `catalog.json`:** Liczba poziomów NIE jest wpisana na sztywno. Aplikacja buduje mapę poziomów automatycznie z tablicy `levels` w `catalog.json` (każdy poziom ma 3 utwory).
- **Schowek „Inne” (Bonus Vault):** Odblokowuje się automatycznie po **osiągnięciu Poziomu 10** (tj. po odblokowaniu poziomu 10). Zawiera utwory z sekcji `extras` w `catalog.json`, wyświetlane jako czytelna lista (bez podziału na poziomy).
- **Format nut:** MusicXML (`.musicxml`, `.xml`) oraz skompresowany `.mxl` (ZIP z plikiem XML w środku). Obsługa 1 lub 2 pięciolinii (prawa ręka / obie ręce: klucz wiolinowy + basowy).
- **Automatyczne rozwijanie repetycji:** Parser MusicXML rozwija znaki powtórki (repetycje, volta 1/2) liniowo w jedną ciągłą oś taktów, aby płynna rolka, suwak i zaznaczanie fragmentu działały bez przeskoków.
- **Czas trwania na każdym utworze:** Każdy kafelek w poziomach oraz każdy wiersz w „Inne” wyświetla czas trwania utworu (`m:ss`), wyliczany automatycznie z MusicXML (lub podglądowo z `durationSec` w `catalog.json` przed sparsowaniem).
- **Zdalne aktualizacje z GitHuba:**
  - Katalog startowy jest spakowany w `app/src/main/assets/catalog/` (100% działania offline).
  - Aplikacja synchronizuje w tle (oraz na przycisk „Sprawdź nowe utwory”) zdalny `catalog.json` i brakujące/zmienione pliki z folderu `songs/` z repozytorium GitHub (HTTPS) do pamięci wewnętrznej (`context.filesDir/catalog/`).
  - Lokalne pliki w `filesDir/catalog/` mają priorytet nad `assets/catalog/`.

### 1.2. Odtwarzacz (NIE nazywać „Spotify”!)
- Na **każdym utworze** — również na zablokowanych poziomach oraz w zablokowanym schowku „Inne” — dostępny jest prosty **Odtwarzacz**:
  - pasek postępu (suwak do przewijania utworu) + czas,
  - jeden przycisk **Start / Stop** (`▶ / ⏸`).
- Audio jest syntetyzowane bezpośrednio z pliku MusicXML silnikiem fortepianu (bez plików MP3).
- Nazewnictwo w UI wyłącznie **„Odtwarzacz”** / ikona Play.

### 1.3. Gwiazdki, Korony, `100%`, Konfetti i Odblokowywanie
- **Oficjalny wynik (zapisywany rekord, gwiazdki, korony, odblokowanie):**
  - Liczy się **WYŁĄCZNIE** w **Trybie Normalnym** (stałe tempo), dla **całego utworu** (od 1. taktu do końca, bez pętli fragmentu), w **100% tempa bazowego** i przy graniu **obiema rękami** (lub jedyną ręką, jeśli utwór w MusicXML ma tylko 1 pięciolinię).
  - Granie w Trybie Normalnym **jedną ręką** (w utworze dwuręcznym), ze zmienionym tempem albo na wycinku (pętla / start ze środka) **pokazuje zdobyty procent na ekranie końcowym**, ale **NIGDZIE go nie zapisuje** (nie nadpisuje rekordu, nie daje gwiazdek ani konfetti; wyświetla krótki neutralny dopisek np. „Wynik treningowy — nie zapisano”).
- **Progi gwiazdek na utworze:**
  - `1★`: `70% – 79%`
  - `2★`: `80% – 89%`
  - `3★`: `90% – 100%`
- **Specjalny napis `100%`:** Gdy utwór ma rekord `100%`, pod trzema gwiazdkami na jego kafelku pojawia się wyróżniony kolorowy napis **`100%`** (np. złoty/diamentowy akcent).
- **Odblokowanie kolejnego poziomu:** Łącznie **≥ 3 gwiazdki** zdobyte w bieżącym poziomie (np. 1 utwór na `90%` = `3★`, albo `80% + 70%`, albo `70% + 70% + 70%`).
- **Korony poziomu:**
  - **Złota Korona:** `3★` na każdym z 3 utworów w poziomie (łącznie `9/9★`).
  - **Diamentowa Korona:** `100%` na wszystkich 3 utworach w poziomie (`3 × 100%`).
- **Zasady Konfetti (strzela z krawędzi ekranu po zakończeniu oficjalnego przejścia utworu):**
  - `1★ (70–79%)` → **zielone** konfetti,
  - `2★ (80–89%)` → **czerwone i zielone** konfetti,
  - `3★ (90–99%)` → **zielone, czerwone i niebieskie** konfetti,
  - `100%` → **złote** konfetti.
  - **Odblokowanie nowego poziomu** (np. po złożeniu `70% + 70% + 70%` albo po dowolnym zdobyciu 3. gwiazdki w poziomie): **NIE uruchamia osobnego specjalnego konfetti** — wyświetla wyraźny napis/baner u góry ekranu: **`Odblokowano nowy poziom!`** (a przy poziomie 10 również informację o odblokowaniu schowka **`Inne`**).
- **Brak progu (`< 70%`):**
  - Bez konfetti. Spokojne, **neutralne kolorystycznie** okienko **`Spróbuj jeszcze raz`** (zero ostrej czerwieni, zero frustracji) z wyświetlonym % i szybkim przyciskiem powrotu na start.
- **Brak licznika Combo** i **brak podpowiedzi przed nutą** (czysta nauka czytania nut).

### 1.4. Tryby gry, Nuty, Metronom i Sterowanie
- **Tryb Treningu (takt po takcie):**
  - Wyświetla bieżący takt (i podgląd kolejnego), czeka na poprawne zagranie nut w takcie i przechodzi do kolejnego taktu.
- **Tryb Normalny (stałe tempo):**
  - **Czytnik (linia odtwarzania) stoi w stałym miejscu**, a **rolka nut przesuwa się płynnie** w stałym tempie.
  - Po minięciu linii czytnika każda nuta zmienia kolor: **zielona** (trafiona w oknie czasowym ±180–220 ms) albo **neutralna szara** (pominięta).
  - **Nigdy nie przerywa ćwiczenia w trakcie** — gra trwa do końca utworu (lub pętli) albo do wciśnięcia przycisku **Restart**.
- **Opcja samego odsłuchu wewnątrz obu trybów:**
  - Uruchamia płynącą rolkę nut ze stałym czytnikiem (identyczny widok jak w Trybie Normalnym) i gra utwór z dźwiękiem pianina.
- **Wspólne funkcje w OBU trybach (Trening i Normalny):**
  - **Wybór ręki:** `Lewa (LH)` / `Obie` / `Prawa (RH)`.
  - **Przeciąganie pozycji startowej (Seek / Scrub):** start od dowolnego wybranego taktu (nie trzeba zaczynać od początku).
  - **Zaznaczanie fragmentu (A–B Loop):** wybór taktu początkowego i końcowego do ćwiczenia trudnego kawałka.
  - **Obowiązkowe wejście 4 uderzeń metronomu (Count-in):** ZAWSZE gra 4 uderzenia przed startem (niezależnie od tego, czy metronom w trakcie gry jest wyciszony/ściszony!), z wizualnymi **4 kropkami zmieniającymi kolor na każdym bicie** (`1 – 2 – 3 – 4`).
  - **Wysuwany panel metronomu (w ekranie utworu):** głośność metronomu w trakcie gry (0–100%), zmiana tempa (BPM / %) oraz przycisk **„Przywróć tempo bazowe”**.
  - **Ustawienia metronomu w Ustawieniach aplikacji:** domyślna głośność metronomu, głośność wejścia 4-bitowego, brzmienie kliku.

### 1.5. Motywy z elementem tajemnicy, Profile i Ukryte Statystyki
- **Tajemnicze Motywy (odblokowywane za łączną liczbę gwiazdek):**
  - Aplikacja zawiera bogatą pulę motywów (np. 8–10 starannie dobranych palet: Klasyczny, Morski, Leśny, Kosmos, Zachód Słońca, Neon, Pastelowy, Królewski Złoty, Diamentowa Noc...), ale **NIGDY nie pokazuje łącznej liczby motywów!**
  - Na ekranie motywów widać **tylko już odblokowane** oraz **JEDEN kolejny zablokowany** (np. karta „Tajemniczy motyw — jeszcze X ★ do odblokowania”), co podtrzymuje ciekawość dzieci.
- **Profile użytkowników:**
  - Dodawanie, zmiana nazwy i przełączanie profili odbywa się w **Ustawieniach**.
  - W Ustawieniach jest przełącznik **„Wyłącz profile”** — **NIGDY nie usuwa danych** innych profili, jedynie ukrywa ekran wyboru i działa na bieżącym profilu.
  - Na starcie aplikacji **NIE ma pytania o profil**, jeśli: (a) istnieje tylko 1 profil, ALBO (b) włączono opcję „Wyłącz profile”.
- **Ukryte statystyki w Ustawieniach (osobne dla każdego profilu):**
  - średni dzienny czas gry (tylko aktywny czas gry przy pianinie — licznik pauzuje przy bezczynności > 25 s),
  - łączny czas gry + czas dzisiaj i z ostatnich 7 dni,
  - liczba pokonanych utworów (≥ 1★), liczba utworów na `100%`, suma gwiazdek, Złote i Diamentowe Korony,
  - liczba podejść, aktualna i najdłuższa seria dni z grą, najczęściej ćwiczony utwór.

---

## 2. Środowisko budowania i ponowne wykorzystanie kodu z `/mnt/dane/akordy`

### Środowisko (identyczne jak w `/mnt/dane/akordy`)
- Projekt: `/mnt/dane/Muzyk` (package: `pl.muzyk.app`, `compileSdk = 36`, `minSdk = 26`, `targetSdk = 36`, Kotlin + Jetpack Compose BOM `2025.05.00`, Material 3, Java 17).
- Zmienne budowania:
  ```bash
  JAVA_HOME=/mnt/dane/android/android-studio/jbr \
  ANDROID_HOME=/mnt/dane/android/sdk \
  ANDROID_SDK_ROOT=/mnt/dane/android/sdk \
  GRADLE_USER_HOME=/mnt/dane/android/gradle-home \
  /mnt/dane/Muzyk/gradlew -p /mnt/dane/Muzyk testDebugUnitTest assembleDebug
  ```
- Orientacja: preferowana pozioma (`landscape`) dla ekranu gry i płynącej rolki na telefonie/tablecie, pełna responsywność na telefonie i tablecie, `FLAG_KEEP_SCREEN_ON` podczas grania/odsłuchu.

### Sprawdzone moduły z `/mnt/dane/akordy` do adaptacji (skopiować i uprościć pod `pl.muzyk.app`)
1. `MidiInputManager.kt` (`/mnt/dane/akordy/app/src/main/java/pl/akordy/app/midi/MidiInputManager.kt`) — sprawdzona obsługa Android USB-MIDI (`MidiManager`, hot-plug, Note-On/Note-Off, velocity, opcjonalny TCP bridge do testów z PC).
2. `PianoSynthesizer.kt` (`/mnt/dane/akordy/app/src/main/java/pl/akordy/app/audio/PianoSynthesizer.kt`) — polifoniczny syntezator fortepianu + precyzyjny zegar audio do płynnego odtwarzania nut i klików metronomu bez dryfu.
3. Koncepcje rysowania pięciolinii z `GrandStaffView.kt` (`/mnt/dane/akordy/app/src/main/java/pl/akordy/app/ui/components/GrandStaffView.kt`) — czyste rysowanie kluczy (wiolinowy/basowy), linii dodanych, znaków przykluczowych i przygodnych na Compose `Canvas` w jasnym i ciemnym motywie.
4. Wzorzec lokalnego SQLite (`SQLiteOpenHelper`) z `AkordyDatabase.kt` — zero ciężkich zależności (Room/KSP niepotrzebne, błyskawiczna kompilacja).

---

## 3. Struktura pakietów projektu `/mnt/dane/Muzyk`

```text
/mnt/dane/Muzyk/
├── PLAN.md
├── catalog.json                         # Szablon katalogu (kopiowany też do assets/catalog/)
├── songs/                               # Folder użytkownika na pliki .musicxml / .mxl
├── build.gradle.kts / settings.gradle.kts / gradlew
└── app/src/main/
    ├── AndroidManifest.xml              # INTERNET (GitHub sync), USB-MIDI feature optional
    ├── assets/catalog/                  # Wbudowany katalog offline (catalog.json + songs/)
    └── java/pl/muzyk/app/
        ├── MainActivity.kt
        ├── model/
        │   ├── ScoreModels.kt           # ParsedScore, Measure, ScoreNote, Hand, Clef, TimeSig
        │   ├── CatalogModels.kt         # CatalogData, LevelDef, SongEntry
        │   ├── ProgressModels.kt        # Profile, SongProgress, LevelStatus, CrownType, HiddenStats
        │   └── ThemeModels.kt           # MuzykThemeDef, ThemeUnlockView
        ├── musicxml/
        │   └── MusicXmlParser.kt        # Parser .musicxml/.xml/.mxl + repeat unroller + duration
        ├── midi/
        │   └── MidiInputManager.kt      # USB-MIDI (+ opcjonalny bridge do testów)
        ├── audio/
        │   ├── PianoAudioEngine.kt      # Polifoniczny fortepian + metronom + precyzyjny zegar
        │   └── SongAudioPlayer.kt       # Odtwarzacz z suwakiem (seek/play/pause) z ParsedScore
        ├── data/
        │   ├── MuzykDatabase.kt         # SQLite: profiles, song_progress, play_sessions, settings
        │   └── CatalogRepository.kt     # Merge assets + filesDir + zdalny sync GitHub HTTPS
        ├── engine/
        │   ├── ProgressionRules.kt      # Gwiazdki 70/80/90, 100%, odblokowanie (3★), korony, Vault lvl 10
        │   ├── PerformanceEvaluator.kt  # Ocena Note-On w Trybie Normalnym (±200ms) i Treningu (takt)
        │   └── PlayTimeTracker.kt       # Aktywny czas gry z auto-pauzą przy bezczynności
        └── ui/
            ├── MuzykViewModel.kt        # Centralny StateFlow łączący wszystkie moduły
            ├── theme/
            │   └── MuzykTheme.kt        # Palety wszystkich motywów + mystery visibility helper
            ├── components/
            │   ├── ScoreRollCanvas.kt   # Płynna rolka + stały czytnik (Normalny + Odsłuch)
            │   ├── BarPracticeCanvas.kt # Widok takt-po-takcie (Trening)
            │   ├── MiniAudioPlayer.kt   # Odtwarzacz (suwak + Start/Stop) na każdym kafelku/wierszu
            │   ├── CountInDotsBar.kt    # 4 kropki wejścia metronomu
            │   ├── MetronomeDrawer.kt   # Wysuwany panel metronomu (głośność, BPM, reset)
            │   └── ConfettiOverlay.kt   # 4 tryby konfetti z krawędzi (1★/2★/3★/100%)
            └── screens/
                ├── ProfilePickerScreen.kt
                ├── LevelsMapScreen.kt   # Mapa poziomów + baner "Odblokowano nowy poziom!"
                ├── ExtrasVaultScreen.kt # Schowek "Inne" (lista z czasem trwania, od poziomu 10)
                ├── SongPlayScreen.kt    # Ekran gry (Trening / Normalny / Odsłuch, ręce, pętla, seek)
                ├── SettingsScreen.kt    # Profile, wyłączanie profili, metronom, motywy, sync GitHub
                └── StatsScreen.kt       # Ukryte statystyki w Ustawieniach
```

---

## 4. Podział na fazy: Duży Agent (Fundament) → Orkiestrator + Subagenci

### FAZA 0 — Fundament aplikacji *(wykonuje 1 główny/większy agent przed uruchomieniem Orkiestratora)*
**Cel:** Postawić kompilujący się projekt Android ze wszystkimi **kontraktami danych, parserem MusicXML, bazą SQLite, audio/MIDI oraz repozytorium katalogu**, tak aby subagenci w kolejnych fazach pracowali na stabilnych, niezmiennych interfejsach.

Zakres Fazy 0:
1. **Scaffold projektu Gradle** (`/mnt/dane/Muzyk`): skopiować konfigurację Gradle Wrapper z `/mnt/dane/akordy`, `build.gradle.kts`, `AndroidManifest.xml` (`INTERNET`, `uses-feature android.software.midi required="false"`), zasoby startowe i wbudować `catalog.json` + 3 proste testowe pliki `.musicxml` w `assets/catalog/songs/` (lub pliki użytkownika, jeśli już wrzucił do `/mnt/dane/Muzyk/songs/`).
2. **Warstwa `model/`** (`ScoreModels.kt`, `CatalogModels.kt`, `ProgressModels.kt`, `ThemeModels.kt`) — zamrożone klasy danych i enumy (`HandSelection`, `PlayMode`, `CrownType`, `ConfettiKind`, `NoteEvalState`).
3. **Parser MusicXML (`MusicXmlParser.kt`)**:
   - Obsługa `.musicxml`/`.xml` (`XmlPullParser`) oraz `.mxl` (`ZipInputStream` + `META-INF/container.xml`).
   - Odczyt: `divisions`, `key/fifths`, `time` (`beats`/`beat-type`), `clef` (G/F dla staff 1 i 2), `sound tempo` / `metronome`, nuty (`pitch`, `duration`, `chord`, `rest`, `staff`, `tie`, `dot`, `type`), znaki powtórki (`barline repeat`, `ending`).
   - Rozwijanie repetycji do płaskiej listy taktów (`measures: List<ScoreMeasure>`) z ciągłym `startBeat` i `startTimeMs` dla każdej nuty + dokładny `durationSec`.
4. **MIDI & Audio (`MidiInputManager.kt`, `PianoAudioEngine.kt`, `SongAudioPlayer.kt`)**:
   - Adaptacja `MidiInputManager` i `PianoSynthesizer` z `/mnt/dane/akordy`.
   - Dodanie precyzyjnego zegara dla **Odtwarzacza** (play, pause, seek do dowolnej milisekundy/taktu, wyciszanie konkretnej ręki, głośność metronomu osobna od głośności count-in!).
5. **Baza danych i katalog (`MuzykDatabase.kt`, `CatalogRepository.kt`)**:
   - SQLite tabele: `profiles`, `song_progress` (per `profile_id + song_id`: `best_percent`, `stars`, `attempts`), `play_sessions` (`profile_id`, `date_ymd`, `active_seconds`, `song_id`), `app_settings` (aktywny profil, `profiles_disabled`, wybrany motyw, ustawienia metronomu, URL zdalnego katalogu).
   - `CatalogRepository`: wczytywanie `assets/catalog/catalog.json`, nadpisywanie z `filesDir/catalog/`, asynchroniczna synchronizacja HTTPS z GitHuba z bezpiecznym zapisem atomowym.
6. **Zasady progresji (`ProgressionRules.kt`)**:
   - Czyste funkcje domenowe: obliczanie gwiazdek (`70/80/90`), `isPerfect100`, `isOfficialEligible(mode, hand, hasTwoHands, bpmScale, isFullRange)`, odblokowanie poziomu (`sum(stars) >= 3`), `CrownType` (`GOLD` = `9/9★`, `DIAMOND` = `3×100%`), odblokowanie schowka „Inne” (`maxUnlockedLevel >= 10`), dobór `ConfettiKind` (`GREEN`, `RED_GREEN`, `GREEN_RED_BLUE`, `GOLD`, `NONE`).
7. **Weryfikacja Fazy 0:** `./gradlew testDebugUnitTest assembleDebug` przechodzi na zielono z testami jednostkowymi `MusicXmlParser` i `ProgressionRules`.

---

### FAZA 1 — Równoległa praca Subagentów *(Orkiestrator uruchamia 4–5 niezależnych subagentów równolegle)*

Każdy subagent edytuje **wyłącznie swoje pliki** (zero konfliktów!):

| Subagent | Własność plików | Odpowiedzialność |
| :--- | :--- | :--- |
| **Subagent 1: Silnik gry i oceny** | `engine/PerformanceEvaluator.kt`, `engine/PlayTimeTracker.kt` + testy jednostkowe | Tryb Treningu (dopasowanie akordów/nut w takcie, przejście do następnego taktu, filtr ręki LH/RH/Obie). Tryb Normalny (real-time matching Note-On ±200 ms, brak przerywania, obliczanie % trafionych nut + delikatna kara za losowe nadmiarowe klawisze, oznaczanie nut `HIT` / `MISSED` po minięciu czytnika). `PlayTimeTracker` z auto-pauzą po 25 s bezczynności. |
| **Subagent 2: Renderery nut (Canvas)** | `ui/components/ScoreRollCanvas.kt`, `ui/components/BarPracticeCanvas.kt` | `ScoreRollCanvas`: stała pionowa linia czytnika (np. 25% od lewej), płynnie przesuwająca się rolka 60 FPS (wspólna dla Trybu Normalnego i Odsłuchu), 1 lub 2 pięciolinie (klucz wiolinowy + basowy), znaki przykluczowe i przygodne, kreski taktowe, numeracja taktów, pauzy, kropki, łuki, belki, kolory po minięciu czytnika (zielony/szary), gest/pasek zaznaczania A–B i seek. `BarPracticeCanvas`: wyraźny, powiększony widok bieżącego taktu (z cichym podglądem kolejnego) i przeskokiem po zaliczeniu taktu. Zero podpowiedzi przed nutą! |
| **Subagent 3: Komponenty UI gry i Konfetti** | `ui/components/MiniAudioPlayer.kt`, `ui/components/CountInDotsBar.kt`, `ui/components/MetronomeDrawer.kt`, `ui/components/ConfettiOverlay.kt`, `ui/theme/MuzykTheme.kt` | `MiniAudioPlayer`: czysty „Odtwarzacz” (suwak + Start/Stop + czas). `CountInDotsBar`: 4 duże kropki zmieniające kolor na każdym z 4 bitów wejścia. `MetronomeDrawer`: wysuwany panel (suwak głośności metronomu, suwak tempa BPM, przycisk „Przywróć tempo bazowe”). `ConfettiOverlay`: płynna animacja cząsteczek wystrzeliwanych z lewej i prawej krawędzi ekranu w dokładnie 4 wariantach kolorystycznych (`1★` zielone, `2★` czerwone+zielone, `3★` zielone+czerwone+niebieskie, `100%` złote). `MuzykTheme`: 9–10 dopracowanych motywów + funkcja zwracająca wyłącznie odblokowane + 1 następny (ukrywająca całkowitą liczbę!). |
| **Subagent 4: Ekrany nawigacji i mapy** | `ui/screens/LevelsMapScreen.kt`, `ui/screens/ExtrasVaultScreen.kt`, `ui/screens/ProfilePickerScreen.kt` | `LevelsMapScreen`: przyjazna mapa dynamicznych poziomów z `catalog.json`, po 3 kafelki na poziom, czas trwania na kafelku, gwiazdki + kolorowy napis **`100%`** pod gwiazdkami, Złota i Diamentowa Korona przy nagłówku poziomu, „Odtwarzacz” na KAŻDYM kafelku (także zablokowanym), wejście do schowka „Inne” (z kłódką przed poziomem 10, z Odtwarzaczem na liście, odblokowane na poziomie 10), górny baner „Odblokowano nowy poziom!”. `ExtrasVaultScreen`: prosta lista utworów z czasem trwania i Odtwarzaczem. `ProfilePickerScreen`: wybór awatara (pokazywany tylko gdy >1 profil i profile włączone). |
| **Subagent 5: Ekran gry, Ustawienia i Statystyki** | `ui/screens/SongPlayScreen.kt`, `ui/screens/SettingsScreen.kt`, `ui/screens/StatsScreen.kt` | `SongPlayScreen`: układ zoptymalizowany pod poziom (telefon + tablet), przełącznik Tryb Treningu / Tryb Normalny / Odsłuch, wybór ręki (LH/Obie/RH), pasek wyboru taktu startowego i pętli A–B, przycisk otwierający `MetronomeDrawer`, przycisk Restart, 4 kropki count-in, neutralne okienko „Spróbuj jeszcze raz” (<70%, z wyróżnieniem nowego rekordu) oraz okienko sukcesu z % i `ConfettiOverlay` (oraz informacją gdy 1 ręka / zwolnione tempo nie zostało zapisane). `SettingsScreen`: profile (dodawanie, zmiana, przełącznik „Wyłącz profile” bez kasowania danych), ustawienia metronomu i wejścia 4-bitowego, Tajemnicze Motywy, przycisk „Sprawdź nowe utwory (GitHub)” + ukryty wiersz „Statystyki gry” prowadzący do `StatsScreen`. |

---

### FAZA 2 — Integracja w ViewModel i MainActivity *(Orkiestrator lub dedykowany Subagent Integracyjny)*
- Spięcie wszystkich ekranów i silników w `MuzykViewModel.kt` i `MainActivity.kt`.
- Obsługa cyklu życia: `FLAG_KEEP_SCREEN_ON` w ekranie gry/odsłuchu, zatrzymanie audio i pauza licznika czasu przy minimalizacji aplikacji (`ON_PAUSE`), płynne przełączanie odtwarzacza (włączenie Odtwarzacza na innej piosence zatrzymuje poprzednią).
- Sprawdzenie zachowania na starcie: pomijanie `ProfilePickerScreen`, gdy 1 profil lub „Wyłącz profile” = `true`.

---

### FAZA 3 — Testy automatyczne, QA i instalacja na telefonie
1. **Testy jednostkowe (JUnit):**
   - `MusicXmlParserTest`: parsowanie `.musicxml` i `.mxl`, 1 i 2 pięciolinie, akordy, pauzy, kropki, łuki, rozwijanie repetycji, obliczanie czasu trwania `durationSec`.
   - `ProgressionRulesTest`: gwiazdki `69/70/79/80/89/90/100`, odblokowanie poziomu z `70+70+70` i z `90`, Złota Korona (`9/9★`), Diamentowa Korona (`3×100%`), odblokowanie „Inne” na poziomie 10, brak zapisu dla 1 ręki / <100% tempa / pętli, dokładne mapowanie 4 wariantów konfetti.
   - `MysteryThemeAndProfileTest`: lista motywów nigdy nie ujawnia łącznej liczby (tylko odblokowane + 1 następny), wyłączenie profili zachowuje wszystkie rekordy w bazie, warunek pomijania ekranu wyboru profilu na starcie.
   - `PerformanceEvaluatorTest`: trafienia w oknie czasowym Trybu Normalnego, Tryb Treningu takt-po-takcie, filtr lewej i prawej ręki.
2. **Weryfikacja na fizycznym telefonie + pianino MIDI:**
   - `./gradlew testDebugUnitTest assembleDebug` → `BUILD SUCCESSFUL`, 0 błędów.
   - `adb install -r` na podłączony telefon i test na prawdziwych plikach MusicXML wrzuconych przez użytkownika do `/mnt/dane/Muzyk/songs/`.

---

## 5. Checklist gotowości przed uruchomieniem Orkiestratora
- [x] Wygenerowano 30 testowych utworów `.musicxml` (10 poziomów × 3 utwory) + 3 bonusowe w schowku „Inne” w `/mnt/dane/Muzyk/songs/` oraz zsynchronizowano `/mnt/dane/Muzyk/catalog.json` i `app/src/main/assets/catalog/`.
- [x] **Faza 0 (Fundament) ZAKOŃCZONA I ZWERYFIKOWANA:** `./gradlew testDebugUnitTest assembleDebug` → `BUILD SUCCESSFUL`, `MuzykFoundationTest`: `tests="5" failures="0" errors="0"`, 0 ostrzeżeń kompilatora.
- [ ] **Następny krok dla Orkiestratora:** uruchomić równolegle **Subagentów 1–5** z tabeli własności plików (Faza 1), następnie spiąć `MuzykViewModel` + `MainActivity` (Faza 2) i uruchomić pełne testy + instalację APK (Faza 3).
