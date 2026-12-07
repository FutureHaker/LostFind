import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

destination = Path("android-check")
destination.mkdir(exist_ok=True)


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True, timeout=25).stdout


def screen():
    adb("shell", "uiautomator", "dump", "/sdcard/lostfind-test.xml")
    return ET.fromstring(adb("exec-out", "cat", "/sdcard/lostfind-test.xml"))


def wait_for(label=None, kind=None, index=0, swipe=False):
    until = time.monotonic() + 65
    visible = []
    while time.monotonic() < until:
        try:
            nodes = list(screen().iter("node"))
            visible = [node.get("text") or node.get("content-desc") for node in nodes
                       if node.get("text") or node.get("content-desc")]
            matches = [node for node in nodes
                       if (label is None or label == node.get("text") or
                           label in node.get("content-desc", "").split(", "))
                       and (kind is None or node.get("class") == kind)]
        except (subprocess.SubprocessError, ET.ParseError):
            matches = []
        if len(matches) > index:
            return matches[index]
        if swipe:
            width, height = map(int, re.findall(rb"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
            adb("shell", "input", "swipe", str(width // 2), str(height * 3 // 4),
                str(width // 2), str(height // 3), "300")
        time.sleep(1)
    capture("son-ekran")
    (destination / "android-crash.txt").write_bytes(adb("logcat", "-b", "crash", "-d"))
    print("Visible labels:", visible)
    print(adb("logcat", "-b", "crash", "-d").decode(errors="replace"))
    raise AssertionError(f"Missing Android view: {label!r} {kind!r}")


def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def capture(name):
    (destination / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


adb("shell", "wm", "size", "1080x2340")
adb("shell", "wm", "density", "420")
adb("logcat", "-b", "crash", "-c")
adb("install", "-r", "apk/app-debug.apk")
adb("shell", "input", "keyevent", "82")
print(adb("shell", "am", "start", "-W", "-n", "com.lostfind.mobile/.MainActivity").decode())
wait_for("Giriş yap", "android.widget.Button", swipe=True)
capture("01-giris")
tap(wait_for(kind="android.widget.EditText"))
adb("shell", "input", "text", "user1@lostfind.example")
tap(wait_for(kind="android.widget.EditText", index=1))
adb("shell", "input", "text", "LostFindDemo26")
adb("shell", "input", "keyevent", "4")
tap(wait_for("Giriş yap", "android.widget.Button"))
wait_for("Kayıp ve bulunan eşyalar")
wait_for("Yeşil su matarası")
capture("02-ilanlar")
tap(wait_for("Mağaza"))
wait_for("Sepet (0)", "android.widget.Button")
capture("03-magaza")
tap(wait_for("Ürünü aç", "android.widget.Button"))
tap(wait_for("Sepete ekle", "android.widget.Button", swipe=True))
tap(wait_for("Sepeti aç", "android.widget.Button"))
tap(wait_for("Sipariş ver", "android.widget.Button", swipe=True))
tap(wait_for("ONAYLA", "android.widget.Button"))
wait_for("Onay bekliyor", swipe=True)
capture("04-siparis")
tap(wait_for("İlanlar"))
tap(wait_for("Yeşil su matarası", swipe=True))
tap(wait_for("İlan sahibine yaz", "android.widget.Button", swipe=True))
tap(wait_for(kind="android.widget.EditText"))
adb("shell", "input", "text", "Matarayi%sbuldum")
adb("shell", "input", "keyevent", "4")
tap(wait_for("Gönder", "android.widget.Button"))
wait_for("Matarayi buldum", "android.widget.TextView")
capture("05-mesaj")
tap(wait_for("Profil"))
tap(wait_for("English", "android.widget.Button", swipe=True))
wait_for("Profile")
capture("06-profile")
print("Android emulator: login, listings, checkout, message, profile and English verified.")
