# DEVOPS LAB 1.0.6 — instalacja bazy na Rocky 9

Pakiet zawiera pełny schemat PostgreSQL 16. **Instalacja rozłącza sesje wskazanej bazy, usuwa ją wraz ze wszystkimi schematami i danymi i tworzy od nowa.** Jeśli dane mają być zachowane, wykonaj i zweryfikuj kopię przed instalacją. Wdrożenie aplikacji obsługuje osobny pipeline.

## Pobranie wydania przez Git

W istniejącym repozytorium na Rocky wykonuj każde polecenie osobno:

```bash
cd /opt/kubex/code
git fetch origin release-1.0.6
git switch --detach FETCH_HEAD
git log -1 --oneline
cat conf/release.txt
```

Oczekiwany numer to **1.0.6**. Jeżeli katalog jest pusty i nie zawiera repozytorium, zacznij od `git clone --branch release-1.0.6 https://github.com/SP3KW/dummy_app.git /opt/kubex/code`. Alternatywnie rozpakuj paczkę devops-lab-1.0.6-database.zip i przejdź do katalogu zawierającego database/.

## Instalacja

Wymagania: lokalny PostgreSQL 16 na porcie 5432, konto systemowe postgres z dostępem administracyjnym przez lokalne gniazdo i istniejąca rola LOGIN kubex. Hasło roli pozostaje zgodne z konfiguracją aplikacji. Jeśli jakikolwiek klient zapisuje dane, zaplanuj przerwę w korzystaniu z bazy.

```bash
sudo bash database/install.sh kubex kubex
```

Pierwszy argument to nazwa bazy, drugi to rola aplikacji. Skrypt najpierw przygotowuje pliki SQL i sprawdza rolę, następnie odtwarza bazę z template0. Zakłada public.alerts, public.workload, indeksy i sekwencje, nadaje uprawnienia roli i wypisuje liczbę wierszy w obu tabelach. Na czystej instalacji wynik to **kubex | 0 | 0**. Kolejne uruchomienie ponownie wyczyści całą bazę. Przykładowe alerty z 03-sample-alerts.sql są opcjonalne.

## Weryfikacja

```bash
sudo -u postgres psql -X -d kubex -c '\dt public.*'
sudo -u postgres psql -X -d kubex -c 'SELECT (SELECT count(*) FROM public.alerts) AS alerts, (SELECT count(*) FROM public.workload) AS workload;'
```

Jeśli psql zgłosi błąd, sprawdź jego pierwszą linię. Błąd sprawdzenia roli występuje przed usunięciem bazy. Błąd po DROP DATABASE może pozostawić nową bazę niekompletną; usuń przyczynę i ponów instalację. Instalator działa bez dostępu do HTTP i do artefaktu aplikacji.
