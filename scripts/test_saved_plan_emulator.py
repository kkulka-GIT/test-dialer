"""Check a pre-seeded fictional saved plan on the disposable CI emulator."""
import json
import os
import subprocess
import sys
import time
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


def seed_plan():
    # Seed only the saved-plan storage. Real plan loading and every later step use the UI.
    steps = [
        {"title": TITLES[0], "type": "SMS", "target": "+12025550101", "message": "Test Zulu"},
        {"title": TITLES[1], "type": "DATA", "target": "https://example.invalid/fixture?fixture=only",
         "requiresBytes": True, "bytes": 1000000},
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
    label("Zapisany plan")
    summary = find(
        lambda n: all(t in n.get("text", "") for t in (NAME, *TITLES)),
        "saved plan preview with three distinctive steps",
    )["text"]
    assert tuple(sorted(TITLES, key=summary.index)) == TITLES, summary
    expected_steps = tuple(line for card in zip(TITLES, DETAILS) for line in card)
    preview_lines = tuple(line for line in summary.splitlines() if line in expected_steps)
    assert preview_lines == expected_steps, summary
    assert "fixture=only" not in summary and "Test Zulu" not in summary, summary
    assert "Zapisanie kopii nie zmienia oryginału." in summary, summary
    assert "poprzedniej sesji" not in summary, summary
    label("Przygotuj nową sesję")
    label("Zapisz kopię planu")


def verify_individual_preview():
    before = adb("shell", "run-as", PACKAGE, "cat", PREFS)
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Zapisane plany sesji"))
    tap(label(f"{NAME} · 3 kroków"))
    tap(label("Podgląd pojedynczych kroków", scroll=True))
    for i, (title, detail) in enumerate(zip(TITLES, DETAILS), 1):
        tap(label(f"{i}. {title}", scroll=True))
        label(f"Krok {i} z 3")
        body = find(lambda n: all(t in n.get("text", "") for t in (title, detail, "Tylko podgląd")),
                    f"read-only detail {i}", scroll=True)["text"]
        assert "fixture=only" not in body and "Test Zulu" not in body, body
        tap(label("Wróć do listy kroków", scroll=True))
    tap(label("Zamknij podgląd", scroll=True))
    label("Brak aktywnej sesji", scroll=True)
    assert adb("shell", "run-as", PACKAGE, "cat", PREFS) == before
    print("PASS: individual preview shows three ordered steps, returns to list and preserves plan, no session",
          flush=True)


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
    verify_individual_preview()

    if os.environ.get("TEST_DIALER_LARGE_FONT") != "1":
        original = json.loads(ElementTree.fromstring(adb("shell", "run-as", PACKAGE, "cat", PREFS)).find("string").text)[0]
        open_saved_preview()
        tap(label("Zapisz kopię planu"))
        copy_name = NAME + " – kopia"
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == copy_name,
             "automatically suggested copy name")
        tap(label("Zapisz"))
        label("Brak aktywnej sesji", scroll=True)
        items = json.loads(ElementTree.fromstring(adb("shell", "run-as", PACKAGE, "cat", PREFS)).find("string").text)
        assert len(items) == 2, items
        assert items[0] == original, "Copy changed the original"
        assert items[1]["name"] == copy_name, items
        assert items[1]["id"] != original["id"], items
        assert items[1]["steps"] == original["steps"], "Copy changed ordered steps or parameters"
        open_saved_preview()
        tap(label("Zapisz kopię planu"))
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == NAME + " – kopia 2",
             "second automatically suggested copy name")
        tap(label("Anuluj"))
        label("Brak aktywnej sesji", scroll=True)
        after_cancel = json.loads(ElementTree.fromstring(adb("shell", "run-as", PACKAGE, "cat", PREFS)).find("string").text)
        assert after_cancel == items, "Cancel altered saved plans"
        print("PASS: unique automatic copy names, cancelled second copy, original and every step parameter preserved", flush=True)

        # Edit a fresh detached copy from the original, then verify exact persisted bytes.
        tap(label("Wybierz scenariusz", scroll=True))
        tap(label("Zapisane plany sesji"))
        tap(label(f"{NAME} · 3 kroków"))
        tap(label("Edytuj parametry kopii"))
        find(lambda n: n.get("text") == "Edytuj parametry kopii", "copy editor title")
        tap(find(lambda n: TITLES[0] in n.get("text", "") and "Krok 1" in n.get("text", ""),
                 "first editable step", scroll=True))
        body = find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu",
                    "prefilled SMS content", scroll=True)
        tap(body)
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
        adb("shell", "input", "text", "-CI")
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu-CI",
             "edited SMS content")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(label("Zastosuj w kopii", scroll=True))
        tap(label("Zapisz kopię planu"))
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == NAME + " – kopia 2",
             "suggested edited copy name")
        tap(label("Zapisz"))
        label("Brak aktywnej sesji", scroll=True)
        changed = json.loads(ElementTree.fromstring(adb("shell", "run-as", PACKAGE, "cat", PREFS)).find("string").text)
        assert len(changed) == 3 and changed[:2] == items, changed
        assert changed[2]["name"] == NAME + " – kopia 2" and changed[2]["id"] not in [i["id"] for i in items]
        expected_edited = json.loads(json.dumps(original["steps"]))
        expected_edited[0]["message"] = "Test Zulu-CI"
        assert changed[2]["steps"] == expected_edited, changed[2]["steps"]
        print("PASS: edited copy has new SMS parameter, original and previous copy unchanged, no active session", flush=True)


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


