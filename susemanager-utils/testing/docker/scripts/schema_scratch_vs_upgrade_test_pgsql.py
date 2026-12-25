#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Compare a freshly created Uyuni PostgreSQL schema against an upgraded one."""

import argparse
import difflib
import os
import re
import subprocess
import sys

DEFAULT_DB_ANSWERS = os.path.join(sys.path[0], "clear-db-answers-pgsql.txt")
DEFAULT_MAIN_SQL = "/usr/share/susemanager/db/postgres/main.sql"
DEFAULT_SCRATCH_DB = "susemanager_scratch"
DEFAULT_PG_CTL = "/usr/lib/postgresql/bin/pg_ctl"
DEFAULT_PG_DATA = "/var/lib/pgsql/data"


def run_command(command):
    """Run a shell command and return True when it exits with status 0."""
    try:
        subprocess.run(command, shell=True, check=True)
        return True
    except subprocess.CalledProcessError:
        return False


def read_db_config(answers_file):
    """Read db-name and db-user from the clear-db-answers file."""
    config = {"db-name": "susemanager", "db-user": "spacewalk"}
    if not os.path.isfile(answers_file):
        return config
    with open(answers_file, encoding="utf-8") as file:
        for line in file.read().splitlines():
            if "=" not in line:
                continue
            key, value = line.split("=", 1)
            if key in config:
                config[key] = value
    return config


def manage_postgresql(action, pg_ctl=DEFAULT_PG_CTL, pg_data=DEFAULT_PG_DATA):
    """Start or stop the PostgreSQL service."""
    if action not in ("start", "stop"):
        raise ValueError(f"Invalid action for the PostgreSQL service: {action}")
    command = f"/usr/bin/su - postgres -c '{pg_ctl} -D {pg_data} {action}'"
    if not run_command(command):
        raise RuntimeError(f"Could not {action} PostgreSQL!")
    print(f"PostgreSQL {action}ed")


def drop_database(db_name):
    """Drop a PostgreSQL database if it exists."""
    command = (
        f"/usr/bin/su - postgres -c "
        f'"dropdb --if-exists {db_name}"'
    )
    if not run_command(command):
        raise RuntimeError(f"Could not drop database {db_name}!")


def create_scratch_database(scratch_db, db_owner, main_sql):
    """Create a fresh database and load the schema from main.sql."""
    drop_database(scratch_db)
    create_cmd = (
        f"/usr/bin/su - postgres -c "
        f'"createdb --owner={db_owner} {scratch_db}"'
    )
    if not run_command(create_cmd):
        raise RuntimeError(f"Could not create scratch database {scratch_db}!")
    load_cmd = (
        f"/usr/bin/su - postgres -c "
        f'"psql -v ON_ERROR_STOP=1 --dbname={scratch_db} --file={main_sql}"'
    )
    if not run_command(load_cmd):
        raise RuntimeError(f"Could not load {main_sql} into {scratch_db}!")
    print(f"Created scratch database {scratch_db} from {main_sql}")


def dump_schema(db_name, dump_path, excluded_tables=None):
    """Dump only the schema of a PostgreSQL database."""
    if excluded_tables is None:
        excluded_tables = []
    exclude_args = " ".join(f"-T {table}" for table in excluded_tables)
    command = (
        f"/usr/bin/su - postgres -c "
        f'"pg_dump --schema-only --dbname={db_name} --file={dump_path}'
    )
    if exclude_args:
        command += f" {exclude_args}"
    command += '"'
    if not run_command(command):
        raise RuntimeError(f"Could not dump schema for {db_name}!")
    print(f"Dumped schema of {db_name} to {dump_path}")


def normalize_dump_lines(content):
    """Normalize pg_dump output lines to avoid non-semantic differences."""
    lines = []
    for line in content.splitlines():
        normalized = re.sub(r"^(\\(?:un)?restrict ).*$", r"\1", line)
        normalized = normalized.replace("\t", "       ").rstrip()
        if normalized.startswith(("-- Dumped from ", "-- Dumped by ")):
            continue
        lines.append(normalized)
    return lines


