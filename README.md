# Test Dialer

Test Dialer to aplikacja na Androida do dokumentowania prób połączeń, SMS-ów i transmisji danych. Pomaga testerowi zapisać przebieg sesji i zestawić obserwacje z danymi systemu bilingowego. Nie zastępuje systemowego dialera.

## Jak to działa

1. W **Operacjach** wybierz pustą sesję albo scenariusz. Przed startem możesz przejrzeć plan. Sam podgląd ani przygotowanie sesji nie uruchamiają usług.
2. Przy próbie głosowej aplikacja otwiera systemowy dialer z podanym numerem. Sama nie nawiązuje połączenia. Po powrocie możesz zapisać obserwację.
3. Po zakończeniu sesji wybierz **Zobacz w Rejestrze**. Otworzysz zapisany wynik nawet wtedy, gdy filtr ukrywa go na liście. **Wstecz** przywraca listę z dotychczasowymi filtrami.
4. Jeśli aplikacja potwierdzi, że po błędzie sesja nadal trwa, wybierz ponownie **Zakończ sesję**. Wystarczy ponowić zapis. Gdy stanu nie uda się potwierdzić, sprawdź ostatni wpis w Rejestrze.

Historia pozostaje na urządzeniu. Pliki raportów i kopie zapasowe mogą zawierać dane wpisane podczas testu.

## Kompilacja i testy

Do kompilacji potrzebujesz Android SDK z platformą API 36 i JDK 17. Aplikacja obsługuje Androida od API 26. Otwórz projekt w Android Studio lub użyj Gradle Wrappera.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Lokalny APK debug znajdziesz w `app/build/outputs/apk/debug/`. Nie używaj go jako aktualizacji wersji podpisanej innym kluczem. Wersje testowe i wyniki kompilacji są w [GitHub Actions](https://github.com/kkulka-GIT/test-dialer/actions). Nie ma jeszcze opublikowanego wydania w GitHub Releases.

## Co sprawdzamy automatycznie

- Testy jednostkowe uruchamia workflow [Build](.github/workflows/build.yml).
- [Próby zapisu i podglądu planu](docs/saved-session-checks.md) obejmują awarię końcowego zapisu, otwieranie po identyfikatorze, powrót do filtrów oraz czytelność przycisków.
- [Test aktualizacji na emulatorze](https://github.com/kkulka-GIT/test-dialer/actions/runs/49420592423) potwierdził zachowanie przykładowego wpisu po przejściu z podpisanej wersji 125401 na 125801. Wynik dotyczy tej pary wersji.

## Zgłaszanie błędów

Podaj wersję aplikacji, wersję Androida, kroki i wynik. Nie dołączaj prawdziwych numerów, identyfikatorów urządzeń, danych operatora ani prywatnych wpisów z Rejestru. W automatycznych próbach używaj emulatora i danych przykładowych.
