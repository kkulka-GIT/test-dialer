# Test Dialer

Test Dialer to aplikacja na Androida do dokumentowania prób połączeń, SMS-ów i transmisji danych. Pomaga testerowi zapisać przebieg sesji i zestawić obserwacje z danymi systemu bilingowego. Nie zastępuje systemowego dialera.

## Jak to działa

1. W **Operacjach** nadaj nazwę sesji i wybierz, co chcesz sprawdzić.
2. Przy próbie głosowej aplikacja otwiera systemowy dialer z podanym numerem. Sama nie nawiązuje połączenia. Po powrocie możesz zapisać obserwację.
3. W **Rejestrze** znajdziesz sesje i zapisane zdarzenia. W tej wersji historia jest przechowywana lokalnie na urządzeniu.

## Kompilacja i testy

Wymagania: Android SDK z platformą API 36 i JDK 17. Aplikacja obsługuje Androida od API 26. Otwórz projekt w Android Studio lub użyj Gradle Wrappera:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Lokalny APK debug znajdziesz w `app/build/outputs/apk/debug/`. Nie używaj go jako aktualizacji wersji podpisanej innym kluczem. Wersje testowe i wyniki kompilacji są w [GitHub Actions](https://github.com/kkulka-GIT/test-dialer/actions). Nie ma jeszcze opublikowanego wydania w GitHub Releases.

## Co sprawdzamy automatycznie

- Testy jednostkowe uruchamia workflow [Build](.github/workflows/build.yml).
- Osobny [test na emulatorze](https://github.com/kkulka-GIT/test-dialer/actions/runs/47614220774) potwierdził zachowanie przykładowego wpisu w Rejestrze po aktualizacji między dwiema podpisanymi wersjami. Nie testuje połączeń u operatora ani pełnej obsługi TalkBack.

## Zgłaszanie błędów

Podaj wersję aplikacji, wersję Androida, kroki i wynik. Nie dołączaj prawdziwych numerów, identyfikatorów urządzeń, danych operatora ani prywatnych wpisów z Rejestru. W automatycznych próbach używaj emulatora i danych przykładowych.
