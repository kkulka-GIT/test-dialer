"""Check a pre-seeded fictional saved plan on the disposable CI emulator."""
import json
import os
import subprocess
from pathlib import Path
from xml.etree import ElementTree

from test_session_start_emulator import ADB, PACKAGE, adb, bounds, find, label, nodes, tap

NAME = "Plan kontrolny emulatora"
TITLES = ("Zulu test SMS", "Alfa test danych", "Mango test SMS")
DETAILS = (
    "Krok 1 · SMS · Odbiorca +12025550101",
    "Krok 2 · Dane · example.invalid · 1 MB",
    "Krok 3 · SMS · Odbiorca +12025550102",
)
PREFS = "shared_prefs/scenario-plans-v1.xml"


def seed_plan(step_override=None):
    # Seed only the saved-plan storage. Real plan loading and every later step use the UI.
    steps = [
        {"title": TITLES[0], "type": "SMS", "target": "+12025550101", "message": "Test Zulu"},
        {"title": TITLES[1], "type": "DATA", "target": "https://example.invalid/fixture?fixture=only",
         "requiresBytes": True, "bytes": 1000000},
        {"title": TITLES[2], "type": "SMS", "target": "+12025550102", "message": "Test Mango"},
    ]
    if step_override is not None:
        steps = step_override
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
    expected_steps = tuple(line for card in zip(TITLES, DETAILS) for line in card)
    preview_lines = tuple(line for line in summary.splitlines() if line in expected_steps)
    assert preview_lines == expected_steps, summary
    assert "fixture=only" not in summary and "Test Zulu" not in summary, summary
    label("Przygotuj nową sesję")


def visible_step_details():
    # Start above all cards; only pan down, with overlapping viewports. An exact title
    # identifies one card even when successive snapshots contain the same visible card.
    expected = tuple(line for card in zip(TITLES, DETAILS) for line in card)
    seen = []
    large_font = os.environ.get("TEST_DIALER_LARGE_FONT") == "1"
    for _ in range(30 if large_font else 22):
        snapshot = nodes()
        visible = sorted(
            (bounds(n)[1], n["text"]) for n in snapshot if n.get("text") in expected
        )
        for _, name in visible:
            if name not in seen:
                seen.append(name)
                if large_font and name in DETAILS:
                    png = Path(f"diagnostics/enlarged-step-{DETAILS.index(name) + 1}.png")
                    with png.open("wb") as file:
                        subprocess.run([*ADB, "exec-out", "screencap", "-p"], stdout=file, check=True, timeout=30)
        if len(seen) == len(expected):
            return tuple(seen)
        area = next((n for n in snapshot if n.get("scrollable") == "true"), None)
        assert area is not None, f"Could not scroll active steps: {seen!r}"
        x1, y1, x2, y2 = bounds(area)
        x, h = (x1 + x2) // 2, y2 - y1
        adb("shell", "input", "swipe", str(x), str(y1 + h * 3 // 4),
            str(x), str(y1 + h * 7 // 20), "450")
    raise AssertionError(f"Missing step titles or summaries in active session: {seen!r}")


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
    visible = visible_step_details()
    expected = tuple(line for card in zip(TITLES, DETAILS) for line in card)
    assert visible == expected, visible
    print("PASS: saved plan shows ordered titles, step numbers, service types and configured parameters, with zero events", flush=True)

    if os.environ.get("TEST_DIALER_LARGE_FONT") == "1":
        # Check the final card's action and cancel the skip. No status is changed.
        tap(label(f"Pomiń test: {TITLES[-1]}", scroll=True))
        label("Pominąć ten test?")
        tap(label("Wróć do testów"))
        print("PASS: enlarged font, ordered labels exposed and Skip confirmation can be cancelled", flush=True)
        return

    # Open only the existing test form. Do not launch the SMS composer.
    tap(label(f"Otwórz test: {TITLES[-1]}", scroll=True))
    def edit_field(value):
        return find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == value,
                    f"SMS input containing {value!r}", scroll=True)

    edit_field("+12025550102")
    tap(edit_field("Test Mango"))
    adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
    adb("shell", "input", "text", "-CI")
    edit_field("Test Mango-CI")
    label("Otwórz aplikację SMS", scroll=True)
    print("PASS: the correct SMS form opens with preset recipient and editable text without sending", flush=True)


def long_preview():
    assert adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
    assert adb("shell", "settings", "get", "system", "font_scale").strip() == "1.5"
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    titles = [f"Próba emulatora {i:02d}: długi opis kroku kontrolnego" for i in range(1, 13)]
    steps = [{"title": t, "type": "SMS", "target": "+12025550101",
              "message": "Dane syntetyczne, nie wysyłać"} for t in titles]
    seed_plan(steps)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    label("Brak aktywnej sesji", scroll=True)
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Zapisane plany sesji"))
    tap(label(f"{NAME} · 12 kroków"))
    tap(label("Pokaż i przygotuj sesję"))
    label("Plan powtórki")
    summary = find(lambda n: titles[-1] in n.get("text", ""), "last title in preview")
    assert [s for s in summary["text"].splitlines() if s in titles] == titles

    def shot(name):
        png = Path(f"diagnostics/long-preview-{name}.png")
        with png.open("wb") as file:
            subprocess.run([*ADB, "exec-out", "screencap", "-p"], stdout=file, check=True, timeout=30)
        return png.read_bytes()

    top = shot("top")
    x1, y1, x2, y2 = bounds(find(lambda n: n.get("scrollable") == "true", "scrollable preview"))
    x, h = (x1 + x2) // 2, y2 - y1
    assert h > 80
    for _ in range(12):
        adb("shell", "input", "swipe", str(x), str(y1 + h * 4 // 5),
            str(x), str(y1 + h // 5), "430")
    label("Przygotuj nową sesję")
    assert shot("bottom") != top, "The preview frame did not change after swipes"
    tap(label("Anuluj"))
    label("Brak aktywnej sesji", scroll=True)
    print("PASS: long preview at 150%, all 12 titles ordered, scroll changed the visible frame, cancel works without starting a session", flush=True)


if __name__ == "__main__":
    if os.environ.get("TEST_DIALER_LONG_PREVIEW") == "1":
        long_preview()
    else:
        main()
