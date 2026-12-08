# dummy_app

## Uruchomienie wersji 1.0.4 na Rocky

**Start lub redeploy 1.0.4 opróżnia public.alerts oraz public.workload w jednej transakcji.** Zrób kopię alertów przed aktualizacją, jeśli potrzebujesz zachować ich historię. Po niedostępności bazy aplikacja ponawia inicjalizację przed przyjęciem operacji bazodanowych.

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

### Aktualizacja działającej wersji 1.0.3

Z katalogu rozpakowanego wydania wdróż WAR i uruchom konfigurację dla lokalnej bazy i roli. Podstaw ścieżkę do CLI z własnej instalacji WildFly. Wykonaj w oknie restartu. Do zakończenia instalacji SQL nowy WAR może sygnalizować brak public.workload.

```bash
"$JBOSS_HOME/bin/jboss-cli.sh" --connect --command="deploy target/dummy-app.war --force"
sudo bash deploy/configure-rocky.sh kubex kubex
```

Instalator tworzy public.workload obok public.alerts. Jeśli istnieje oznaczona tabela labu z poprzedniej wersji, przenosi ją do public. Konflikt z istniejącą tabelą innej aplikacji zatrzymuje instalację. Przy uruchomieniu WAR czyści obie tabele. W pgAdmin odśwież public → Tables. Analyze alerts pokazuje wynik COUNT(*) pod przyciskiem, również dla zera. Generate workload pokazuje liczbę wstawionych oraz usuniętych wierszy ostatniej paczki. Po odświeżeniu strony panel pobiera wynik z działającej aplikacji.

### Konfiguracja ręczna

Wykonaj polecenia z katalogu projektu. W pierwszym poleceniu uĹĽyj nazwy bazy i loginu z pĂłl Database i User w rzeczywistym pliku properties.conf. Uruchom psql jako wĹ‚aĹ›ciciel tabel lub administrator z prawem nadawania uprawnieĹ„. Dla bazy na innym hoĹ›cie dodaj opcje poĹ‚Ä…czenia psql.

```bash
psql -d NAZWA_BAZY -v app_role=LOGIN_APLIKACJI -f database/install.psql
```

Instalator zachowuje istniejÄ…ce dane i nadaje uprawnienia roli aplikacji. SprawdĹş wartoĹ›ci t w kolumnach read_alerts i workload_access. Opcjonalne dane prĂłbne dla pustego labu wstaw poleceniem psql -d NAZWA_BAZY -f database/03-sample-alerts.sql. Instalator i wszystkie pliki SQL moĹĽesz przesĹ‚aÄ‡ razem, zachowujÄ…c ukĹ‚ad katalogu database.

Na serwerze sprawdĹş nazwÄ™ jednostki i konto procesu Java. PoniĹĽsze wartoĹ›ci odpowiadajÄ… usĹ‚udze wildfly dziaĹ‚ajÄ…cej jako uĹĽytkownik wildfly. Przy innej instalacji zmieĹ„ UNIT i SERVICE_USER. SprawdĹş Ĺ›cieĹĽki w deploy/devops-lab.conf. JeĹ›li ustawiasz Ĺ›cieĹĽki przez wĹ‚aĹ›ciwoĹ›ci -D JVM, nadaj im zgodne wartoĹ›ci.

```bash
UNIT=wildfly.service
SERVICE_USER=wildfly
systemctl show "$UNIT" -p User -p MainPID
sudo install -D -m 0644 deploy/devops-lab.conf "/etc/systemd/system/$UNIT.d/devops-lab.conf"
sudo setfacl -m "u:$SERVICE_USER:--x" /opt/kubex /opt/kubex/conf
sudo setfacl -m "u:$SERVICE_USER:r--" /opt/kubex/conf/properties.conf
sudo -u "$SERVICE_USER" test -r /opt/kubex/conf/properties.conf
# Katalog jest przeznaczony wyĹ‚Ä…cznie na logi labu. Zachowaj istniejÄ…cego wĹ‚aĹ›ciciela.
sudo mkdir -p /opt/kubex/logs
sudo setfacl -m "u:$SERVICE_USER:rwx" /opt/kubex/logs
sudo -u "$SERVICE_USER" test -w /opt/kubex/logs
sudo systemctl daemon-reload
sudo systemctl restart "$UNIT"
```

Po pobraniu WAR-a i pliku conf/release.txt z tego samego builda wykonaj poniĹĽsze polecenia na Rocky. Przy pierwszym wdroĹĽeniu pomiĹ„ --force. Przy aktualizacji zastÄ™puje ono istniejÄ…ce wdroĹĽenie dummy-app.war. Aplikacja przy starcie czyĹ›ci dedykowanÄ… tabelÄ™ public.workload zgodnie z zachowaniem opisanym w dokumentacji.

```bash
cmp conf/release.txt <(unzip -p target/dummy-app.war WEB-INF/classes/release.txt) &&
  sudo install -m 0644 conf/release.txt /opt/kubex/conf/release.txt &&
  "$JBOSS_HOME/bin/jboss-cli.sh" --connect --command="deploy target/dummy-app.war --force"
curl -i http://127.0.0.1:8080/dummy-app/health
```

Oczekiwany wynik to HTTP 200 oraz Running i Connected. Przy HTTP 503 odczytaj pole database. JeĹĽeli brakuje APP_DB_CONFIG, zweryfikuj nazwÄ™ jednostki systemd i restart usĹ‚ugi. JeĹ›li proces ma odmowÄ™ odczytu mimo ACL, sprawdĹş uprawnienia katalogĂłw nadrzÄ™dnych, sandbox jednostki i odmowy SELinux. BĹ‚Ä…d logowania lub brak tabel wymaga odpowiednio sprawdzenia danych logowania albo wykonania instalatora na bazie wskazanej w konfiguracji.

[PeĹ‚na instrukcja aplikacji, CI i monitoringu](DEVOPS-LAB.md)

### Konfiguracja dziaĹ‚ajÄ…cego WAR-a na Rocky 9

JeĹĽeli Activity pokazuje brak APP_DB_CONFIG i APP_LOG_DIR, rozpakuj paczkÄ™ wydania z katalogami target, conf, database i deploy. Dla bazy i roli o nazwie kubex uruchom z tego katalogu:

```sh
sudo bash deploy/configure-rocky.sh kubex kubex
```

Skrypt obsĹ‚uguje jednÄ… dziaĹ‚ajÄ…cÄ… instancjÄ™ WildFly standalone uruchomionÄ… przez systemd i lokalny PostgreSQL z administracyjnym dostÄ™pem uĹĽytkownika systemowego postgres. Sprawdza numer aktualnie wdroĹĽonego WAR-a, wykrywa jednostkÄ™ i konto JVM, uruchamia instalator tabel, ustawia prawa do konfiguracji i logĂłw, synchronizuje release.txt, restartuje usĹ‚ugÄ™ i odpytuje endpoint zdrowia. Restart wyczyĹ›ci dedykowanÄ… tabelÄ™ roboczÄ…. W celu sprawdzenia tabeli w psql uĹĽyj `\dt public.workload`. W pgAdmin odĹ›wieĹĽ Schemas â†’ public â†’ Tables.
