# Muzyk

Aplikacja na Androida (8.0+) do nauki gry na pianinie z prawdziwym pianinem cyfrowym i plikami nutowymi MusicXML / MXL.

## Instalacja
1. Pobierz najnowszy plik `.apk` z zakładki **Releases** na GitHubie.
2. Zainstaluj go na telefonie lub tablecie z Androidem.
3. Podłącz pianino cyfrowe kablem **USB-OTG** bezpośrednio do telefonu — albo przesyłaj nuty z komputera (przez Wi-Fi / USB) za pomocą opcjonalnego skryptu w folderze [`midi-bridge/`](midi-bridge/).

## Funkcje
- Obsługa pianina cyfrowego przez **USB-MIDI** (plug & play) oraz opcjonalny mostek z komputera — [`midi-bridge/`](midi-bridge/).
- Czytanie plików `.musicxml`, `.xml` i `.mxl` (partie fortepianowe na dwie ręce, przedtakty, łuki, powtórki i wolty).
- Trzy tryby: **Trening** (takt po takcie z płynnym przesuwaniem i auto-pętlą A–B), **Normalny** (stałe tempo, 4 uderzenia wstępne, ocena) oraz **Odsłuch** (**Odtwarzacz**).
- Folder **Własne** — dodawanie własnych plików MusicXML działających w pełni offline.
- Kalibracja opóźnienia (5 zielonych mignięć) i ręczna regulacja tolerancji.
- Profile graczy (z możliwością wyłączenia bez usuwania postępów), poziomy, gwiazdki, korony, konfetti i tajemnicze motywy.
- Statystyki gry oraz **ręczna aktualizacja aplikacji** w **Ustawieniach** (bez sklepu Google Play i bez powiadomień).

## Zrzuty ekranu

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
