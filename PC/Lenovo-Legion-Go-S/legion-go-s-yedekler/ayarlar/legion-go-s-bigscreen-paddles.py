#!/usr/bin/env python3
"""
Lenovo Legion Go S — KDE Plasma / KDE Bigscreen Y1 & Y2 Arka Tuş Servisi
=========================================================================
- Y1 (Kısa basış) : Son Görevler Gösterici / Genel Bakış (KWin Overview)
- Y1 (Uzun basış) : Uygulama Başlatıcı / Bigscreen Ana Ekran
- Y2 (Kısa basış) : Aktif Programı / Pencereyi Kapat (KWin Window Close / Alt+F4)
- Y2 (Uzun basış) : Donmuş Pencereyi Zorla Kapat (KWin Kill Window)

Tüm kullanıcı adları ve tüm KDE Plasma 6 / Bigscreen (Wayland & X11) sürümleriyle uyumludur.
Test modu: legion-go-s-bigscreen-paddles.py --test
"""

import argparse
import configparser
import os
import select
import shutil
import signal
import subprocess
import sys
import time

try:
    import evdev
    from evdev import ecodes
except ImportError:
    print("[HATA] python3-evdev kurulu değil! Kurmak için: sudo dnf install -y python3-evdev", file=sys.stderr)
    sys.exit(1)

# Varsayılan Y1 (Sol arka tuş / L4) ve Y2 (Sağ arka tuş / R4) evdev tuş kodları
# HHD (Xbox / DualSense / Legion Go S) ve kernel sürücülerinin ürettiği tüm yaygın kodlar:
DEFAULT_Y1_CODES = {
    704,  # BTN_TRIGGER_HAPPY1 (L4 / Y1)
    706,  # BTN_TRIGGER_HAPPY3
    544,  # BTN_GRIPL
    185,  # KEY_F15
}
DEFAULT_Y2_CODES = {
    705,  # BTN_TRIGGER_HAPPY2 (R4 / Y2)
    707,  # BTN_TRIGGER_HAPPY4
    545,  # BTN_GRIPR
    186,  # KEY_F16
}

LONG_PRESS_SEC = 0.65
DEVICE_KEYWORDS = ("handheld daemon", "legion", "xbox", "dualsense", "controller", "gamepad", "1a86")

RUNNING = True


def handle_sig(signum, frame):
    global RUNNING
    RUNNING = False


signal.signal(signal.SIGINT, handle_sig)
signal.signal(signal.SIGTERM, handle_sig)


def find_qdbus():
    for name in ("qdbus-qt6", "qdbus6", "qdbus"):
        path = shutil.which(name)
        if path:
            return path
    return None


QDBUS = find_qdbus()


def load_custom_codes():
    y1 = set(DEFAULT_Y1_CODES)
    y2 = set(DEFAULT_Y2_CODES)
    conf_path = os.path.expanduser("~/.config/legion-go-s-paddles.conf")
    if os.path.isfile(conf_path):
        cfg = configparser.ConfigParser()
        try:
            cfg.read(conf_path)
            if cfg.has_option("paddles", "y1_codes"):
                y1 = {int(x.strip()) for x in cfg.get("paddles", "y1_codes").split(",") if x.strip().isdigit()}
            if cfg.has_option("paddles", "y2_codes"):
                y2 = {int(x.strip()) for x in cfg.get("paddles", "y2_codes").split(",") if x.strip().isdigit()}
        except Exception as exc:
            print(f"[UYARI] {conf_path} okunamadı: {exc}", file=sys.stderr)
    return y1, y2


def invoke_kwin_shortcut(shortcut_name):
    if not QDBUS:
        print("[UYARI] qdbus-qt6 / qdbus6 bulunamadı!", file=sys.stderr)
        return
    try:
        subprocess.run(
            [QDBUS, "org.kde.kglobalaccel", "/component/kwin", "invokeShortcut", shortcut_name],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=3,
        )
    except Exception as exc:
        print(f"[UYARI] KWin kısayolu çalıştırılamadı ({shortcut_name}): {exc}", file=sys.stderr)


