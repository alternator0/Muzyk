# MIDI Bridge (komputer -> telefon / tablet)

Skrypt `midi_bridge.py` pozwala podłączyć pianino cyfrowe do komputera i przesyłać grane nuty na żywo do aplikacji **Muzyk** na Androidzie — przydatne, gdy nie masz kabla USB-OTG do telefonu albo chcesz korzystać z klawiatury podpiętej do PC.

## Jak połączyć telefon z komputerem
1. **Przez domowe Wi-Fi** (najprościej): podłącz komputer i telefon do tej samej sieci Wi-Fi. Skrypt wysyła dane na porcie **UDP `5004`** (broadcast oraz opcjonalnie bezpośrednio na IP telefonu przez `--target`).
2. **Przez kabel USB do komputera** (najniższe opóźnienie): jeśli masz zainstalowane `adb` i włączone debugowanie USB, skrypt sam zestawi tunel `tcp:5004`.

## Uruchomienie

### Linux
Wymagany jest Python 3 oraz pakiet `alsa-utils` (bez dodatkowych bibliotek Pythona):
```bash
python3 midi_bridge.py
```
Albo bezpośrednio na IP telefonu w Wi-Fi:
```bash
python3 midi_bridge.py --target 192.168.1.50
```

### Windows / macOS
Wymagany jest Python 3 oraz biblioteki `mido` i `python-rtmidi`:
```bash
pip install mido python-rtmidi
python midi_bridge.py --target 192.168.1.50
```

## Opcje
- `--list` — wyświetla listę wykrytych urządzeń MIDI i kończy działanie.
- `--port <port lub nazwa>` — wybiera konkretne urządzenie (domyślnie skrypt nasłuchuje wszystkich podłączonych klawiatur MIDI jednocześnie).
- `--target <IP>` — wysyła zdarzenia bezpośrednio na adres IP telefonu/tabletu (pomaga, gdy router lub zapora blokuje ruch broadcast).

## Jeśli telefon nie odbiera nut przez Wi-Fi
- Sprawdź, czy komputer i telefon są w tej samej sieci Wi-Fi (bez izolacji klientów).
- Uruchom skrypt z parametrem `--target <IP_TELEFONU>`.
- Zezwól w zaporze systemowej na ruch wychodzący na porcie **UDP `5004`**.
