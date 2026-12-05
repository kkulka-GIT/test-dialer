# Testy ręczne — 5 grudnia 2026

Potwierdzone wyniki:

- **PASS** — uruchomienie aplikacji, ekran Operacje i odczyt stanu telefonu.
- **PASS** — rozpoczęcie pustej sesji i otwarcie Rejestru.
- **PASS** — pobranie 1 MB przez dane komórkowe i zapis wyniku `COMPLETED` w Rejestrze.
- **PASS** — otwarcie systemowego dialera z uzupełnionym numerem kontrolnym bez nawiązania połączenia.
- **PASS** — powrót z systemowego dialera do ekranu obserwacji w Test Dialerze i wyświetlenie trzech opcji wyniku.

## Kontynuacja — TalkBack, obrót i historia po aktualizacji

Wersja zainstalowana: `1.0.125401` (kod `125401`). Nawigację wykonano lokalnym narzędziem Android i ADB. Próbę uruchomienia TalkBack podjęto za zgodą użytkownika, a po obu przebiegach zweryfikowano przywrócenie poprzednich ustawień.

| Kroki | Oczekiwany wynik | Rzeczywisty wynik | Status |
| --- | --- | --- | --- |
| Połączyć się przez ADB i odczytać metadane pakietu | Urządzenie online i wersja dostępna | Odczytano `1.0.125401` | PASS |
| Otworzyć Operacje, założyć sesję z neutralną nazwą i otworzyć Rejestr | Sesja powstaje z wpisaną nazwą; ekran Rejestr można otworzyć | ADB potwierdził aktywną sesję z wpisaną nazwą oraz otwarcie Rejestru | PASS |
| Włączyć TalkBack na czas próby, przejść gestami po Operacjach i Rejestrze, zebrać odsłuch użytkownika | Użytkownik słyszy odczyt, potwierdza kolejność i nazwy przycisków | Eksploracja dotykiem była aktywna i wysłano gesty ADB. Użytkownik zgłosił brak odczytu. Nie potwierdzono przejścia fokusu ani odczytu. | NIE SPRAWDZONO |
| Ręcznie sprawdzić, czy TalkBack odczytuje elementy w Test Dialerze | Słyszalny odczyt w aplikacji | Użytkownik potwierdził działanie TalkBacka w aplikacji w późniejszej ręcznej próbie. | PASS |
| Ocenić kolejność odczytu, nazwy przycisków i odczyt tworzenia sesji | Kolejność logiczna, a przyciski i pole nazwy mają zrozumiały odczyt | Brak potwierdzenia szczegółowej kolejności, nazw przycisków i odczytu przy tworzeniu sesji. Sesję utworzono przez ADB poza próbą odsłuchową. | NIE SPRAWDZONO |
| Przy otwartej klawiaturze ustawić kursor w środku roboczego tekstu, obrócić interfejs i sprawdzić wstawienie znaku | Tekst i pozycja kursora są zachowane bezpośrednio po obrocie | ADB wskazywał otwartą klawiaturę przed poleceniem obrotu i po nim. Po poleceniu obrotu odczyt UI nie zawierał pola z tekstem i nie potwierdził miejsca wstawienia znaku. Po powrocie do pionu tekst był dostępny. | NIE SPRAWDZONO |
| Zweryfikować APK, po zatwierdzonej aktualizacji porównać historię | Wyższy kod wersji, ten sam pakiet i certyfikat; wcześniejsze wpisy dostępne po aktualizacji | Najnowszy sprawdzony stabilny APK ma ten sam pakiet, certyfikat i kod `125401`. Drugi ma kod `125301`. Aktualizacji nie wykonano. | NIE SPRAWDZONO |

Przed przyszłą aktualizacją należy przy tych samych filtrach porównać liczbę sesji i widoczność neutralnego wpisu kontrolnego przed i po instalacji w miejscu. Do raportu wystarczą wyniki kontroli bez treści istniejących wpisów.

Ręczna próba potwierdziła ogólne działanie TalkBacka. Nie stwierdzono podstaw do poprawki aplikacji. Szczegółowy odczyt i pozycja kursora po obrocie wymagają osobnego potwierdzenia.

## Dalsze testy: emulator jako domyślne środowisko

Decyzja właściciela z 5 grudnia 2026: testy automatyczne i powtarzalne próby interfejsu prowadzić na emulatorze Androida, docelowo w GitHub Actions. Nie używać prywatnego telefonu jako stanowiska automatyzacji. Nie kierować poleceń ADB do telefonu ani nie zmieniać na nim ustawień, nie instalować APK i nie prosić właściciela o kolejne ręczne próby w ramach tej rundy. ADB jest dopuszczalne do sterowania dedykowanym emulatorem, po jednoznacznym potwierdzeniu celu. Testy jednostkowe nadal mogą działać bez emulatora.

Pierwsza próba emulatorowa: zachowanie historii po aktualizacji z podpisanego stabilnego APK 125301 do 125401. Użyć artefaktów GitHub Actions 12793793671 i 12796411217. Przed instalacją sprawdzić nazwę pakietu, zgodność certyfikatu, integralność APK i wzrost kodu wersji. Na emulatorze uruchomić starszy APK, założyć przykładową sesję, zanotować jej widoczność i liczbę sesji przy ustalonych filtrach. Następnie zainstalować nowszy APK w miejscu, bez odinstalowania lub czyszczenia danych; otworzyć Rejestr i sprawdzić te same dane przy tych samych filtrach. W raporcie podać wersje, środowisko, wynik i odsyłacz do logu CI. Nie używać prywatnych danych ani nie wykonywać rzeczywistych połączeń, SMS-ów lub transferu operatora.

Potem uwzględnić na emulatorze regresje formularzy, obrotu z otwartą klawiaturą i dostępnych nazw elementów. Nie uznawać emulatora za dowód odsłuchu TalkBacka na telefonie, zachowania fizycznej karty SIM, sieci operatora ani VPN. Zachować rozróżnienie między PASS, FAIL i NIE SPRAWDZONO. Potwierdzony ręczny odczyt TalkBacka pozostaje w raporcie. Test aktualizacji na emulatorze jest zaplanowany, ale jeszcze niewykonany.
