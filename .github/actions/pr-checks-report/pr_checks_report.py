#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Comment on a pull request with the result of all its checks, once they have finished.

Usage: pr_checks_report.py REPOSITORY HEAD_OWNER HEAD_BRANCH HEAD_SHA

The workflows that are not reported, separated by commas, are in the variable EXCLUDE.
The slow ones, the acceptance tests, are in ACCEPTANCE: the comment does not wait for them, it shows
that they run and is updated when they finish, and a failure of one is a failure of the pull request.
The label of the pull requests whose checks all passed is in LABEL (tests-passed by default, none if empty):
it is set when every check has passed, and removed as soon as they are not all green. When the first check
of a new commit finishes, the comment says that they run: the run that started the report is in RUN_ID.
It never runs code of the pull request: it only reads the GitHub API.
"""

import json
import os
import re
import subprocess
import sys

MARKER = "<!-- uyuni-pr-checks-report -->"
MAX_FAILURES = 10
MAX_BODY = 60000
LABEL_COLOR = "0e8a16"
LABEL_DESCRIPTION = "The checks of the last commit have all passed"
# Rendered by GitHub as a coloured box
ALERT_FAILED = (
    "> [!CAUTION]",
    "> **A human reviews this pull request only after all its checks pass.**"
    " Fix the checks listed below and push: this comment is updated when they"
    " finish again.",
)
ALERT_WAITING = (
    "> [!NOTE]",
    "> **The acceptance tests are still running.** This pull request is ready for a"
    " human review when they pass too: this comment is updated when they finish.",
)
ALERT_PASSED = (
    "> [!IMPORTANT]",
    "> **All checks passed: this pull request is ready for a human review.**"
    " It is merged only after that review.",
)
ALERT_RUNNING = (
    "> [!NOTE]",
    "> **The checks of this commit are running.** This comment is updated when they"
    " finish.",
)
FAILED = ("failure", "timed_out", "startup_failure", "action_required")
# What a failed step prints that helps: a message, a test, a lint or a license finding
INTERESTING = re.compile(
    r"\berror\b|\bfailed\b|would reformat|Traceback|: [CRWEF]\d{4}:|"
    r"no copyright|not idempotent|^\s*\* [^\s:]+$",
    re.IGNORECASE,
)
GENERIC = ("Process completed with exit code", "Node.js 20 is deprecated")
TIME = re.compile(r"^(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)\S*Z? (.*)$")


def gh(*args):
    """Run the GitHub CLI and return its standard output"""
    result = subprocess.run(["gh", *args], check=True, capture_output=True, text=True)
    return result.stdout


def api(path):
    """Read a JSON document from the GitHub API"""
    return json.loads(gh("api", path))


def text(value, limit=100):
    """Text from a workflow file of the pull request, on one line, without links or mentions"""
    return re.sub(r"[@<>\[\]|`\r\n]", " ", str(value)).strip()[:limit]


def code(value):
    """Text as inline code: a message cannot add markdown, links or mentions"""
    return "`" + " ".join(str(value).replace("`", "'").split())[:300] + "`"


def find_pull_request(repo, owner, branch, sha):
    """The open pull request with this head: GitHub leaves the list of the run empty for forks"""
    pulls = api(f"repos/{repo}/pulls?head={owner}:{branch}&state=open&per_page=100")
    for pull in pulls:
        if pull["head"]["sha"] == sha:
            return pull
    return None


def latest_runs(repo, sha, excluded):
    """The most recent run of each workflow for the commit, without the skipped ones"""
    runs = api(
        f"repos/{repo}/actions/runs?head_sha={sha}&event=pull_request&per_page=100"
    )
    latest = {}
    for run in sorted(runs["workflow_runs"], key=lambda r: r["created_at"]):
        if run["name"] not in excluded:
            latest[run["name"]] = run
    return {name: run for name, run in latest.items() if run["conclusion"] != "skipped"}


def step_output(repo, job, step):
    """The interesting lines the failed step printed, cut out of the log by the time of the step"""
    job_id = job["id"]
    log = subprocess.run(
        [
            "gh",
            "api",
            "--allow-escape-sequences",
            f"repos/{repo}/actions/jobs/{job_id}/logs",
        ],
        capture_output=True,
        text=True,
        check=False,
    ).stdout
    begin, end = step["started_at"][:19], step["completed_at"][:19]
    lines = []
    for raw in log.splitlines():
        match = TIME.match(re.sub(r"\x1b\[[0-9;]*m", "", raw))
        if not match or not begin <= match.group(1) <= end:
            continue
        line = match.group(2)
        if line.startswith(("##[", "[command]")) or any(g in line for g in GENERIC):
            continue
        lines.append(line)
    chosen = [line for line in lines if INTERESTING.search(line)] or lines[-3:]
    return list(dict.fromkeys(chosen))


def failed_jobs(repo, run):
    """For each failed job: its link, its failed steps and what they say"""
    result = []
    run_id = run["id"]
    for job in api(f"repos/{repo}/actions/runs/{run_id}/jobs?per_page=100")["jobs"]:
        if job["conclusion"] not in FAILED:
            continue
        steps = [s for s in job["steps"] if s["conclusion"] == "failure"]
        job_id = job["id"]
        notes = api(f"repos/{repo}/check-runs/{job_id}/annotations?per_page=50")
        messages = [
            " ".join(n["message"].split())
            for n in notes
            if n["annotation_level"] == "failure"
        ]
        messages = list(
            dict.fromkeys(m for m in messages if m and not any(g in m for g in GENERIC))
        )
        if not messages and steps:
            messages = step_output(repo, job, steps[0])
        result.append((job, steps, messages))
    return result


def running_report(pull):
    """The comment while the checks of the commit run"""
    commit = pull["head"]["sha"][:9]
    lines = [
        MARKER,
        "## Test results",
        "",
        *ALERT_RUNNING,
        "",
        f"Commit {commit}: ⏳ checks running",
    ]
    return "\n".join(lines) + "\n"


def build_report(repo, pull, runs, slow=None):
    """The comment: runs have finished, the slow ones (acceptance tests) may still run"""
    slow = slow or {}
    everything = {**runs, **slow}
    running = [(n, r) for n, r in sorted(slow.items()) if r["status"] != "completed"]
    ordered = sorted(
        (n, r) for n, r in everything.items() if r["status"] == "completed"
    )
    failed = [(name, run) for name, run in ordered if run["conclusion"] in FAILED]
    other = [
        (name, run)
        for name, run in ordered
        if run["conclusion"] not in FAILED + ("success",)
    ]
    passed = [(name, run) for name, run in ordered if run["conclusion"] == "success"]
    commit = pull["head"]["sha"][:9]
    total = len(everything)
    if failed:
        summary = f"❌ {len(failed)} of {total} checks failed"
    elif other:
        summary = f"⚪ {len(other)} of {total} checks did not pass"
    elif running:
        summary = (
            f"⏳ {len(passed)} of {total} checks passed, {len(running)} still running"
        )
    else:
        summary = f"✅ All {total} checks passed"
    if failed or other:
        alert = ALERT_FAILED
    elif running:
        alert = ALERT_WAITING
    else:
        alert = ALERT_PASSED
    lines = [
        MARKER,
        "## Test results",
        "",
        *alert,
        "",
        f"Commit {commit}: {summary}",
        "",
    ]

    def title(name):
        return text(name) + (" (acceptance tests)" if name in slow else "")

    if failed or other or running:
        lines += ["| Check | Result | Run |", "| --- | --- | --- |"]
        for name, run in failed + other + running:
            if run["status"] != "completed":
                result = "⏳ running"
            elif run["conclusion"] in FAILED:
                result = "❌ failed"
            else:
                result = "⚪ " + text(run["conclusion"])
            url = run["html_url"]
            lines.append(f"| {title(name)} | {result} | [run]({url}) |")
        lines.append("")
    for name, run in failed:
        for job, steps, messages in failed_jobs(repo, run):
            step = ", ".join(text(s["name"]) for s in steps) or "-"
            job_name = text(job["name"])
            job_url = job["html_url"]
            lines += [
                f"**{title(name)}**, job {job_name}, step {step} ([log]({job_url}))",
                "",
            ]
            lines += [f"- {code(m)}" for m in messages[:MAX_FAILURES]]
            if len(messages) > MAX_FAILURES:
                lines.append(f"- and {len(messages) - MAX_FAILURES} more, see the log")
            lines.append("")
    if passed:
        lines += [f"<details><summary>{len(passed)} checks passed</summary>", ""]
        for name, run in passed:
            url = run["html_url"]
            lines.append(f"- {title(name)} ([run]({url}))")
        lines += ["", "</details>"]
    body = "\n".join(lines).rstrip() + "\n"
    if len(body) > MAX_BODY:
        body = (
            body[:MAX_BODY].rsplit("\n", 1)[0]
            + "\n\nThe report was cut: see the checks of the pull request.\n"
        )
    return body


def set_label(repo, pull, label, wanted):
    """Set or remove the label of a pull request, when it is not already so"""
    if not label or wanted == any(item["name"] == label for item in pull["labels"]):
        return
    action = "add" if wanted else "remove"
    if os.environ.get("DRY_RUN"):
        print(f"Would {action} the label {label}")
        return
    number = pull["number"]
    if wanted:
        known = subprocess.run(
            ["gh", "api", f"repos/{repo}/labels/{label}"],
            capture_output=True,
            check=False,
        )
        if known.returncode != 0:
            gh(
                "api",
                f"repos/{repo}/labels",
                "-f",
                f"name={label}",
                "-f",
                f"color={LABEL_COLOR}",
                "-f",
                f"description={LABEL_DESCRIPTION}",
            )
        gh("api", f"repos/{repo}/issues/{number}/labels", "-f", f"labels[]={label}")
    else:
        gh("api", "-X", "DELETE", f"repos/{repo}/issues/{number}/labels/{label}")
    print(f"The label {label} is " + ("set" if wanted else "removed"))


def post(repo, number, body):
    """Create the comment, or update the one of an earlier commit"""
    comments = api(f"repos/{repo}/issues/{number}/comments?per_page=100")
    existing = [c for c in comments if MARKER in c["body"]]
    if existing and existing[0]["body"].strip() == body.strip():
        print("The comment is up to date")
    elif existing:
        comment_id = existing[0]["id"]
        gh(
            "api",
            "-X",
            "PATCH",
            f"repos/{repo}/issues/comments/{comment_id}",
            "-f",
            f"body={body}",
        )
        print(f"Updated the comment {comment_id}")
    else:
        gh(
            "api",
            "-X",
            "POST",
            f"repos/{repo}/issues/{number}/comments",
            "-f",
            f"body={body}",
        )
        print("Created the comment")


def report(repo, pull, excluded, acceptance, label, trigger=0):
    """Comment on an open pull request with the checks of its head, and set its label;
    trigger is the run whose end started the report"""
    if pull["draft"]:
        set_label(repo, pull, label, False)
        print("The pull request is a draft: nothing to report")
        return
    sha = pull["head"]["sha"]
    runs = latest_runs(repo, sha, excluded)
    if not runs:
        print("No check ran for this commit")
        return
    slow = {name: run for name, run in runs.items() if name in acceptance}
    runs = {name: run for name, run in runs.items() if name not in acceptance}
    unfinished = [name for name, run in runs.items() if run["status"] != "completed"]
    labelled = any(item["name"] == label for item in pull["labels"])
    # The check of a new commit that finished first says that the checks run, and so does any
    # of a pull request still marked as passed; the last one reports
    finished = [run for run in runs.values() if run["status"] == "completed"]
    first = min(finished, key=lambda run: (run["updated_at"], run["id"]), default=None)
    if unfinished and not (labelled or (first and first["id"] == trigger)):
        print(
            "Still running, the last one to finish reports: "
            + ", ".join(sorted(unfinished))
        )
        return
    number = pull["number"]
    pull = api(f"repos/{repo}/pulls/{number}")
    if pull["state"] != "open" or pull["head"]["sha"] != sha:
        print("The pull request changed meanwhile: its next event reports it")
        return
    if unfinished:
        body = running_report(pull)
        passed = False
    else:
        body = build_report(repo, pull, runs, slow)
        passed = all(
            run["conclusion"] == "success" for run in {**runs, **slow}.values()
        )
    if os.environ.get("DRY_RUN"):
        print(body)
    else:
        post(repo, number, body)
    set_label(repo, pull, label, passed)


def main():
    repo, owner, branch, sha = sys.argv[1:5]
    excluded = {
        name.strip()
        for name in os.environ.get("EXCLUDE", "").split(",")
        if name.strip()
    }
    acceptance = {
        name.strip()
        for name in os.environ.get("ACCEPTANCE", "").split(",")
        if name.strip()
    }
    label = os.environ.get("LABEL", "tests-passed")
    pull = find_pull_request(repo, owner, branch, sha)
    if pull is None:
        print("No open pull request has this commit as its head: nothing to report")
        return 0
    report(repo, pull, excluded, acceptance, label, int(os.environ.get("RUN_ID") or 0))
    return 0


if __name__ == "__main__":
    sys.exit(main())
