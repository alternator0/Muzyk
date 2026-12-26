# Muzyk

Aplikacja na Androida (Kotlin + Jetpack Compose) do nauki gry na pianinie z obsługą klawiatury USB-MIDI i plików nutowych MusicXML / MXL.

## Funkcje
- Obsługa fortepianu cyfrowego przez kabel USB-MIDI (oraz mostek TCP).
- Czytanie plików `.musicxml`, `.xml` i `.mxl` (w tym partii fortepianowych, przedtaktów, powtórek i wolt).
- Trzy tryby: **Trening** (takt po takcie z płynnym przesuwaniem i auto-pętlą A–B), **Normalny** (stałe tempo, 4 uderzenia wstępne, ocena) oraz **Odsłuch** (**Odtwarzacz**).
- Folder **Własne** — import własnych utworów MusicXML działających offline.
- Kalibracja opóźnienia (5 zielonych mignięć) i ręczne dostrajanie tolerancji.
- Profile graczy (możliwość bezpiecznego wyłączenia bez usuwania postępów), poziomy, gwiazdki, korony, konfetti i tajemnicze motywy.
- Ukryte statystyki gry w **Ustawieniach**.
- **Ręczna aktualizacja z GitHub Releases** w **Ustawieniach** — bez sklepu Google Play i bez żadnych powiadomień.

## Zrzuty ekranu

### Tryb Treningu (pełny ekran podczas grania)
![Tryb Treningu](docs/screenshots/02_practice_mode.png)

### Tryb Normalny (rolka nut i pętla A–B)
![Tryb Normalny](docs/screenshots/03_normal_roll.png)

| Mapa poziomów | Ustawienia |
| :---: | :---: |
| ![Mapa poziomów](docs/screenshots/01_levels_map.png) | ![Ustawienia](docs/screenshots/04_settings.png) |

## Autor
konrad.fraczek@protonmail.com

## Licencja
Kod źródłowy projektu udostępniany jest na licencji **MIT** — zobacz plik [`LICENSE`](LICENSE) (© 2026 Konrad Frączek).

### Zasoby zewnętrzne
- Próbki fortepianu **Salamander Grand Piano** autorstwa Alexandra Holma — licencja **CC-BY-3.0**.
- Kształty glifów nutowych **Bravura (SMuFL)** autorstwa Steinberg Media Technologies — licencja **SIL OFL 1.1**.
