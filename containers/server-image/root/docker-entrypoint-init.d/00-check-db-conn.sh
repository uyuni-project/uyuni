#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

set -e

RHN_CONF="/etc/rhn/rhn.conf"

# The installation variables are only set on the first start: mgradm upgrade writes
# the environment file again without them. Use rhn.conf, then the defaults, instead.
get_rhn_conf() {
    local value=""
    if [ -f "${RHN_CONF}" ]; then
        value=$(sed -n "s/^\s*${1}\s*=\s*\([^ ]*\)\s*$/\1/p" "${RHN_CONF}")
    fi
    echo "${value:-$2}"
}

: "${MANAGER_DB_HOST:=$(get_rhn_conf db_host db)}"
: "${MANAGER_DB_PORT:=$(get_rhn_conf db_port 5432)}"
: "${MANAGER_USER:=$(get_rhn_conf db_user spacewalk)}"
: "${MANAGER_DB_NAME:=$(get_rhn_conf db_name susemanager)}"

: "${REPORT_DB_HOST:=$(get_rhn_conf report_db_host reportdb)}"
: "${REPORT_DB_PORT:=$(get_rhn_conf report_db_port 5432)}"
: "${REPORT_DB_USER:=$(get_rhn_conf report_db_user pythia_susemanager)}"
: "${REPORT_DB_NAME:=$(get_rhn_conf report_db_name reportdb)}"

# Seconds to wait for each database, the database may be recovering after a host reboot
: "${DB_STARTUP_TIMEOUT:=300}"

if ! [[ "${DB_STARTUP_TIMEOUT}" =~ ^[0-9]+$ ]]; then
     echo "Error: DB_STARTUP_TIMEOUT must be a non-negative integer (got '${DB_STARTUP_TIMEOUT}')." >&2
     exit 1
fi

if ! [[ "${MANAGER_DB_PORT}" =~ ^[0-9]+$ ]]; then
     echo "Error: MANAGER_DB_PORT must be a non-negative integer (got '${MANAGER_DB_PORT}')." >&2
     exit 1
fi

if ! [[ "${REPORT_DB_PORT}" =~ ^[0-9]+$ ]]; then
     echo "Error: REPORT_DB_PORT must be a non-negative integer (got '${REPORT_DB_PORT}')." >&2
     exit 1
fi

# Function to check database readiness
check_database() {
    local host="$1"
    local port="$2"
    local user="$3"
    local dbname="$4"
    local label="$5"

    echo "Checking connection to ${label} database..."
    echo "  Host: ${host}"
    echo "  Port: ${port}"
    echo "  User: ${user}"
    echo "  Database: ${dbname}"

    local elapsed=0
    while [ "${elapsed}" -le "${DB_STARTUP_TIMEOUT}" ]; do
        if pg_isready -h "${host}" -p "${port}" -U "${user}" -d "${dbname}" >/dev/null 2>&1; then
            echo "Successfully connected to ${label} database after ${elapsed}s."
            return 0
        fi
        if [ "${elapsed}" -eq 0 ]; then
            echo "  Database is not ready yet, waiting up to ${DB_STARTUP_TIMEOUT}s..."
        fi
        sleep 1
        elapsed=$((elapsed + 1))
    done

    echo "Error: Failed to connect to ${label} database after ${DB_STARTUP_TIMEOUT}s." >&2
    return 1
}

# Perform readiness checks - for both databases
check_database "${MANAGER_DB_HOST}" "${MANAGER_DB_PORT}" "${MANAGER_USER}" "${MANAGER_DB_NAME}" "ProductDB"
check_database "${REPORT_DB_HOST}" "${REPORT_DB_PORT}" "${REPORT_DB_USER}" "${REPORT_DB_NAME}" "ReportDB"
