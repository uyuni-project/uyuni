#!/usr/bin/env python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Show the failed tests of JUnit XML reports in a GitHub Actions run.

Usage: junit_failures.py TITLE REPORT_GLOB

It prints the failed tests, adds an annotation for each of the first ones and
writes the list on the summary page of the run.
"""

import glob
import os
import sys
import xml.etree.ElementTree as ET

MAX_ANNOTATIONS = 10
MAX_LISTED = 50


def first_line(text):
    """Return the first line of a text, empty for None."""
    lines = (text or "").strip().splitlines()
    return lines[0] if lines else ""


def read_failures(report):
    """Return the failed tests of a report as (name, message) tuples."""
    root = ET.parse(report).getroot()
    suite = root if root.tag == "testsuite" else root.find("testsuite")
    failures = []
    for case in root.iter("testcase"):
        classname = case.get("classname") or suite.get("name")
        test = case.get("name")
        name = f"{classname}.{test}"
        for problem in list(case.findall("failure")) + list(case.findall("error")):
            message = first_line(problem.get("message")) or first_line(problem.text)
            failures.append((name, message))
    return failures


def read_reports(pattern):
    """Return the number of reports, of tests, of skipped tests and the failures."""
    reports = glob.glob(pattern)
    tests = skipped = 0
    failures = []
    for report in reports:
        # The counts are in the first element: only the reports with failures are read whole
        suite = next(ET.iterparse(report, events=("start",)))[1]
        tests += int(suite.get("tests", 0))
        skipped += int(suite.get("skipped", 0))
        if int(suite.get("failures", 0)) or int(suite.get("errors", 0)):
            failures.extend(read_failures(report))
    return len(reports), tests, skipped, sorted(failures)


def escape(text):
    """Escape a text for a workflow command."""
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def main():
    """Print the failures, annotate them and write them on the summary page."""
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    title, pattern = sys.argv[1:]
    count, tests, skipped, failures = read_reports(pattern)

    lines = [f"## {title}", ""]
    if count == 0:
        lines.append("No test report: the tests did not run, see the log.")
        print(f"::error title={escape(title)}::No test report: the tests did not run")
    else:
        lines.append(
            f"Reports: {count}, tests: {tests}, skipped: {skipped}, failed: {len(failures)}."
        )
    if failures:
        lines += ["", "Failed tests:", ""]
        lines += [f"- `{name}`: {message}" for name, message in failures[:MAX_LISTED]]
        if len(failures) > MAX_LISTED:
            lines.append(f"- and {len(failures) - MAX_LISTED} more, see the log")
        for name, message in failures[:MAX_ANNOTATIONS]:
            print(f"::error title={escape(title)}::" + escape(f"{name}: {message}"))

    text = "\n".join(lines) + "\n"
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
            summary.write(text)


if __name__ == "__main__":
    main()
