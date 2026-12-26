#!/usr/bin/env python3
"""
Muzyk MIDI Bridge (Komputer -> Telefon / Tablet Android)
Przesyła nuty MIDI na żywo z pianina cyfrowego podłączonego do komputera
do aplikacji Muzyk na Androidzie:
  - przez domowe Wi-Fi (UDP broadcast na porcie 5004 lub --target <IP_TELEFONU>)
  - przez kabel USB do komputera (opcjonalny tunel adb forward tcp:5004)

Na Linuxie działa natywnie z ALSA (aconnect + aseqdump, bez dodatkowych paczek Pythona).
Na Windows / macOS (lub gdy brak aseqdump) używa opcjonalnej biblioteki mido + python-rtmidi.

Przykłady:
  python3 midi_bridge.py
  python3 midi_bridge.py --target 192.168.1.50
  python3 midi_bridge.py --list
"""

import argparse
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time

PORT = 5004
NOTE_NAMES = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]
PIANO_KEYWORDS = (
    "ARIUS",
    "YAMAHA",
    "ROLAND",
    "KAWAI",
    "CASIO",
    "PIANO",
    "CLAVINOVA",
    "DIGITAL",
    "KEY",
)


def midi_to_name(note: int) -> str:
    return f"{NOTE_NAMES[note % 12]}{(note // 12) - 1}"


def find_adb() -> str | None:
    found = shutil.which("adb")
    if found:
        return found
    adb_name = "adb.exe" if os.name == "nt" else "adb"
    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk_root = os.environ.get(env_var)
        if sdk_root:
            candidate = os.path.join(sdk_root, "platform-tools", adb_name)
            if os.path.isfile(candidate) and os.access(candidate, os.X_OK):
                return candidate
    return None


def try_setup_adb_forward() -> bool:
    adb = find_adb()
    if not adb:
        return False
    try:
        res = subprocess.run(
            [adb, "forward", f"tcp:{PORT}", f"tcp:{PORT}"],
            capture_output=True,
            text=True,
            timeout=3,
        )
        return res.returncode == 0
    except Exception:
        return False


def has_alsa_tools() -> bool:
    return shutil.which("aconnect") is not None and shutil.which("aseqdump") is not None


def detect_alsa_ports() -> list[tuple[str, str]]:
    """Zwraca listę (port_id, nazwa) dla sprzętowych portów wejściowych ALSA MIDI."""
    out = subprocess.check_output(["aconnect", "-i"], text=True, stderr=subprocess.DEVNULL)
    ports: list[tuple[str, str]] = []
    cur_client: int | None = None
    cur_name = ""
    for line in out.splitlines():
        m_client = re.match(r"client\s+(\d+):\s+'([^']+)'", line)
        if m_client:
            cur_client = int(m_client.group(1))
            cur_name = m_client.group(2).strip()
            continue
        m_port = re.match(r"\s+(\d+)\s+'([^']+)'", line)
        if m_port and cur_client is not None:
            if cur_client >= 16 and "Midi Through" not in cur_name:
                label = m_port.group(2).strip() or cur_name
                ports.append((f"{cur_client}:{m_port.group(1)}", label))

    def sort_key(item: tuple[str, str]) -> tuple[int, str]:
        name_u = item[1].upper()
        if any(k in name_u for k in PIANO_KEYWORDS):
            return (0, item[0])
        return (1, item[0])

    ports.sort(key=sort_key)
    return ports


class Sender:
    def __init__(self, target_ip: str | None = None, device_name: str = "Pianino MIDI"):
        self.device_name = device_name
        self.target_ip = target_ip
        self.lock = threading.Lock()
        self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.udp.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        self.tcp: socket.socket | None = None
        self.last_tcp_try = 0.0

    def _ensure_tcp_locked(self) -> bool:
        if self.tcp is not None:
            return True
        now = time.time()
        if now - self.last_tcp_try < 2.0:
            return False
        self.last_tcp_try = now
        try:
            sock = socket.create_connection(("127.0.0.1", PORT), timeout=0.3)
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            self.tcp = sock
            self.tcp.sendall(f"HELLO {self.device_name}\n".encode("utf-8"))
            print("[USB-ADB] Połączono z aplikacją Muzyk przez kabel USB!")
            return True
        except Exception:
            self.tcp = None
            return False

    def send_line(self, line: str) -> None:
        payload = (line + "\n").encode("utf-8")
        with self.lock:
            sent_tcp = False
            if self._ensure_tcp_locked() and self.tcp is not None:
                try:
                    self.tcp.sendall(payload)
                    sent_tcp = True
                except Exception:
                    try:
                        self.tcp.close()
                    except Exception:
                        pass
                    self.tcp = None

            if not sent_tcp or self.target_ip:
                try:
                    self.udp.sendto(payload, ("255.255.255.255", PORT))
                except Exception:
                    pass
                if self.target_ip:
                    try:
                        self.udp.sendto(payload, (self.target_ip, PORT))
                    except Exception:
                        pass

    def close(self) -> None:
        with self.lock:
            if self.tcp is not None:
                try:
                    self.tcp.close()
                except Exception:
                    pass
                self.tcp = None
            try:
                self.udp.close()
            except Exception:
                pass


