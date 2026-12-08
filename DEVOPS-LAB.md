# DEVOPS LAB

Jednoekranowa konsola szkoleniowa Java dla standardowego WildFly 42. Po wdrożeniu otwórz **http://192.168.0.220:8080/dummy-app/**. Przyciski wykonują operacje na serwerze. Panel jest przeznaczony dla zaufanej sieci domowej. Każdy z dostępem do niego może uruchomić workload lub usunąć pliki ze wskazanego katalogu.

## Projekt i narzędzia

| Ścieżka | Zawartość |
|---|---|
| `src/main/java/pl/devopslab/` | Servlet HTTP, stan operacji, zarządzany harmonogram, JDBC i obsługa logów |
| `src/main/webapp/` | Responsywny panel i lokalne ikony z dostarczonej grafiki |
| `src/test/` | Testy konfiguracji, plików i izolacji paczek |
| `database/` | Skrypty psql uruchamiane przez administratora |
| `conf/` | Wersja wydania i wzór konfiguracji |
| `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/` | Budowanie jednego WAR-a |
| `Jenkinsfile`, `.github/workflows/build.yml` | Testy, pakowanie i archiwizacja |
| `scripts/Copy-Release.ps1` | Weryfikacja wydania i kopia na Windows |

Projekt kompiluje klasy z `--release 17`. Do budowania użyj JDK 21. Standardowy WildFly 42 dostarcza Jakarta EE 11 i Servlet 6.1. API kontenera mają zakres `provided`, sterownik PostgreSQL znajduje się w WAR-ze. Dokumentacja producenta wymaga Java SE 17+ i rekomenduje JDK 25 LTS. Zgodność całej instalacji z Oracle JDK 27 sprawdź na kopii instancji. [WildFly 42 Getting Started Guide](https://docs.wildfly.org/42/Getting_Started_Guide.html)

Na Rocky sprawdź faktyczne ścieżki i wersje. Nazwę usługi dostosuj do instalacji.

```sh
java -version
/opt/java/bin/java -version
mvn -version
systemctl show wildfly -p User -p MainPID
readlink -f "/proc/$(systemctl show wildfly -p MainPID --value)/exe"
"$JBOSS_HOME/bin/jboss-cli.sh" --connect --command=version
psql --version
```

Wersję serwera bazy zwraca `SHOW server_version;`. Używaj Wrappera Maven 3.9.11, również gdy Rocky ma Maven 3.6.3. Pierwsze uruchomienie pobiera dystrybucję i zależności.

## 1. Przygotowanie bazy

Poniżej `lab_training` i `lab_app` to przykłady. Podstaw istniejące wartości z konfiguracji. Wykonuj polecenia z katalogu projektu jako administrator PostgreSQL. Przy lokalnym uwierzytelnianiu peer uruchom psql jako systemowy użytkownik postgres. Pomiń krok tworzenia przy istniejącej bazie i roli.

```sh
psql -d postgres -v app_role=lab_app -v lab_db=lab_training -f database/00-provision.sql
# Tylko dla nowej roli – wpisz hasło interaktywnie.
psql -d postgres -c '\password lab_app'
psql -d lab_training -f database/01-schema.sql
psql -d lab_training -v app_role=lab_app -f database/02-grants.sql
# Opcjonalnie, wyłącznie dla zgodnej tabeli demonstracyjnej
psql -d lab_training -f database/03-sample-alerts.sql
```

Licznik wykonuje `SELECT COUNT(*) FROM public.alerts`. Istniejąca tabela może mieć własne kolumny. Opcjonalny seed zakłada kolumnę `message`. Skrypt 01 oznacza wyłącznie nowo utworzoną tabelę roboczą. Jeśli napotka istniejącą tabelę workload bez znacznika, wycofa transakcję.

**Jedna instancja aplikacji ma wyłączne prawo do danych w `public.workload`.** Użyj oddzielnej bazy dla drugiej instancji. Po każdym starcie lub redeployu aplikacja sprawdza oznaczenie tabeli pod blokadą i wykonuje `TRUNCATE ONLY public.alerts, ONLY public.workload RESTRICT`, również dla jeszcze aktywnych paczek. Po niedostępności bazy ponawia inicjalizację przed przyjęciem nowego workloadu. Pozostałe tabele nie są objęte resetem. W czasie pracy paczki mają osobne UUID. Jedno polecenie INSERT atomowo zapisuje domyślnie 50 000 losowych rekordów. Zarządzany executor WildFly co 3 sekundy usuwa paczki, których wszystkie rekordy przekroczyły 60 sekund. Po awarii operacja SQL jest wycofywana przez PostgreSQL i sprzątanie jest ponawiane. Pole Activity pokazuje liczbę usuniętych rekordów i UUID.

## 2. Konfiguracja WildFly na Rocky

Skopiuj format z `conf/properties.example.conf`. W rzeczywistym pliku zachowaj adres hosta bazy, port, nazwę bazy, rolę i hasło. Parser UTF-8 dzieli wiersz przy pierwszym dwukropku. Obsługuje spacje, puste wiersze i pełnowierszowe komentarze zaczynające się od `#`. Wartości są literalne, bez cudzysłowów.

W `sudo systemctl edit wildfly` dodaj poniższe ustawienia. Właściwości JVM o identycznych nazwach mają pierwszeństwo. `APP_BATCH_SIZE` przyjmuje liczby 1–50000.

```ini
[Service]
Environment=APP_DB_CONFIG=/opt/kubex/conf/properties.conf
Environment=APP_LOG_DIR=/opt/kubex/logs
Environment=APP_RELEASE_FILE=/opt/kubex/conf/release.txt
Environment=APP_BATCH_SIZE=50000
```

Plik właściciela deefes z prawami 600 wymaga jawnego nadania odczytu kontu usługi. Przykład ACL dla konta wildfly poniżej. Zweryfikuj rzeczywiste konto jednostki, prawo przejścia przez wszystkie katalogi nadrzędne i kontekst SELinux. Pozostaw konfigurację bazy zapisywalną wyłącznie dla administratora lub właściciela.

```sh
sudo setfacl -m u:wildfly:--x /opt/kubex /opt/kubex/conf
sudo setfacl -m u:wildfly:r-- /opt/kubex/conf/properties.conf
sudo -u wildfly test -r /opt/kubex/conf/properties.conf
# Dla nowego, wydzielonego katalogu logów
sudo install -d -o wildfly -g wildfly -m 0750 /opt/kubex/logs
sudo systemctl daemon-reload
# Zastosuj ustawienia w uzgodnionym oknie restartu usługi
sudo systemctl restart wildfly
```

Delete logs usuwa **wszystkie zwykłe pliki** bezpośrednio w APP_LOG_DIR, również pliki o innych nazwach. Ustaw rzeczywisty katalog bez dowiązań, z zaufanymi katalogami nadrzędnymi. Zachowuje podkatalogi i linki. Generate logs zapisuje około 200 MB wpisów UTF-8 w osobnym pliku. Każdy wiersz zawiera czas UTC, TEST, poziom i opis.

## 3. Build, numer wydania i dystrybucja

1. W GitHubie zmień `conf/release.txt`, np. na `1.0.1`, i zatwierdź zmianę. Plik zawiera tylko X.Y.Z, po 1–6 cyfr na segment. Maven sprawdza go w fazie validate i pakuje do `WEB-INF/classes/release.txt`.
2. Buduj z commita zawierającego wybrany release. Do lokalnego builda na Linuxie użyj poniższych poleceń. Na Windowsie odpowiednikiem jest `.\mvnw.cmd -B clean verify`.
3. Przenoś WAR i release.txt z **tego samego builda**. Zachowaj numer runu lub commit. Edycja pliku na GitHubie staje się widoczna na Rocky dopiero po synchronizacji i ponownym wdrożeniu.

```sh
# W powłoce builda ustaw rzeczywistą ścieżkę do zainstalowanego JDK 21
export JAVA_HOME=/sciezka/do/jdk-21
export PATH="$JAVA_HOME/bin:$PATH"
java -version
./mvnw -version
./mvnw -B clean verify
```

Wynik to `target/dummy-app.war`. Test SQL jest uruchamiany w GitHub Actions na oddzielnym PostgreSQL 16. Lokalnie wymaga jawnego `LAB_ISOLATED_DB_TEST=true` i `APP_DB_CONFIG` wskazującego **wyłącznie testową bazę** po skrypcie 01. Użyj właściciela testowej tabeli, ponieważ test ustawia czas wygaśnięcia przez UPDATE. Pozostałe testy nie wymagają bazy.

Po buildzie w lokalnym checkoutcie Windows:

```powershell
.\scripts\Copy-Release.ps1 -War .\target\dummy-app.war -ReleaseFile .\conf\release.txt
```

Po buildzie w GitHub Actions pobierz artefakt `dummy-app` z wybranego uruchomienia. Z GitHub CLI:

```powershell
gh run download RUN_ID -R SP3KW/dummy_app -n dummy-app -D .\download
.\scripts\Copy-Release.ps1 -War .\download\target\dummy-app.war -ReleaseFile .\download\conf\release.txt
```

W Jenkinsie otwórz ukończony build, pobierz archiwum artefaktów i rozpakuj je. Podaj skryptowi ścieżki do jego `target/dummy-app.war` i `conf/release.txt`. Skrypt sprawdza numer wewnątrz WAR-a, zachowuje wcześniejsze wydania i porównuje SHA-256. Dla 1.0.0 wynik znajdziesz w `C:\Users\PC\Documents\Codex\Dummy_App\1.0.0\dummy-app.war`. Odmienny artefakt o tym samym numerze wymaga nadania nowego wydania.

## 4. Ręczne wdrożenie

Skopiuj oba pliki z wybranego builda do katalogu roboczego na Rocky z zachowaniem ścieżek `conf/` i `target/`. W konsoli wdrożeniowej ustaw APP_RELEASE_FILE na tę samą ścieżkę co w usłudze. Przed pierwszym wdrożeniem sprawdź, czy nazwa dummy-app.war jest wolna. Wykonaj:

```sh
export APP_RELEASE_FILE=/opt/kubex/conf/release.txt
cmp conf/release.txt <(unzip -p target/dummy-app.war WEB-INF/classes/release.txt) &&
  sudo install -m 0644 conf/release.txt "$APP_RELEASE_FILE" &&
  "$JBOSS_HOME/bin/jboss-cli.sh" --connect --command="deploy target/dummy-app.war"
curl -i http://192.168.0.220:8080/dummy-app/health
```

Przy planowanej aktualizacji istniejącego wdrożenia dodaj `--force` do polecenia deploy. W razie błędu przywróć poprzednią parę plików. Przy starcie aplikacja czyta zewnętrzny release. Gdy plik jest niedostępny lub błędny, używa numeru z WAR-a. Jeśli numery są różne, pokazuje oba w stopce i wpis w Activity.

## 5. Jenkins i GitHub Actions

W Jenkinsie skonfiguruj narzędzie JDK o nazwie `lab-jdk-21` w **Manage Jenkins → Tools** i przypisz instalację JDK 21 dostępną na agencie linuksowym. Utwórz zadanie Pipeline, wybierz **Pipeline script from SCM → Git**, adres repozytorium i gałąź `*/main`, ścieżkę `Jenkinsfile`, następnie **Build Now**. Pipeline wypisuje rzeczywiste wersje, uruchamia testy i archiwizuje WAR oraz release.txt z fingerprintami. JDK narzędzia obowiązuje w buildzie. Jenkins może nadal działać na własnej JVM.

GitHub Actions wykonuje build po pushu i pull requeście, przygotowuje tymczasowy PostgreSQL, wykonuje migracje i publikuje te same pliki. Oba pipeline’y kończą pracę na archiwizacji. Wdrożenie pozostaje ręcznym krokiem.

## 6. Obserwacja

`/dummy-app/health` odpytuje bazę przez SELECT 1. HTTP 200 oznacza działające połączenie, a 503 z JSON oznacza, że aplikacja odpowiada, ale baza jest niedostępna. W Zabbixie skonfiguruj item HTTP agent na ten URL, sprawdzaj status HTTP i pole `$.database`. Do obserwacji samego PostgreSQL dołącz szablon PostgreSQL dla używanej wersji agenta i konto monitorujące. Wykresy zapisów i usunięć można też oprzeć na `pg_stat_user_tables.n_tup_ins` i `n_tup_del` dla public.workload.

Przykładowy wpis do listy scrape_configs Prometheusa:

```yaml
- job_name: devops-lab
  scrape_interval: 10s
  metrics_path: /dummy-app/metrics
  static_configs:
    - targets: ['192.168.0.220:8080']
```

Po sprawdzeniu konfiguracji przez `promtool check config` przeładuj ją zgodnie ze swoją instalacją i sprawdź target w Prometheusie. W Grafanie wybierz ten Prometheus jako źródło danych. Dla aktywnych paczek użyj wykresu `devopslab_active_workloads`. Dla operacji z ostatnich pięciu minut użyj `increase(devopslab_workload_runs_total[5m])`, analogicznie dla `devopslab_log_runs_total` i `devopslab_errors_total`. Błąd zapytania mierzącego paczki daje NaN. Liczniki i historia w pamięci zaczynają się od nowa po restarcie.

W Alloy skonfiguruj `local.file_match` ze wzorcem `/opt/kubex/logs/devops-lab-*.log`, etykietą `job="devops-lab"` i odczytem dla konta kolektora. Połącz `loki.source.file` z `loki.write` wskazującym własny endpoint Loki. W Explore użyj `{job="devops-lab"} |= "TEST ERROR"`. Upewnij się, że kolektor zdążył wysłać wpisy przed użyciem Delete logs.

W kolejnym etapie Elastic Agent może zbierać te pliki przez Custom Logs (Filestream). W pipeline ingest rozdziel czas, znacznik TEST, poziom i komunikat, a w Kibanie utwórz data view dla tego strumienia. Osobną przyszłą zmianą jest implementacja zapytań alertowych w Elasticsearch. Obecny przycisk liczy rekordy PostgreSQL.