def open_launcher_or_home():
    if not QDBUS:
        return
    # Önce Plasma / Bigscreen başlatıcı menüsünü açmayı dene
    try:
        res = subprocess.run(
            [QDBUS, "org.kde.plasmashell", "/PlasmaShell", "org.kde.PlasmaShell.activateLauncherMenu"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=3,
        )
        if res.returncode == 0:
            return
    except Exception:
        pass
    invoke_kwin_shortcut("Overview")


def trigger_action(action):
    if action == "y1_short":
        # Son görevler gösterici / Genel Bakış (Overview)
        invoke_kwin_shortcut("Overview")
    elif action == "y1_long":
        # Uygulama Başlatıcı / Bigscreen Ana Ekran
        open_launcher_or_home()
    elif action == "y2_short":
        # Aktif programı / pencereyi kapat (Alt+F4 eşdeğeri)
        invoke_kwin_shortcut("Window Close")
    elif action == "y2_long":
        # Donmuş uygulamayı zorla kapat
        invoke_kwin_shortcut("Kill Window")


def discover_devices():
    found = {}
    for path in evdev.list_devices():
        try:
            dev = evdev.InputDevice(path)
            lname = (dev.name or "").lower()
            caps = dev.capabilities()
            if ecodes.EV_KEY not in caps:
                dev.close()
                continue
            if any(k in lname for k in DEVICE_KEYWORDS):
                found[dev.fd] = dev
            else:
                dev.close()
        except Exception:
            continue
    return found


def main():
    parser = argparse.ArgumentParser(description="Legion Go S KDE Bigscreen Y1/Y2 arka tuş servisi")
    parser.add_argument("--test", action="store_true", help="Basılan tüm tuş kodlarını ekrana yazdırır (aksiyon çalıştırmaz)")
    args = parser.parse_args()

    y1_codes, y2_codes = load_custom_codes()
    if args.test:
        print("=== TEST MODU: Y1 ve Y2 tuşlarına basın (Çıkmak için Ctrl+C) ===")
        print(f"Tanımlı Y1 kodları: {sorted(y1_codes)}")
        print(f"Tanımlı Y2 kodları: {sorted(y2_codes)}")

    devices = {}
    press_times = {}
    last_scan = 0.0

    while RUNNING:
        now = time.monotonic()
        if not devices or (now - last_scan) > 5.0:
            last_scan = now
            new_devs = discover_devices()
            existing_paths = {d.path for d in devices.values()}
            for fd, dev in new_devs.items():
                if dev.path not in existing_paths:
                    devices[fd] = dev
                    if args.test:
                        print(f"[AYGIT] Dinleniyor: {dev.path} ({dev.name})")
                else:
                    dev.close()

        if not devices:
            time.sleep(1.5)
            continue

        try:
            rlist, _, _ = select.select(list(devices.keys()), [], [], 1.0)
        except Exception:
            for d in list(devices.values()):
                try:
                    d.close()
                except Exception:
                    pass
            devices.clear()
            continue

        for fd in rlist:
            dev = devices.get(fd)
            if not dev:
                continue
            try:
                for event in dev.read():
                    if event.type != ecodes.EV_KEY:
                        continue
                    code = event.code
                    val = event.value  # 1=basıldı, 0=bırakıldı, 2=tekrar

                    if args.test and val in (0, 1):
                        key_name = ecodes.KEY.get(code) or ecodes.BTN.get(code) or str(code)
                        state = "BASILDI" if val == 1 else "BIRAKILDI"
                        print(f"[{dev.name}] code={code} ({key_name}) -> {state}", flush=True)
                        continue

                    if code in y1_codes:
                        if val == 1:
                            press_times["y1"] = time.monotonic()
                        elif val == 0 and "y1" in press_times:
                            dur = time.monotonic() - press_times.pop("y1")
                            trigger_action("y1_long" if dur >= LONG_PRESS_SEC else "y1_short")
                    elif code in y2_codes:
                        if val == 1:
                            press_times["y2"] = time.monotonic()
                        elif val == 0 and "y2" in press_times:
                            dur = time.monotonic() - press_times.pop("y2")
                            trigger_action("y2_long" if dur >= LONG_PRESS_SEC else "y2_short")
            except OSError:
                # Aygıt koptuysa (örn. HHD yeniden başladıysa) listeden çıkar, sonraki taramada yeniden bağlanır
                try:
                    dev.close()
                except Exception:
                    pass
                devices.pop(fd, None)

    for d in devices.values():
        try:
            d.close()
        except Exception:
            pass


if __name__ == "__main__":
    main()