def print_connection_banner(adb_ok: bool, target_ip: str | None) -> None:
    if adb_ok:
        print(f"Tunel USB (adb forward tcp:{PORT}) AKTYWNY — połączenie przez kabel USB.")
    else:
        dest = f"Wi-Fi (UDP broadcast, port {PORT}"
        if target_ip:
            dest += f" oraz {target_ip}"
        dest += ")"
        print(f"Wysyłam przez {dest}.")
    print("Naciśnij kilka klawiszy na pianinie (Ctrl+C = koniec).\n")


def run_alsa_bridge(args: argparse.Namespace) -> None:
    ports = detect_alsa_ports()
    if args.list:
        if not ports:
            print("Nie wykryto żadnych wejściowych portów MIDI (ALSA).")
        else:
            print("Dostępne urządzenia MIDI (ALSA):")
            for port_id, name in ports:
                print(f"  {port_id}  ->  {name}")
        return

    if args.port:
        matched = [p for p in ports if p[0] == args.port or args.port.lower() in p[1].lower()]
        if matched:
            port_arg = ",".join(p[0] for p in matched)
            chosen_name = matched[0][1] if len(matched) == 1 else f"{matched[0][1]} (+{len(matched) - 1})"
        else:
            port_arg = args.port
            chosen_name = f"MIDI ({args.port})"
    elif ports:
        port_arg = ",".join(p for p, _ in ports)
        chosen_name = ports[0][1] if len(ports) == 1 else f"{ports[0][1]} (+{len(ports) - 1})"
        print("Wykryte urządzenia MIDI (nasłuchuję wszystkich jednocześnie):")
        for port_id, name in ports:
            print(f"  {port_id}  ->  {name}")
    else:
        print("Nie wykryto żadnego pianina ani klawiatury MIDI.")
        print("Podłącz instrument i uruchom ponownie (lista portów: aconnect -i).")
        sys.exit(1)

    adb_ok = try_setup_adb_forward()
    print_connection_banner(adb_ok, args.target)

    sender = Sender(target_ip=args.target, device_name=chosen_name)
    sender.send_line(f"HELLO {chosen_name}")

    re_note_on = re.compile(r"Note on\s+\d+,\s*note\s+(\d+),\s*velocity\s+(\d+)", re.IGNORECASE)
    re_note_off = re.compile(r"Note off\s+\d+,\s*note\s+(\d+)", re.IGNORECASE)
    re_cc = re.compile(r"Control change\s+\d+,\s*controller\s+(\d+),\s*value\s+(\d+)", re.IGNORECASE)

    cmd = ["aseqdump", "-p", port_arg]
    if shutil.which("stdbuf"):
        cmd = ["stdbuf", "-oL"] + cmd

    proc = subprocess.Popen(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        bufsize=1,
    )

    last_hello = time.time()
    try:
        assert proc.stdout is not None
        for line in proc.stdout:
            now = time.time()
            if now - last_hello > 3.0:
                sender.send_line(f"HELLO {chosen_name}")
                last_hello = now

            m_on = re_note_on.search(line)
            if m_on:
                note = int(m_on.group(1))
                vel = int(m_on.group(2))
                if vel > 0:
                    sender.send_line(f"ON {note} {vel}")
                    print(f"  ON   {midi_to_name(note):<4} (MIDI {note}, vel {vel})", flush=True)
                else:
                    sender.send_line(f"OFF {note}")
                continue

            m_off = re_note_off.search(line)
            if m_off:
                note = int(m_off.group(1))
                sender.send_line(f"OFF {note}")
                continue

            m_cc = re_cc.search(line)
            if m_cc:
                cc = int(m_cc.group(1))
                val = int(m_cc.group(2))
                if cc == 64:
                    sender.send_line(f"CC 64 {val}")
                    print(f"  Sustain {'DOWN' if val >= 64 else 'UP'}", flush=True)
    except KeyboardInterrupt:
        print("\nZakończono mostek MIDI.")
    finally:
        proc.terminate()
        sender.close()


