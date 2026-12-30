#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

# Databases created before May 2025 are owned by the PostgreSQL admin user.
# get_manager_db_name() looks for the database owned by MANAGER_USER, so the
# owner has to be fixed before running any script calling it.

. /usr/lib/uyuni-helpers.sh
get_manager_db_name > /dev/null 2>&1 && exit 0

run_sql() {
    PGHOST='' PGHOSTADDR='' psql -v ON_ERROR_STOP=1 \
        -p "${PGPORT:-5432}" \
        -U "${POSTGRES_USER:-postgres}" \
        --no-password --no-psqlrc --tuples-only --no-align "$@"
}

ALL_DBS=$(run_sql -d postgres -c "SELECT datname FROM pg_database WHERE datallowconn AND NOT datistemplate;") || exit 1

# The database name can be customized: recognize the database by its schema.
MANAGER_DBS=()
while IFS= read -r db; do
    found=$(run_sql -d "$db" -c "SELECT to_regclass('public.web_customer') IS NOT NULL;" < /dev/null) || exit 1
    if [ "$found" = "t" ]; then
        MANAGER_DBS+=("$db")
    fi
done <<< "$ALL_DBS"

if [ "${#MANAGER_DBS[@]}" -ne 1 ]; then
    echo "Error: Expected one database with the server schema, found ${#MANAGER_DBS[@]}: ${MANAGER_DBS[*]}" >&2
    exit 1
fi

echo "Changing the owner of database '${MANAGER_DBS[0]}' to '${MANAGER_USER}'"
run_sql -d postgres -v db="${MANAGER_DBS[0]}" -v owner="$MANAGER_USER" <<< 'ALTER DATABASE :"db" OWNER TO :"owner";'
