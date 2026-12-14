"""Exercise step summaries without starting any telecom service."""
import re
import subprocess
import time
from xml.etree import ElementTree

ADB = ["adb", "-s", "emulator-5554"]
PACKAGE = "com.example.testdialer"
REMOTE = "/sdcard/step-summary-ci.xml"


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


def main():
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    tap(label("Rozpocznij Scenario Voice / SMS / Data", scroll=True))
    label("Stan: aktywny", scroll=True)
    expected = (
        "Krok 1 · Połączenie · Numer +48123456789",
        "Krok 2 · SMS · Odbiorca +48123456789",
        "Krok 3 · Dane · example.com",
    )
    seen = []
    for _ in range(24):
        snapshot = nodes()
        for node in sorted(
            (n for n in snapshot if n.get("text") in expected),
            key=lambda n: bounds(n)[1],
        ):
            value = node["text"]
            if value not in seen:
                seen.append(value)
        if len(seen) == len(expected):
            break
        area = next((n for n in snapshot if n.get("scrollable") == "true"), None)
        assert area, f"No scrollable list; found {seen}"
        x1, y1, x2, y2 = bounds(area)
        x, h = (x1 + x2) // 2, y2 - y1
        adb("shell", "input", "swipe", str(x), str(y1 + h * 3 // 4),
            str(x), str(y1 + h * 7 // 20), "450")
    assert tuple(seen) == expected, seen
    print("PASS: ordered Voice, SMS, and Data summaries verified in the active scenario", flush=True)


if __name__ == "__main__":
    main()