def run_mido_bridge(args: argparse.Namespace) -> None:
    try:
        import mido
    except ImportError:
        print("Nie znaleziono narzędzi ALSA (aconnect/aseqdump) ani biblioteki Python 'mido'.")
        print("Zainstaluj:")
        print("  - Linux:   sudo apt install alsa-utils")
        print("  - Windows/macOS:  pip install mido python-rtmidi")
        sys.exit(1)

    input_names = list(mido.get_input_names())
    if args.list:
        if not input_names:
            print("Nie wykryto żadnych wejściowych urządzeń MIDI.")
        else:
            print("Dostępne urządzenia MIDI:")
            for name in input_names:
                print(f"  {name}")
        return

    if args.port:
        selected = [n for n in input_names if args.port.lower() in n.lower()]
        if not selected:
            print(f"Nie znaleziono urządzenia MIDI pasującego do: {args.port}")
            print("Użyj --list, aby zobaczyć dostępne urządzenia.")
            sys.exit(1)
    else:
        selected = [n for n in input_names if "Midi Through" not in n] or input_names

    if not selected:
        print("Nie wykryto żadnego pianina ani klawiatury MIDI.")
        sys.exit(1)

    selected.sort(key=lambda n: (0 if any(k in n.upper() for k in PIANO_KEYWORDS) else 1, n))
    chosen_name = selected[0] if len(selected) == 1 else f"{selected[0]} (+{len(selected) - 1})"
    print("Wykryte urządzenia MIDI:")
    for name in selected:
        print(f"  {name}")

    adb_ok = try_setup_adb_forward()
    print_connection_banner(adb_ok, args.target)

    sender = Sender(target_ip=args.target, device_name=chosen_name)
    sender.send_line(f"HELLO {chosen_name}")
    last_hello = [time.time()]

    def handle_message(msg) -> None:
        if msg.type == "note_on":
            if msg.velocity > 0:
                sender.send_line(f"ON {msg.note} {msg.velocity}")
                print(f"  ON   {midi_to_name(msg.note):<4} (MIDI {msg.note}, vel {msg.velocity})", flush=True)
            else:
                sender.send_line(f"OFF {msg.note}")
        elif msg.type == "note_off":
            sender.send_line(f"OFF {msg.note}")
        elif msg.type == "control_change" and msg.control == 64:
            sender.send_line(f"CC 64 {msg.value}")
            print(f"  Sustain {'DOWN' if msg.value >= 64 else 'UP'}", flush=True)

    opened_ports = []
    try:
        for name in selected:
            opened_ports.append(mido.open_input(name, callback=handle_message))
        while True:
            time.sleep(0.5)
            now = time.time()
            if now - last_hello[0] > 3.0:
                sender.send_line(f"HELLO {chosen_name}")
                last_hello[0] = now
    except KeyboardInterrupt:
        print("\nZakończono mostek MIDI.")
    finally:
        for port in opened_ports:
            try:
                port.close()
            except Exception:
                pass
        sender.close()


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Mostek MIDI z komputera do aplikacji Muzyk na Androidzie (port 5004)."
    )
    parser.add_argument(
        "--list",
        action="store_true",
        help="Wyświetla listę wykrytych urządzeń wejściowych MIDI i kończy działanie.",
    )
    parser.add_argument(
        "--port",
        help="Opcjonalny konkretny port ALSA (np. 28:0) lub fragment nazwy urządzenia MIDI. Domyślnie nasłuchuje wszystkich.",
    )
    parser.add_argument(
        "--target",
        help="Opcjonalny adres IP telefonu/tabletu w sieci Wi-Fi (np. 192.168.1.50).",
    )
    args = parser.parse_args()

    if has_alsa_tools():
        run_alsa_bridge(args)
    else:
        run_mido_bridge(args)


if __name__ == "__main__":
    main()
