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
| Ocenić kolejność odczytu, nazwy przycisków i odczyt tworzenia sesji | Kolejność logiczna, a przyciski i pole nazwy mają zrozumiały odczyt | Bez słyszalnego odczytu nie można ocenić kolejności ani nazw. Sesję utworzono przez ADB poza próbą odsłuchową. | NIE SPRAWDZONO |
| Przy otwartej klawiaturze ustawić kursor w środku roboczego tekstu, obrócić interfejs i sprawdzić wstawienie znaku | Tekst i pozycja kursora są zachowane bezpośrednio po obrocie | ADB wskazywał otwartą klawiaturę przed poleceniem obrotu i po nim. Po poleceniu obrotu odczyt UI nie zawierał pola z tekstem i nie potwierdził miejsca wstawienia znaku. Po powrocie do pionu tekst był dostępny. | NIE SPRAWDZONO |
| Zweryfikować APK, po zatwierdzonej aktualizacji porównać historię | Wyższy kod wersji, ten sam pakiet i certyfikat; wcześniejsze wpisy dostępne po aktualizacji | Najnowszy sprawdzony stabilny APK ma ten sam pakiet, certyfikat i kod `125401`. Drugi ma kod `125301`. Aktualizacji nie wykonano. | NIE SPRAWDZONO |

Przed przyszłą aktualizacją należy przy tych samych filtrach porównać liczbę sesji i widoczność neutralnego wpisu kontrolnego przed i po instalacji w miejscu. Do raportu wystarczą wyniki kontroli bez treści istniejących wpisów.

Pierwsza rzecz do sprawdzenia przed poprawką aplikacji to słyszalność TalkBacka na znanym ekranie systemowym i przesuwanie fokusu przez gesty ADB. Próba nie ustaliła, czy brak mowy wynikał z aplikacji, TalkBacka czy sposobu podania gestu.
