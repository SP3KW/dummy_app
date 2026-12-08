# dummy_app

## Uruchomienie wersji 1.0.1 na Rocky

Wykonaj polecenia z katalogu projektu. W pierwszym poleceniu użyj nazwy bazy i loginu z pól Database i User w rzeczywistym pliku properties.conf. Uruchom psql jako właściciel tabel lub administrator z prawem nadawania uprawnień. Dla bazy na innym hoście dodaj opcje połączenia psql.

```bash
psql -d NAZWA_BAZY -v app_role=LOGIN_APLIKACJI -f database/install.psql
```

Instalator zachowuje istniejące dane i nadaje uprawnienia roli aplikacji. Sprawdź wartości t w kolumnach read_alerts i workload_access. Opcjonalne dane próbne dla pustego labu wstaw poleceniem psql -d NAZWA_BAZY -f database/03-sample-alerts.sql. Instalator i wszystkie pliki SQL możesz przesłać razem, zachowując układ katalogu database.

Na serwerze sprawdź nazwę jednostki i konto procesu Java. Poniższe wartości odpowiadają usłudze wildfly działającej jako użytkownik wildfly. Przy innej instalacji zmień UNIT i SERVICE_USER. Sprawdź ścieżki w deploy/devops-lab.conf. Jeśli ustawiasz ścieżki przez właściwości -D JVM, nadaj im zgodne wartości.

```bash
UNIT=wildfly.service
SERVICE_USER=wildfly
systemctl show "$UNIT" -p User -p MainPID
sudo install -D -m 0644 deploy/devops-lab.conf "/etc/systemd/system/$UNIT.d/devops-lab.conf"
sudo setfacl -m "u:$SERVICE_USER:--x" /opt/kubex /opt/kubex/conf
sudo setfacl -m "u:$SERVICE_USER:r--" /opt/kubex/conf/properties.conf
sudo -u "$SERVICE_USER" test -r /opt/kubex/conf/properties.conf
# Katalog jest przeznaczony wyłącznie na logi labu. Zachowaj istniejącego właściciela.
sudo mkdir -p /opt/kubex/logs
sudo setfacl -m "u:$SERVICE_USER:rwx" /opt/kubex/logs
sudo -u "$SERVICE_USER" test -w /opt/kubex/logs
sudo systemctl daemon-reload
sudo systemctl restart "$UNIT"
```

Po pobraniu WAR-a i pliku conf/release.txt z tego samego builda wykonaj poniższe polecenia na Rocky. Przy pierwszym wdrożeniu pomiń --force. Przy aktualizacji zastępuje ono istniejące wdrożenie dummy-app.war. Aplikacja przy starcie czyści dedykowaną tabelę devops_lab.workload zgodnie z zachowaniem opisanym w dokumentacji.

```bash
cmp conf/release.txt <(unzip -p target/dummy-app.war WEB-INF/classes/release.txt) &&
  sudo install -m 0644 conf/release.txt /opt/kubex/conf/release.txt &&
  "$JBOSS_HOME/bin/jboss-cli.sh" --connect --command="deploy target/dummy-app.war --force"
curl -i http://127.0.0.1:8080/dummy-app/health
```

Oczekiwany wynik to HTTP 200 oraz Running i Connected. Przy HTTP 503 odczytaj pole database. Jeżeli brakuje APP_DB_CONFIG, zweryfikuj nazwę jednostki systemd i restart usługi. Jeśli proces ma odmowę odczytu mimo ACL, sprawdź uprawnienia katalogów nadrzędnych, sandbox jednostki i odmowy SELinux. Błąd logowania lub brak tabel wymaga odpowiednio sprawdzenia danych logowania albo wykonania instalatora na bazie wskazanej w konfiguracji.

[Pełna instrukcja aplikacji, CI i monitoringu](DEVOPS-LAB.md)

### Konfiguracja działającego WAR-a na Rocky 9

Jeżeli Activity pokazuje brak APP_DB_CONFIG i APP_LOG_DIR, rozpakuj paczkę wydania z katalogami target, conf, database i deploy. Dla bazy i roli o nazwie kubex uruchom z tego katalogu:

```sh
sudo bash deploy/configure-rocky.sh kubex kubex
```

Skrypt obsługuje jedną działającą instancję WildFly standalone uruchomioną przez systemd i lokalny PostgreSQL z administracyjnym dostępem użytkownika systemowego postgres. Sprawdza numer aktualnie wdrożonego WAR-a, wykrywa jednostkę i konto JVM, uruchamia instalator tabel, ustawia prawa do konfiguracji i logów, synchronizuje release.txt, restartuje usługę i odpytuje endpoint zdrowia. Restart wyczyści dedykowaną tabelę roboczą. W celu sprawdzenia tabeli w psql użyj `\dt devops_lab.workload`. W pgAdmin odśwież Schemas → devops_lab → Tables.
