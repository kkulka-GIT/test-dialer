"""Check the completion shortcut in a fresh debug app on a disposable emulator."""
from test_session_start_emulator import PACKAGE, adb, find, label, nodes, tap

NAME = "CI-Saved-Session"


def main():
    if adb("shell", "getprop", "ro.kernel.qemu").strip() != "1" or not PACKAGE.endswith(".dev"):
        raise RuntimeError("Requires the dedicated Android emulator and debug application")
    assert "Success" in adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/com.example.testdialer.MainActivity")
    tap(label("Rejestr"))
    tap(label("Filtry: wszystkie sesje", scroll=True))
    tap(label("Status sesji"))
    tap(label("W toku"))
    label("Filtry: w toku")
    tap(label("Operacje"))
    tap(find(lambda n: n.get("class") == "android.widget.EditText" and
             "Nazwa sesji" in (n.get("text", "") + n.get("content-desc", "")),
             "session name", scroll=True))
    adb("shell", "input", "text", NAME)
    label(NAME)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(label("Rozpocznij pustą sesję", scroll=True))
    run_id = find(lambda n: n.get("text", "").startswith("sesja ID: "),
                  "active session ID", scroll=True)["text"]
    assert run_id.removeprefix("sesja ID: ").strip()
    tap(label("Zakończ sesję", scroll=True))
    link = label("Zobacz w Rejestrze", scroll=True)
    assert link.get("content-desc") == f"Zobacz w Rejestrze sesję „{NAME}”", link
    tap(link)
    label("Wróć do listy sesji")
    label(NAME, scroll=True)
    label("Status sesji: zakończona", scroll=True)
    tap(label("Identyfikatory techniczne", scroll=True))
    label(run_id, scroll=True)
    print("PASS: completion opened the matching session ID despite status filter", flush=True)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    label("Filtry: w toku", scroll=True)
    label("Żadna sesja nie pasuje do filtrów", scroll=True)
    assert not any(n.get("text") == "Brak zapisanych sesji" for n in nodes())
    print("PASS: Back restored the filter and distinguished hidden results from empty history", flush=True)


if __name__ == "__main__":
    main()
