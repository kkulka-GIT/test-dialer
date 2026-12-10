"""Exercise both Test Dialer entry points without starting any telecom service."""
import re
import subprocess
import time
from xml.etree import ElementTree

ADB = ["adb", "-s", "emulator-5554"]
PACKAGE = "com.example.testdialer.dev"
REMOTE = "/sdcard/session-choices-ci.xml"


def adb(*args):
    return subprocess.run([*ADB, *args], check=True, text=True, capture_output=True, timeout=30).stdout


def nodes():
    adb("shell", "uiautomator", "dump", REMOTE)
    xml = adb("exec-out", "cat", REMOTE)
    return [n.attrib for n in ElementTree.fromstring(xml).iter("node") if n.get("package") == PACKAGE]


def find(predicate, label, *, scroll=False):
    deadline = time.monotonic() + 50
    for attempt in range(12):
        if time.monotonic() >= deadline:
            break
        try:
            snapshot = nodes()
            for node in snapshot:
                if predicate(node):
                    return node
            if scroll and attempt >= 1:
                area = next((n for n in snapshot if n.get("scrollable") == "true"), None)
                if area:
                    x1, y1, x2, y2 = bounds(area)
                    x = (x1 + x2) // 2
                    h = y2 - y1
                    adb("shell", "input", "swipe", str(x), str(y1 + h * 4 // 5),
                        str(x), str(y1 + h // 4), "350")
        except (subprocess.SubprocessError, ElementTree.ParseError):
            pass
        time.sleep(0.7)
    raise AssertionError(f"Missing control or state: {label}")


def bounds(node):
    return list(map(int, re.findall(r"\d+", node["bounds"])))


def tap(node):
    x1, y1, x2, y2 = bounds(node)
    assert x2 > x1 and y2 > y1, node["bounds"]
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def label(name, *, scroll=False):
    return find(lambda n: name in (n.get("text"), n.get("content-desc")), name, scroll=scroll)


def progress(total):
    return find(lambda n: f"Wykonane: 0/{total}" in n.get("text", "")
                and "Zapisane zdarzenia: 0" in n.get("text", ""), f"{total} planned, 0 events")


def main():
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    tap(label("Wybierz scenariusz", scroll=True))
    for name in ("Połączenie, SMS i dane", "Test transmisji danych", "Zapisane plany sesji"):
        label(name)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    empty = label("Rozpocznij pustą sesję", scroll=True)
    tap(empty)
    progress(0)
    find(lambda n: n.get("text", "").startswith("Brak zaplanowanych testów"),
         "no planned tests", scroll=True)
    print("PASS: chooser cancelled without starting; empty session has zero steps and events", flush=True)
    # Scroll back toward the completion button if it moved off screen.
    snapshot = nodes()
    area = next((n for n in snapshot if n.get("scrollable") == "true"), None)
    if area:
        x1, y1, x2, y2 = bounds(area)
        x = str((x1 + x2) // 2)
        adb("shell", "input", "swipe", x, str(y1+(y2-y1)//5), x, str(y2-(y2-y1)//5), "350")
    tap(label("Zakończ sesję", scroll=True))
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Połączenie, SMS i dane"))
    preview_order = ("1. Voice krajowy", "2. SMS standard", "3. Data HTTPS")
    message = find(lambda n: all(step in n.get("text", "") for step in preview_order),
                   "preview contains all three numbered steps")["text"]
    assert [message.index(step) for step in preview_order] == sorted(message.index(step) for step in preview_order)
    label("Przygotuj sesję")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    label("Brak aktywnej sesji", scroll=True)
    label("Rozpocznij pustą sesję", scroll=True)
    assert not any("Zakończ sesję" == n.get("text") for n in nodes())
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Połączenie, SMS i dane"))
    tap(label("Przygotuj sesję"))
    label("Podstawowy test Voice / SMS / Data")
    progress(3)
    for name in ("Voice krajowy", "SMS standard", "Data HTTPS"):
        label(name, scroll=True)
    print("PASS: ordered preview, Back kept the session inactive, confirmation prepared three steps and zero events", flush=True)


if __name__ == "__main__":
    main()
