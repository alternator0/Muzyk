# Muzyk (Windows i Linux)

Aplikacja desktopowa na **Windows (10 / 11, 64-bit)** i **Linux (64-bit)** do nauki gry na pianinie z prawdziwym pianinem cyfrowym i plikami nutowymi MusicXML / MXL.

> Szukasz innej platformy? Zobacz gałąź [`main`](https://github.com/alternator0/Muzyk/tree/main) (Android) lub [`ios`](https://github.com/alternator0/Muzyk/tree/ios) (iPhone / iPad).

## Instalacja

### Windows (10 / 11, 64-bit)
1. Pobierz najnowszy plik instalatora **`Muzyk-Windows-*.msi`** z zakładki [**Releases**](https://github.com/alternator0/Muzyk/releases) (tag `windows-v*`).
2. Uruchom instalator — instaluje się dla bieżącego użytkownika (bez uprawnień administratora), dodaje skrót na Pulpicie i w menu Start oraz zawiera wbudowane środowisko uruchomieniowe (nie wymaga osobnej instalacji Javy).

### Linux (64-bit)
- **Debian / Ubuntu / Linux Mint (`.deb`)**:
  1. Pobierz **`Muzyk-Linux-*-amd64.deb`** z zakładki [**Releases**](https://github.com/alternator0/Muzyk/releases).
  2. Zainstaluj poleceniem (dodaje wpis w menu aplikacji i zawiera wbudowane środowisko — bez ręcznej instalacji Javy):
     ```bash
     sudo apt install ./Muzyk-Linux-1.0.0-amd64.deb
     ```
- **Inne dystrybucje (Arch, Fedora itd. — paczka przenośna `.tar.gz`)**:
  1. Pobierz **`Muzyk-Linux-*-x86_64.tar.gz`** z zakładki [**Releases**](https://github.com/alternator0/Muzyk/releases).
  2. Rozpakuj archiwum i uruchom `./Muzyk/bin/Muzyk`.
- **Uruchomienie ze źródeł (opcjonalnie, wymaga JDK 17+)**:
  ```bash
  ./gradlew run
  ```

### Pianino USB-MIDI
Podłącz pianino cyfrowe kablem **USB** do komputera — aplikacja wykrywa urządzenie automatycznie co 2 sekundy (plug & play na Windows i Linux/ALSA).

## Funkcje
- Obsługa pianina cyfrowego bezpośrednio przez **USB-MIDI** (plug & play, automatyczne ponowne wykrywanie po podłączeniu kabla).
- Czytanie plików `.musicxml`, `.xml` i `.mxl` (partie fortepianowe na dwie ręce, przedtakty, łuki, powtórki i wolty).
- Trzy tryby: **Trening** (takt po takcie z płynnym przesuwaniem i auto-pętlą A–B), **Normalny** (stałe tempo, 4 uderzenia wstępne, ocena) oraz **Odsłuch** (**Odtwarzacz**).
- Folder **Własne** — dodawanie własnych plików MusicXML z dysku działających w pełni offline.
- Kalibracja opóźnienia (5 zielonych mignięć) i ręczna regulacja tolerancji.
- Profile graczy (z możliwością wyłączenia bez usuwania postępów), poziomy, gwiazdki, korony, konfetti i tajemnicze motywy.
- Statystyki gry oraz **ręczne sprawdzanie aktualizacji** w **Ustawieniach** (bez powiadomień i bez sprawdzania w tle).
- Dane i postępy zapisywane są lokalnie w:
  - Windows: `%APPDATA%\Muzyk\muzyk_data.json`
  - Linux: `~/.muzyk/muzyk_data.json`

## Zrzuty ekranu (wygląd wspólny z wersją mobilną)

### Tryb Treningu (pełny ekran podczas grania)
![Tryb Treningu](docs/screenshots/02_practice_mode.png)

### Tryb Normalny (rolka nut i pętla A–B)
![Tryb Normalny](docs/screenshots/03_normal_roll.png)

| Mapa poziomów | Ustawienia |
| :---: | :---: |
| ![Mapa poziomów](docs/screenshots/01_levels_map.png) | ![Ustawienia](docs/screenshots/04_settings.png) |

## Autor
Konrad Frączek (`konrad.fraczek@protonmail.com`)

## Licencja
Kod źródłowy projektu udostępniany jest na licencji **MIT** — zobacz plik [`LICENSE`](LICENSE) (© 2026 Konrad Frączek).

### Zasoby zewnętrzne
- Próbki fortepianu **Salamander Grand Piano** autorstwa Alexandra Holma — licencja **CC-BY-3.0**.
- Kształty glifów nutowych **Bravura (SMuFL)** autorstwa Steinberg Media Technologies — licencja **SIL OFL 1.1**.
