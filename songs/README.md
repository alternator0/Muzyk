# Folder na nuty (`songs/`)

Tutaj wrzucaj swoje pliki nutowe w formacie **`.musicxml`**, **`.xml`** lub skompresowanym **`.mxl`** (np. wyeksportowane z MuseScore).

## Jak dodawać utwory
1. Wrzuć plik do tego folderu (np. `wlazl_kotek.musicxml` albo `pirates.mxl`).
2. Dopisz wpis w pliku `../catalog.json`:
   - do sekcji **`levels`** (po 3 utwory w jednym poziomie — aplikacja sama utworzy tyle poziomów, ile wpiszesz w `catalog.json`), albo
   - do sekcji **`extras`** (schowek **„Inne”**, który odblokowuje się po dotarciu do poziomu 10).
3. Pole `durationSec` jest opcjonalne — aplikacja potrafi sama dokładnie wyliczyć długość utworu z pliku MusicXML, a wartość z `catalog.json` służy jedynie jako szybki podgląd zanim plik zostanie otwarty.

## Jak wrzucić później na GitHuba (zdalne aktualizacje)
1. Wrzuć zawartość `catalog.json` oraz folderu `songs/` do publicznego repozytorium na GitHubie.
2. Wklej bazowy adres RAW repozytorium (np. `https://raw.githubusercontent.com/<uzytkownik>/<repo>/main/`) do stałej `REMOTE_CATALOG_BASE_URL` w aplikacji (lub w Ustawieniach).
3. Od tego momentu wystarczy wrzucać nowe pliki `.musicxml` i dopisywać je do `catalog.json` na GitHubie — aplikacja sama je wykryje i pobierze bez aktualizowania APK.