def verify_copy_editor_rotation():
    assert adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "wm", "user-rotation", "lock", "0")
    seed_plan()
    original = adb("shell", "run-as", PACKAGE, "cat", PREFS)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    label("Brak aktywnej sesji", scroll=True)
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Zapisane plany sesji"))
    tap(label(f"{NAME} · 3 kroków"))
    tap(label("Edytuj parametry kopii"))
    tap(find(lambda n: TITLES[0] in n.get("text", "") and "Krok 1" in n.get("text", ""),
             "first editable step", scroll=True))
    body = find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu",
                "prefilled SMS content", scroll=True)
    tap(body)
    adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
    adb("shell", "input", "text", "-ROT")
    find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu-ROT",
         "unsaved copy editor draft")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    try:
        adb("shell", "wm", "user-rotation", "lock", "1")
        deadline = time.monotonic() + 35
        while time.monotonic() < deadline:
            if "mRotation=ROTATION_90" in adb("shell", "dumpsys", "window", "displays") or (
                "SurfaceOrientation: 1" in adb("shell", "dumpsys", "input")
            ):
                break
            time.sleep(1)
        else:
            raise AssertionError("Could not verify landscape orientation")
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu-ROT",
             "restored unsaved SMS draft in landscape", scroll=True)
        assert adb("shell", "run-as", PACKAGE, "cat", PREFS) == original, "Rotation changed saved original"
        tap(label("Zastosuj w kopii", scroll=True))
        tap(find(lambda n: TITLES[0] in n.get("text", "") and "Krok 1" in n.get("text", ""),
                 "editable step after applying draft", scroll=True))
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu-ROT",
             "applied copy draft", scroll=True)
        adb("shell", "wm", "user-rotation", "lock", "0")
        find(lambda n: n.get("class") == "android.widget.EditText" and n.get("text") == "Test Zulu-ROT",
             "restored draft in portrait", scroll=True)
        tap(label("Wróć bez zmiany", scroll=True))
        tap(label("Anuluj", scroll=True))
        assert adb("shell", "run-as", PACKAGE, "cat", PREFS) == original, "Cancel changed saved original"
        print("PASS: unsaved copy draft survives both rotations; applying and cancelling leave original unchanged", flush=True)
    finally:
        adb("shell", "wm", "user-rotation", "lock", "0")
        adb("shell", "am", "force-stop", PACKAGE)


if __name__ == "__main__":
    if "--copy-rotation-diagnostic" in sys.argv:
        verify_copy_editor_rotation()
    else:
        main()
