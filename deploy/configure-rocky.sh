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
deployed=$(curl -fsS --max-time 20 "$url/api/status" | python3 -c 'import json,sys; print(json.load(sys.stdin)["warRelease"])')
[[ $deployed == "$release" ]] || { echo "Deployed WAR: $deployed; expected: $release. Check LAB_URL and deployment."; exit 1; }

# Match the running standalone JVM. Refuse ambiguous or unmanaged instances.
mapfile -t pids < <(ps -C java -o pid=,args= | awk '/[o]rg.jboss.as.standalone/ {print $1}')
[[ ${#pids[@]} == 1 ]] || { echo "Expected one running WildFly standalone JVM; found ${#pids[@]}. Use the manual configuration in README.md."; exit 1; }
pid=${pids[0]}
unit=$(ps -p "$pid" -o unit= | xargs)
account=$(ps -p "$pid" -o euser:64= | xargs)
[[ $unit == *.service && $account != root ]] || { echo "Check the systemd unit and non-root WildFly account."; exit 1; }
systemctl is-active --quiet "$unit"
cfg=/opt/kubex/conf/properties.conf
logs=/opt/kubex/logs
release_file=/opt/kubex/conf/release.txt
[[ -f $cfg && -d /opt/kubex/conf ]] || { echo "Missing $cfg"; exit 1; }
echo "WildFly PID=$pid unit=$unit account=$account database=$db role=$role"

# Pass the psql files on stdin so postgres need not traverse the caller's home.
# install.psql includes two sibling scripts. Expand precisely those two lines.
python3 - <<'PY' | runuser -u postgres -- psql -X -v ON_ERROR_STOP=1 -d "$db" -v app_role="$role" -f -
from pathlib import Path
base = Path("database")
for line in (base / "install.psql").read_text().splitlines():
    if line in (r"\ir 01-schema.sql", r"\ir 02-grants.sql"):
        print((base / line.split()[1]).read_text())
    else:
        print(line)
PY
runuser -u postgres -- psql -X -d "$db" -c '\dt devops_lab.workload'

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
systemctl restart "$unit"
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
