# Muzyk (iOS — iPhone & iPad)

Prosta i przyjazna aplikacja do nauki gry na pianinie dla dzieci i początkujących — port 1:1 wersji Android w natywnym **Swift + SwiftUI** (iOS 16.0+).

> Wersja Android znajduje się na gałęzi [`main`](https://github.com/alternator0/Muzyk/tree/main).

## Instalacja (niepodpisany plik `.ipa`)

Aplikacja jest dystrybuowana jako niepodpisany plik **`Muzyk-iOS.ipa`** w zakładce [Releases](https://github.com/alternator0/Muzyk/releases) (tagi `ios-v*`). Możesz ją zainstalować bez płatnego konta Apple Developer za pomocą jednego z darmowych narzędzi:

1. **SideStore / AltStore** — pobierz `Muzyk-iOS.ipa` na iPhone'a/iPada, otwórz aplikację SideStore/AltStore → *My Apps* → `+` i wybierz plik `.ipa`.
2. **Sideloadly** (Windows/macOS) — podłącz iPhone'a/iPada kablem, przeciągnij `Muzyk-iOS.ipa` do okna Sideloadly i kliknij *Start*.

## Podłączanie pianina (MIDI)

- **Kabel USB-C / Lightning (CoreMIDI)** — podłącz pianino cyfrowe bezpośrednio do iPhone'a lub iPada (na Lightning potrzebna jest przejściówka Apple Camera Adapter). Aplikacja wykrywa pianino automatycznie.
- **Bluetooth MIDI** — po sparowaniu w ustawieniach iOS/aplikacji producenta pianino pojawia się automatycznie jako urządzenie CoreMIDI.
- **Z komputera po sieci (`midi-bridge`)** — jeśli pianino jest podłączone do komputera, użyj skryptu [`midi-bridge/midi_bridge.py`](midi-bridge/README.md) (UDP/TCP, port `5004`).

## Funkcje

- **Poziomy i gwiazdki** — 1★ od 70%, 2★ od 80%, 3★ od 90%; 3★ łącznie odblokowują kolejny poziom.
- **Złota i Diamentowa Korona** — za 3★ lub 100% na wszystkich utworach w poziomie.
- **Odtwarzacz** — odsłuch wszystkich utworów (także zablokowanych) bezpośrednio z kafelka.
- **Tryb Treningu** — powiększony takt z płynnym przejściem, start od razu bez odliczania, automatyczna pętla `A–B`.
- **Tryb Normalny** — płynąca rolka nut z obowiązkowym wejściem 4 uderzeń, wyborem ręki i 4 progami konfetti.
- **Własne nuty** — import plików `.musicxml`, `.xml` i `.mxl` z aplikacji *Pliki*.
- **Kalibracja opóźnienia**, **Profile graczy** (bezpieczne wyłączanie bez usuwania postępów), **Tajemnicze Motywy** oraz **Statystyki gry** w *Ustawieniach*.
- **Nowe utwory (GitHub)** — synchronizacja katalogu `catalog.json` bezpośrednio z gałęzi `main`.

## Autor i licencja

Autor: **Konrad Frączek** (`konrad.fraczek@protonmail.com`)  
Licencja: [MIT](LICENSE)

Glify muzyczne wykorzystują **Bravura (SMuFL)** (OFL), a próbki fortepianu pochodzą z **Salamander Grand Piano** (CC BY 3.0).
