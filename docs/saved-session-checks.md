# Zapis sesji i dostęp do wyniku

## Co powinien zobaczyć tester

Po udanym zakończeniu sesji w Operacjach pojawia się jej nazwa i przycisk **Zobacz w Rejestrze**. Szczegóły otwierają się według identyfikatora zwróconego przez zapis. Nazwy mogą się powtarzać. Wyszukiwanie i filtry dotyczą wyłącznie listy.

Jeśli po powrocie na listę wpis jest ukryty, Rejestr podpowiada zmianę filtrów. Komunikat **Brak zapisanych sesji** oznacza pustą historię. Rozpoczęcie następnej sesji usuwa poprzednie potwierdzenie.

## Co chroni historię

Aplikacja przygotowuje ostatni wpis osi czasu przed zapisem. Po błędzie sprawdza poprzednią wersję sesji w bazie. Tylko przy pełnej zgodności pozwala ponowić zakończenie w tym samym procesie. Zmiana rewizji, brak rekordu lub błąd odczytu wymagają sprawdzenia Rejestru. Aplikacja nie powtarza usługi i nie wznawia historycznej sesji po ponownym uruchomieniu.

## Jak odtworzyć próby

Uruchom `./gradlew testDebugUnitTest` i `python3 -m unittest discover -s scripts -p 'test_*.py'`. Testy obejmują też błąd w trakcie transakcji Room, zapis po wycofaniu zmian, dwie jednakowe nazwy, obrót ekranu oraz wyjście podczas ładowania szczegółów.

Użyj osobnego, świeżego emulatora Androida z API 35 i numerem `emulator-5554`. Zbuduj aplikację poleceniem `./gradlew assembleDebug`. Skrypty instalują wariant `com.example.testdialer.dev` i używają wyłącznie danych syntetycznych. Każdą próbę zacznij od czystej instalacji na urządzeniu testowym.

- `python3 scripts/test_saved_session_emulator.py` wybiera filtr **W toku**, tworzy pustą sesję, porównuje jej identyfikator przed zamknięciem i w szczegółach, a następnie sprawdza powrót do listy.
- `python3 scripts/test_plan_buttons_emulator.py` uruchom przy skali tekstu 1,5 w pionie. Sprawdza w jednym widoku położenie, aktywność i widoczny rozmiar trzech przycisków. Każdy ma mieć co najmniej 48 dp wysokości. Skrypt zapisuje zrzut w `diagnostics/preview-actions.png`.

## Wyniki z 16 grudnia 2026 r.

[Uruchomienie w GitHub Actions](https://github.com/kkulka-GIT/test-dialer/actions/runs/49805808276) obejmuje wersję debug `bfc1b69` na bazie `391587c` oraz tę samą wersję z podglądem i skryptem z `ada8458`. W obu wariantach przeszło po 287 testów aplikacji i 5 testów Pythona. Oba emulatory API 35 otworzyły zapisaną sesję i przywróciły filtr po powrocie.

Na pierwszym emulatorze sprawdzono też start pustej sesji, wybór scenariusza, zapisany plan, edycję formularza bez wysyłania SMS-a oraz obrót z otwartą klawiaturą. Na drugim, z ekranem 320 × 640 i tekstem 150%, każdy z trzech przycisków zajmował 52 piksele wysokości. Przewinięcie podglądu odsłoniło ostatni z 12 kroków. Anulowanie pozostawiło sesję nieaktywną. Próby dotyczą wariantu debug. Aktualizacja podpisanego wydania wymaga oddzielnej próby.

## Odczyt długiej historii

Polecenie `python3 scripts/check_register_queries.py` odtwarza zapytania z `listSummaries` na bazie SQLite w pamięci, według schematu Room 2. Dla 1000 sesji i 2000 zdarzeń wykonano 3001 zapytań. Próbne zapytanie zbiorcze zwróciło w tej samej kolejności identyczne podsumowania, w tym 200 sesji bez zdarzeń. Skrypt nie korzysta z danych aplikacji. Przed zmianą w aplikacji warto porównać czasy na Androidzie i przetestować wyniki po imporcie historii.

## Odbiór z TalkBackiem

Na urządzeniu testowym przejdź gestami przez podgląd, anulowanie, zakończenie i otwarcie wyniku. Sprawdź, czy słychać nazwę właściwej sesji i cel przycisku, czy po obrocie nie powtarza się stary komunikat oraz czy po powrocie można od razu odnaleźć filtr. Zapisz osobno rzeczywisty odczyt i kolejność fokusu. Sam test elementów ekranu tego nie potwierdza.
