"""Measure all preview actions, including buttons that may be only partly visible."""
from pathlib import Path
import re
import subprocess

from test_saved_plan_emulator import NAME, seed_plan
from test_session_start_emulator import ADB, PACKAGE, adb, bounds, label, nodes, tap


def main():
    if adb("shell", "getprop", "ro.kernel.qemu").strip() != "1" or not PACKAGE.endswith(".dev"):
        raise RuntimeError("Requires the dedicated Android emulator and debug application")
    assert adb("shell", "settings", "get", "system", "font_scale").strip() == "1.5"
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    seed_plan()
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Operacje"))
    label("Brak aktywnej sesji", scroll=True)
    tap(label("Wybierz scenariusz", scroll=True))
    tap(label("Zapisane plany sesji"))
    tap(label(f"{NAME} · 3 kroków"))
    tap(label("Pokaż i przygotuj sesję"))
    label("Zapisany plan")
    path = Path("diagnostics/preview-actions.png")
    path.parent.mkdir(exist_ok=True)
    with path.open("wb") as file:
        subprocess.run([*ADB, "exec-out", "screencap", "-p"], stdout=file, timeout=30, check=True)
    density = int(re.findall(r"\d+", adb("shell", "wm", "density"))[-1])
    target = int(48 * density / 160)
    snapshot = nodes()
    last_bottom = 0
    for name in ("Przygotuj nową sesję", "Zapisz kopię planu", "Anuluj"):
        matches = [n for n in snapshot if n.get("text") == name and n.get("clickable") == "true"]
        assert len(matches) == 1, f"Missing or duplicate button: {name}"
        x1, y1, x2, y2 = bounds(matches[0])
        assert matches[0].get("enabled") == "true" and y1 >= last_bottom, name
        assert min(x2 - x1, y2 - y1) >= target, (name, matches[0]["bounds"], target)
        last_bottom = y2
        print(name, matches[0]["bounds"], flush=True)
    tap(label("Anuluj"))
    label("Brak aktywnej sesji", scroll=True)
    print("PASS: three separate enabled actions with at least 48 dp visible at 150%", flush=True)


if __name__ == "__main__":
    main()
