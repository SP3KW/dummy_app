#!/usr/bin/env bash
# Install the DEVOPS LAB schema on the local Rocky PostgreSQL 16 cluster.
set -euo pipefail
if [[ $EUID -ne 0 ]]; then
    echo "Uruchom: sudo bash database/install.sh kubex kubex" >&2
    exit 1
fi
if [[ $# -ne 2 ]]; then
    echo "Użycie: sudo bash database/install.sh NAZWA_BAZY ROLA_APLIKACJI" >&2
    exit 1
fi
db=$1
role=$2
cd -- "$(dirname -- "$0")"
# postgres must be able to read all SQL files even from a private checkout.
stage=$(mktemp -d /tmp/devops-lab-db.XXXXXXXX)
trap 'rm -f -- "$stage"/{install.psql,01-schema.sql,02-grants.sql}; rmdir -- "$stage"' EXIT
install -m 0644 install.psql 01-schema.sql 02-grants.sql "$stage/"
chown postgres "$stage"
printf 'Pełna instalacja PostgreSQL: baza=%s rola=%s\n' "$db" "$role"
runuser -u postgres -- psql -X -h /var/run/postgresql -p 5432 -d postgres \
    -v ON_ERROR_STOP=1 -v lab_db="$db" -v app_role="$role" -f "$stage/install.psql"