def diff_dumps(scratch_dump, upgraded_dump):
    """Return a unified diff between the scratch and upgraded schema dumps."""
    with open(scratch_dump, encoding="utf-8") as scratch_file:
        scratch_lines = normalize_dump_lines(scratch_file.read())
    with open(upgraded_dump, encoding="utf-8") as upgraded_file:
        upgraded_lines = normalize_dump_lines(upgraded_file.read())
    return list(
        difflib.unified_diff(
            scratch_lines,
            upgraded_lines,
            fromfile=scratch_dump,
            tofile=upgraded_dump,
            lineterm="",
        )
    )


def argparser():
    """Parse CLI arguments."""
    parser = argparse.ArgumentParser(
        description=(
            "Check that a PostgreSQL schema created from scratch matches "
            "an upgraded schema. Assumes schema_migration_test_pgsql.sh ran "
            "before and PostgreSQL is stopped."
        )
    )
    parser.add_argument(
        "--db-answers",
        default=DEFAULT_DB_ANSWERS,
        help="Path to clear-db-answers-pgsql.txt (default: script directory)",
    )
    parser.add_argument(
        "--db-name",
        default=None,
        help="Name of the upgraded database (overrides --db-answers)",
    )
    parser.add_argument(
        "--db-owner",
        default=None,
        help="Owner of the scratch database (overrides --db-answers)",
    )
    parser.add_argument(
        "--scratch-db-name",
        default=DEFAULT_SCRATCH_DB,
        help=f"Temporary scratch database name (default: {DEFAULT_SCRATCH_DB})",
    )
    parser.add_argument(
        "--main-sql",
        default=DEFAULT_MAIN_SQL,
        help=f"Path to main.sql for fresh schema creation (default: {DEFAULT_MAIN_SQL})",
    )
    parser.add_argument(
        "--exclude-table",
        action="append",
        dest="excluded_tables",
        default=[],
        help="Table or sequence to exclude from pg_dump (may be repeated)",
    )
    parser.add_argument(
        "--scratch-dump",
        default="/tmp/scratch_schema_dump.sql",
        help="Output path for the scratch schema dump",
    )
    parser.add_argument(
        "--upgraded-dump",
        default="/tmp/upgraded_schema_dump.sql",
        help="Output path for the upgraded schema dump",
    )
    parser.add_argument(
        "--keep-scratch-db",
        action="store_true",
        help="Do not drop the temporary scratch database after comparison",
    )
    parser.add_argument(
        "--skip-postgres-control",
        action="store_true",
        help="Do not start or stop PostgreSQL (assume it is already running)",
    )
    return parser.parse_args()


def main():
    """Compare scratch and upgraded PostgreSQL database schemas."""
    print("============================================================")
    print("            Scratch vs. upgraded schema test                ")
    print("============================================================")
    args = argparser()
    if not os.path.isfile(args.main_sql):
        raise RuntimeError(f"Schema file {args.main_sql} does not exist!")

    db_config = read_db_config(args.db_answers)
    upgraded_db = args.db_name or db_config["db-name"]
    db_owner = args.db_owner or db_config["db-user"]

    if not args.skip_postgres_control:
        manage_postgresql("start")
    try:
        dump_schema(upgraded_db, args.upgraded_dump, args.excluded_tables)
        create_scratch_database(args.scratch_db_name, db_owner, args.main_sql)
        dump_schema(args.scratch_db_name, args.scratch_dump, args.excluded_tables)
    finally:
        if not args.keep_scratch_db:
            try:
                drop_database(args.scratch_db_name)
            except RuntimeError as error:
                print(f"WARNING: {error}")
        if not args.skip_postgres_control:
            manage_postgresql("stop")

    diff_lines = diff_dumps(args.scratch_dump, args.upgraded_dump)
    if not diff_lines:
        print("The schemas are equal: scratch DB matches upgraded DB")
        sys.exit(0)

    for line in diff_lines:
        print(line)
    raise RuntimeError(
        f"Schema dumps {args.scratch_dump} and {args.upgraded_dump} are different! "
        "Make sure schema/spacewalk/common/ and schema/spacewalk/upgrade/ stay in sync."
    )


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as err:
        print(f"ERROR: {err}")
        sys.exit(1)
