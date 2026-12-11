"""Check a pre-seeded fictional saved plan on the disposable CI emulator."""
import json
import subprocess
from xml.etree import ElementTree

from test_session_start_emulator import ADB, PACKAGE, adb, bounds, find, label, nodes, tap

NAME = "Plan kontrolny emulatora"
TITLES = ("Zulu test SMS", "Alfa test danych", "Mango test SMS")
PREFS = "shared_prefs/scenario-plans-v1.xml"


def seed_plan():
    # Seed only the saved-plan storage. Real plan loading and every later step use the UI.
    steps = [
        {"title": TITLES[0], "type": "SMS", "target": "+12025550101", "message": "Test Zulu"},
        {"title": TITLES[1], "type": "DATA", "target": "https://example.invalid/fixture",
         "requiresBytes": True, "bytes": 1048576},
        {"title": TITLES[2], "type": "SMS", "target": "+12025550102", "message": "Test Mango"},
    ]
    for step in steps:
        step["instruction"] = "Dane syntetyczne. Nie uruchamiaj uslugi."
    root = ElementTree.Element("map")
    ElementTree.SubElement(root, "string", name="items").text = json.dumps([
        {"id": "test-ci-saved-plan", "name": NAME, "steps": steps}
    ])
    encoded = ElementTree.tostring(root, encoding="utf-8", xml_declaration=True)
    adb("shell", "run-as", PACKAGE, "mkdir", "-p", "shared_prefs")
    subprocess.run(
        [*ADB, "shell", "-T", f"run-as {PACKAGE} sh -c 'cat > {PREFS}'"],
        input=encoded, capture_output=True, check=True, timeout=30,
    )
    assert adb("shell", "run-as", PACKAGE, "cat", PREFS).strip() == encoded.decode().strip()


def open_saved_preview():
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Zapisane plany sesji"))
    tap(label(f"{NAME} · 3 kroków"))
    tap(label("Pokaż i przygotuj sesję"))
    label("Plan powtórki")
    summary = find(
        lambda n: all(t in n.get("text", "") for t in (NAME, *TITLES)),
        "saved plan preview with three distinctive steps",
    )["text"]
    assert tuple(sorted(TITLES, key=summary.index)) == TITLES, summary
    assert f"{TITLES[1]} · 1048576 B" in summary, summary
    label("Przygotuj nową sesję")


def visible_step_order():
    # Start above all cards; only pan down, with overlapping viewports. An exact title
    # identifies one card even when successive snapshots contain the same visible card.
    seen = []
    for _ in range(16):
        snapshot = nodes()
        visible = sorted(
            (bounds(n)[1], n["text"]) for n in snapshot if n.get("text") in TITLES
        )
        for _, name in visible:
            if name not in seen:
                seen.append(name)
        if len(seen) == len(TITLES):
            return tuple(seen)
        area = next((n for n in snapshot if n.get("scrollable") == "true"), None)
        assert area is not None, f"Could not scroll active steps: {seen!r}"
        x1, y1, x2, y2 = bounds(area)
        x, h = (x1 + x2) // 2, y2 - y1
        adb("shell", "input", "swipe", str(x), str(y1 + h * 3 // 4),
            str(x), str(y1 + h * 7 // 20), "450")
    raise AssertionError(f"Missing step titles in active session: {seen!r}")


def main():
    assert adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    seed_plan()
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    label("Brak aktywnej sesji", scroll=True)

    open_saved_preview()
    tap(label("Anuluj"))
    label("Brak aktywnej sesji", scroll=True)
    label("Rozpocznij pustą sesję", scroll=True)
    assert not any(n.get("text") == "Zakończ sesję" for n in nodes())
    print("PASS: saved plan cancel left no active session", flush=True)

    open_saved_preview()
    tap(label("Przygotuj nową sesję"))
    label(NAME, scroll=True)
    summary = find(
        lambda n: all(t in n.get("text", "") for t in (
            "Wykonane: 0/3", "Pominięte: 0", "Zapisane zdarzenia: 0"
        )),
        "active saved-plan session with three pending steps and zero events",
        scroll=True,
    )
    assert summary.get("text")
    actual_order = visible_step_order()
    assert actual_order == TITLES, actual_order
    print("PASS: active saved plan retains SMS/data/SMS order, 3 pending, 0 events", flush=True)


if __name__ == "__main__":
    main()
