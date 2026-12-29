#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Unit tests for schema_scratch_vs_upgrade_test_pgsql.py."""

import os
import tempfile
import unittest

import schema_scratch_vs_upgrade_test_pgsql as scratch_test


class SchemaScratchVsUpgradeTest(unittest.TestCase):
    """Verify schema dump normalization, diffing, and config parsing."""

    def test_normalize_dump_lines_strips_tokens_and_headers(self):
        content = (
            "-- Dumped from database version 16.2\n"
            "-- Dumped by pg_dump version 16.2\n"
            "\\restrict abcdef123456\n"
            "CREATE TABLE public.foo (id integer);\t  \n"
            "\\unrestrict zyxwv987654\n"
        )
        self.assertEqual(
            scratch_test.normalize_dump_lines(content),
            [
                "\\restrict",
                "CREATE TABLE public.foo (id integer);",
                "\\unrestrict",
            ],
        )

    def test_diff_dumps_returns_empty_for_equivalent_schemas(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            scratch = os.path.join(tmpdir, "scratch.sql")
            upgraded = os.path.join(tmpdir, "upgraded.sql")
            with open(scratch, "w", encoding="utf-8") as file:
                file.write(
                    "-- Dumped from database version 16.1\n"
                    "\\restrict tokenA\n"
                    "CREATE TABLE public.test_tbl (id integer NOT NULL);\n"
                    "\\unrestrict tokenB\n"
                )
            with open(upgraded, "w", encoding="utf-8") as file:
                file.write(
                    "-- Dumped from database version 16.2\n"
                    "\\restrict tokenC\n"
                    "CREATE TABLE public.test_tbl (id integer NOT NULL);   \n"
                    "\\unrestrict tokenD\n"
                )
            self.assertEqual(scratch_test.diff_dumps(scratch, upgraded), [])

    def test_diff_dumps_reports_schema_mismatch(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            scratch = os.path.join(tmpdir, "scratch.sql")
            upgraded = os.path.join(tmpdir, "upgraded.sql")
            with open(scratch, "w", encoding="utf-8") as file:
                file.write("CREATE TABLE public.test_tbl (id integer, name text);\n")
            with open(upgraded, "w", encoding="utf-8") as file:
                file.write("CREATE TABLE public.test_tbl (id integer);\n")
            diff = scratch_test.diff_dumps(scratch, upgraded)
            self.assertTrue(any("-CREATE TABLE public.test_tbl (id integer, name text);" in line for line in diff))
            self.assertTrue(any("+CREATE TABLE public.test_tbl (id integer);" in line for line in diff))

    def test_read_db_config_parses_values_and_defaults(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            answers = os.path.join(tmpdir, "answers.txt")
            with open(answers, "w", encoding="utf-8") as file:
                file.write("db-name=customdb\ndb-user=customuser\n")
            self.assertEqual(
                scratch_test.read_db_config(answers),
                {"db-name": "customdb", "db-user": "customuser"},
            )


if __name__ == "__main__":
    unittest.main()
