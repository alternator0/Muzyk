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

## Licencja
Kod źródłowy projektu udostępniany jest na licencji **MIT** — zobacz plik [`LICENSE`](LICENSE).

### Zasoby zewnętrzne
- Próbki fortepianu **Salamander Grand Piano** autorstwa Alexandra Holma — licencja **CC-BY-3.0**.
- Kształty glifów nutowych **Bravura (SMuFL)** autorstwa Steinberg Media Technologies — licencja **SIL OFL 1.1**.

## Publikowanie aktualizacji przez GitHub Releases (dla rodziny / znajomych)
1. **Jednorazowo utwórz klucz podpisywania APK** (ważne: podpisuj każdą kolejną wersję tym samym kluczem, żeby Android aktualizował aplikację bez usuwania danych i profili):
   ```bash
   keytool -genkeypair -v -keystore muzyk-release.jks -alias muzyk -keyalg RSA -keysize 2048 -validity 10000
   ```
   Utwórz plik `keystore.properties` w głównym folderze (jest w `.gitignore` i **nie** trafi na GitHuba):
   ```properties
   storeFile=../sciezka/do/muzyk-release.jks
   storePassword=TWOJE_HASLO
   keyAlias=muzyk
   keyPassword=TWOJE_HASLO
   ```
2. *(Opcjonalnie)* Wpisz swoje repozytorium w `gradle.properties`, żeby było domyślnie uzupełnione w Ustawieniach na wszystkich telefonach:
   ```properties
   MUZYK_GITHUB_REPO=twoj-login/Muzyk
   ```
3. Przy każdej nowej wersji zwiększ `versionCode` i `versionName` w `app/build.gradle.kts`, a następnie zbuduj APK:
   ```bash
   ./gradlew assembleRelease
   ```
4. Na GitHubie utwórz nowe **Release** z tagiem np. `v1.1` i dołącz plik `app/build/outputs/apk/release/app-release.apk`.
5. Na telefonie wejdź w **Ustawienia → Aktualizacja aplikacji (GitHub) → Aktualizuj aplikację**. Aplikacja nie wysyła żadnych powiadomień i nie sprawdza aktualizacji w tle.
