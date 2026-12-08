# dummy_app

## Uruchomienie wersji 1.0.5 na Rocky

**Start lub redeploy 1.0.5 opróżnia public.alerts oraz public.workload w jednej transakcji.** Zrób kopię alertów przed aktualizacją, jeśli potrzebujesz zachować ich historię. Po niedostępności bazy aplikacja ponawia inicjalizację przed przyjęciem operacji bazodanowych.

Generate alerts dodaje dokładnie 50 000 testowych komunikatów na kliknięcie. Analyze alerts i Analyze workload pokazują pierwsze 20 rekordów w kolejności rosnącego ID. Show more dopisuje kolejne 20 rekordów. Każda lista ma własny przycisk i kursor. Nowe kliknięcie Analyze odczytuje listę od początku. Rekordy workloadu pozostają w bazie około minuty.

Generate workload domyślnie dodaje 50 000 rekordów. Własne ustawienie APP_BATCH_SIZE w JVM lub usłudze nadpisuje domyślną wartość. Delete alerts i Delete workload opróżniają oddzielnie wskazaną tabelę przez TRUNCATE i zwracają liczbę usuniętych rekordów. Po minucie nadal działa automatyczne sprzątanie paczek workloadu.

Generate logs zapisuje jeden plik o wielkości co najmniej 200 000 000 bajtów, dopełnia ostatni wiersz i synchronizuje zapis z urządzeniem. Kolejne kliknięcia tworzą kolejne pliki. Start WAR-a usuwa zwykłe pliki o nazwach generowanych przez aplikację (devops-lab-UUID.log). Ręczne Delete logs nadal usuwa wszystkie zwykłe pliki w dedykowanym katalogu.

### Obserwacja serii testowej

| Narzędzie | Co obserwować |
|---|---|
| Prometheus / Grafana | Na /dummy-app/metrics nowe liczniki: devopslab_log_bytes_written_total, devopslab_alert_rows_inserted_total, devopslab_workload_rows_inserted_total oraz odpowiednie liczniki rows_cleared_total. Obejmują udane operacje w bieżącym uruchomieniu, łącznie z czasowym sprzątaniem workloadu. Reset startowy rozpoczyna nową serię. |
| Grafana / host | Zestaw increase(devopslab_log_bytes_written_total[5m]) oraz devopslab_last_log_write_seconds z rate(node_disk_written_bytes_total[1m]) dla urządzenia z katalogiem logów. Licznik aplikacji rejestruje również zapis krótszy od interwału próbkowania. |
| Zabbix / PostgreSQL | Na tym samym przedziale sprawdź wolne miejsce osobno dla katalogu logów i PGDATA. Zbieraj pg_stat_wal.wal_bytes oraz pg_total_relation_size('public.workload') i pg_total_relation_size('public.alerts'). Rozdziel wykresy INSERT, sprzątania po minucie i ręcznego TRUNCATE. |
| Kibana / Loki | Po skonfigurowaniu kolektora grupuj wpisy według poziomu i czasu; filtruj jeden przebieg według pola run_id. seq rośnie od 1 w obrębie pliku. Zachowaj run_id jako pole wyszukiwania, aby nie mnożyć etykiet Prometheusa lub Loki. |

### Pełna instalacja 1.0.5 na Rocky

**Instalator usuwa całą wskazaną bazę PostgreSQL wraz ze wszystkimi schematami i danymi.** Klaster i rola logowania pozostają. Instalator rozłącza zwykłe sesje bazy docelowej podczas jej odtwarzania. Jeśli chcesz zachować dane, wykonaj i zweryfikuj kopię przed wdrożeniem WAR-a. Sam start WAR-a nadal opróżnia obie tabele aplikacji i czyści wygenerowane logi.

Rozpakuj ZIP i wykonaj w katalogu wydania:

```bash
"$JBOSS_HOME/bin/jboss-cli.sh" --connect --command="deploy target/dummy-app.war --force"
sudo bash deploy/configure-rocky.sh kubex kubex
```

Przy pierwszym wdrożeniu pomiń --force. Skrypt dla jednej lokalnej instancji WildFly standalone pod systemd ustawia ścieżki oraz prawa, zatrzymuje usługę, odtwarza bazę i uruchamia WildFly. Weryfikuje potem /dummy-app/health i wersję WAR. W razie niepowodzenia SQL usługa pozostaje zatrzymana; odczytaj błąd psql przed ponowieniem. Po błędzie poprzedniego instalatora można wznowić pracę z zatrzymaną usługą, np. `sudo bash deploy/configure-rocky.sh kubex kubex wildfly.service deefes`. Skrypt pomija wówczas początkowe zapytanie HTTP i sprawdza wersję po uruchomieniu. Jeżeli masz już prawidłową konfigurację hosta, możesz oddzielnie uruchomić instalator SQL na właściwym klastrze.

```bash
# Zatrzymaj wcześniej klientów bazy. Polecenie wykonuje administrator PostgreSQL.
psql -X -d postgres -v lab_db=kubex -v app_role=kubex -f database/install.psql
```

Do instalacji wystarcza istniejąca rola LOGIN z hasłem zgodnym z właściwościami aplikacji. Jeśli roli jeszcze nie ma, administrator może użyć CREATE ROLE i interaktywnego polecenia psql \password. Instalator obsługuje brak bazy, pustą bazę i bazę po starszym wydaniu. Tworzy ją z template0, zakłada od początku tabele public.alerts i public.workload, indeksy, sekwencje i uprawnienia. Obie tabele mają początkowo zero wierszy. Plik 03-sample-alerts.sql pozostaje opcjonalny.

Każde z trzech pól operacyjnych (logi, alerty, workload) pokazuje wynik tylko pod ostatnio użytym przyciskiem swojej kategorii. Historia wszystkich operacji pozostaje w Activity.

### Budowanie paczki

```sh
./mvnw -B clean verify
python3 scripts/package-release.py
```

Jenkins i GitHub Actions archiwizują pełny ZIP dla numeru z conf/release.txt. ZIP zawiera target/dummy-app.war, conf/release.txt, cały katalog database, skrypty Rocky i instrukcje. [Pełna instrukcja aplikacji i monitoringu](DEVOPS-LAB.md)
