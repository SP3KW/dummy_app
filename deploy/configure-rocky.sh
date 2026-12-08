#!/usr/bin/env bash
# Apply the host configuration to an already deployed DEVOPS LAB on Rocky 9.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $EUID -eq 0 ]] || { echo "Run with sudo."; exit 1; }
db=${1:?Podaj nazwe bazy i login aplikacji}
role=${2:?Podaj login aplikacji}
url=${LAB_URL:-http://127.0.0.1:8080/dummy-app}
for cmd in curl python3 unzip ps setfacl runuser psql systemctl; do command -v "$cmd" >/dev/null || { echo "Missing: $cmd"; exit 1; }; done
war=target/dummy-app.war
cmp conf/release.txt <(unzip -p "$war" WEB-INF/classes/release.txt)
release=$(cat conf/release.txt)
# A retry can start with the service stopped by a previous installer.
mapfile -t pids < <(ps -C java -o pid=,args= | awk '/[o]rg.jboss.as.standalone/ {print $1}')
unit=${3:-wildfly.service}
if (( ${#pids[@]} == 1 )); then
    pid=${pids[0]}
    unit=$(ps -p "$pid" -o unit= | xargs)
    account=$(ps -p "$pid" -o euser:64= | xargs)
    [[ -z ${3:-} || $unit == "$3" ]] || { echo "Running WildFly belongs to $unit, expected $3"; exit 1; }
    systemctl is-active --quiet "$unit"
    status=$(curl -fsS --max-time 20 "$url/api/status") || { echo "Cannot verify running WAR at $url/api/status"; exit 1; }
    deployed=$(python3 -c 'import json,sys; print(json.load(sys.stdin)["warRelease"])' <<<"$status")
    [[ $deployed == "$release" ]] || { echo "Deployed WAR: $deployed; expected: $release"; exit 1; }
elif (( ${#pids[@]} == 0 )); then
    [[ $(systemctl show "$unit" -p LoadState --value) == loaded ]] || { echo "Unknown unit $unit; pass its name as argument 3"; exit 1; }
    state=$(systemctl show "$unit" -p ActiveState --value)
    [[ $state == inactive || $state == failed ]] || { echo "$unit is $state; check the WildFly JVM"; exit 1; }
    account=${4:-$(systemctl show "$unit" -p User --value)}
    echo "Resuming offline installation for $unit; deployed release will be checked after startup."
else
    echo "Multiple WildFly JVMs found; select the instance manually."; exit 1
fi
[[ $unit == *.service && -n $account ]] || { echo "Supply the WildFly service and its runtime account as arguments 3 and 4"; exit 1; }
[[ $(id -u "$account") != 0 ]] && id "$account" >/dev/null || { echo "Expected the existing non-root WildFly account"; exit 1; }
cfg=/opt/kubex/conf/properties.conf
logs=/opt/kubex/logs
release_file=/opt/kubex/conf/release.txt
[[ -f $cfg && -d /opt/kubex/conf ]] || { echo "Missing $cfg"; exit 1; }
echo "WildFly unit=$unit account=$account database=$db role=$role"

# Validate target against the service credentials file before replacing a database.
port=$(python3 - "$cfg" "$db" "$role" <<'PY'
from pathlib import Path
import ipaddress, json, socket, subprocess, sys
fields = {}
for line in Path(sys.argv[1]).read_text(encoding="utf-8-sig").splitlines():
    if line.strip() and not line.lstrip().startswith("#"):
        key, value = line.split(":", 1)
        fields[key.strip().lower()] = value.strip()
if (fields.get("database"), fields.get("user")) != tuple(sys.argv[2:]):
    sys.exit("Database or login does not match APP_DB_CONFIG")
local = {e["local"] for a in json.loads(subprocess.check_output(["ip", "-j", "addr"]))
         for e in a.get("addr_info", [])}
addresses = {r[4][0] for r in socket.getaddrinfo(fields["host"], None)}
if not addresses or not all(a in local or ipaddress.ip_address(a).is_loopback for a in addresses):
    sys.exit("Remote database: run database/install.psql on the target PostgreSQL cluster")
port = int(fields["port"])
if not 1 <= port <= 65535:
    sys.exit("Invalid PostgreSQL port")
print(port)
PY
)
for parent in /opt/kubex /opt/kubex/conf; do
    runuser -u "$account" -- test -x "$parent" || setfacl -m "u:$account:--x" "$parent"
done
runuser -u "$account" -- test -r "$cfg" || setfacl -m "u:$account:r--" "$cfg"
[[ ! -L $logs ]] || { echo "APP_LOG_DIR must be a real directory"; exit 1; }
mkdir -p "$logs"
if ! runuser -u "$account" -- test -w "$logs" || ! runuser -u "$account" -- test -x "$logs" || ! runuser -u "$account" -- test -r "$logs"; then
    setfacl -m "u:$account:rwx" "$logs"
fi
runuser -u "$account" -- test -r "$cfg"
probe=$(runuser -u "$account" -- mktemp "$logs/.devops-lab-check.XXXXXXXX")
runuser -u "$account" -- unlink "$probe"
install -m 0644 conf/release.txt "$release_file"
cmp conf/release.txt "$release_file"
runuser -u "$account" -- test -r "$release_file"
install -D -m 0644 deploy/devops-lab.conf "/etc/systemd/system/$unit.d/devops-lab.conf"
systemctl daemon-reload
stage=$(mktemp -d)
trap 'rm -f -- "$stage"/{install.psql,01-schema.sql,02-grants.sql}; rmdir -- "$stage"' EXIT
install -m 0644 database/{install.psql,01-schema.sql,02-grants.sql} "$stage/"
chown postgres "$stage"
systemctl stop "$unit"
if ! runuser -u postgres -- psql -X -p "$port" -d postgres -v lab_db="$db" -v app_role="$role" -f "$stage/install.psql"; then
    echo "Installation failed. Read the PostgreSQL error above. Retry from this directory:"
    printf 'sudo bash deploy/configure-rocky.sh %q %q %q %q\n' "$db" "$role" "$unit" "$account"
    exit 1
fi
systemctl start "$unit"
for i in {1..30}; do
    if curl -fsS --max-time 5 "$url/health" 2>/dev/null; then
        printf '\n'
        curl -fsS "$url/api/status" | python3 -c 'import sys,json; s=json.load(sys.stdin); print("WAR:",s["warRelease"],"release:",s["release"]); assert s["warRelease"] == s["release"] == sys.argv[1]' "$release"
        exit 0
    fi
    sleep 2
done
curl -sS --max-time 5 "$url/health" || true
echo "Check journalctl -u $unit and WildFly server.log"
exit 1
