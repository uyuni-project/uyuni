#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Comment on a pull request with the result of all its checks, once they have finished.

Usage: pr_checks_report.py REPOSITORY HEAD_OWNER HEAD_BRANCH HEAD_SHA
       BASE=<branch> pr_checks_report.py REPOSITORY

The workflows that are not reported, separated by commas, are in the variable EXCLUDE.
The slow ones, the acceptance tests, are in ACCEPTANCE: the comment does not wait for them, it shows
that they run and is updated when they finish, and a failure of one is a failure of the pull request.
The label of the pull requests whose checks all passed is in LABEL (tests-passed by default, none if empty):
it is set when every check has passed, and removed as soon as they are not all green. When the first check
of a new commit finishes, the comment says that they run: the run that started the report is in RUN_ID.
A pull request with conflicts, or behind its base when the branch rules require it to be up to date, gets
the label needs-rebase, a failed status Rebase and, in the comment, the commands to rebase it. With BASE,
after a push to that branch or every hour, the open pull requests into it whose need for a rebase changed
are reported, which also covers a push with conflicts, when GitHub runs no check, and drafts lose the labels.
The runs of a pull request from outside the project wait for the approval of a maintainer: they are
not failures, and the comment says that they wait. A scan also runs for such a pull request, once for
each commit and description, the checks that only read it as data (pre_approval.py), and shows their
results in the comment and in the status Before approval.
It never runs code of the pull request: it only reads the GitHub API and files as data.
"""

import json
import os
import re
import subprocess
import sys
import time

import pre_approval

MARKER = "<!-- uyuni-pr-checks-report -->"
MAX_FAILURES = 10
MAX_BODY = 60000
LABEL_COLOR = "0e8a16"
LABEL_DESCRIPTION = "All the checks of the last commit passed and it needs no rebase"
REBASE_LABEL = "needs-rebase"
REBASE_COLOR = "d93f0b"
REBASE_DESCRIPTION = "The pull request has to be rebased onto its base branch"
REBASE_STATUS = "Rebase"
APPROVAL_STATUS = "Before approval"
MAX_WAITING = 20
# Rendered by GitHub as a coloured box
ALERT_FAILED = (
    "> [!CAUTION]",
    "> **A human reviews this pull request only when it needs no rebase and all its"
    " checks pass.** Fix what is listed below and push: this comment is updated when"
    " the checks finish again.",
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
ALERT_APPROVAL = (
    "> [!NOTE]",
    "> **The checks of this pull request wait for a maintainer.** GitHub runs the checks of a"
    " pull request from outside the project only after a maintainer approves them. A human"
    " reviews it when they all pass and it needs no rebase: this comment is updated when"
    " they finish.",
)
ALERT_RUNNING = (
    "> [!NOTE]",
    "> **The checks of this commit are running.** A human reviews this pull request"
    " when they all pass and it needs no rebase: this comment is updated when they"
    " finish.",
)
FAILED = ("failure", "timed_out", "startup_failure")
WAITING = "action_required"
# What a failed step prints that helps: a message, a test, a lint or a license finding
INTERESTING = re.compile(
    r"\berror\b|\bfailed\b|would reformat|Traceback|: [CRWEF]\d{4}:|"
    r"no copyright|not idempotent|^\s*\* [^\s:]+$",
    re.IGNORECASE,
)
GENERIC = ("Process completed with exit code", "Node.js 20 is deprecated")
TIME = re.compile(r"^(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)\S*Z? (.*)$")
# The open pull requests into a branch, and whether GitHub can merge them: GitHub times out
# computing it for more than about 30 at a time
PULL_REQUESTS = """
query($owner: String!, $name: String!, $base: String!, $endCursor: String) {
  repository(owner: $owner, name: $name) {
    pullRequests(states: OPEN, baseRefName: $base, first: 25, after: $endCursor) {
      pageInfo { hasNextPage endCursor }
      nodes {
        number isDraft headRefOid body mergeable mergeStateStatus
        labels(first: 100) { nodes { name } }
      }
    }
  }
}
"""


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


def rebase_lines(repo, base, reason):
    """Why the pull request has to be rebased, and the commands, under the alert"""
    problem = "It has conflicts with" if reason == "conflicts" else "It is behind"
    return [
        f"**{problem} {text(base)}:** rebase it.",
        "",
        "```bash",
        f"git fetch https://github.com/{repo}.git {text(base)}",
        "git rebase -S FETCH_HEAD  # on a conflict: fix the files, git add them, git rebase --continue",
        "git push --force-with-lease",
        "```",
        "",
    ]


def running_report(repo, pull, runs, reason):
    """The comment while the checks of the commit run, or while conflicts stop them"""
    lines = [MARKER, "## Test results", ""]
    lines += [*(ALERT_FAILED if reason else ALERT_RUNNING), ""]
    if reason:
        lines += rebase_lines(repo, pull["base"]["ref"], reason)
    if not runs and reason == "conflicts":
        state = "GitHub runs the checks once the conflicts are solved"
    else:
        state = "⏳ checks running"
    commit = pull["head"]["sha"][:9]
    lines.append(f"Commit {commit}: {state}")
    return "\n".join(lines) + "\n"


def waiting_report(repo, pull, reason, results=()):
    """The comment while the checks wait for the approval of a maintainer, with the results of the
    checks that only read the pull request, which run before it"""
    failed = [(name, problems) for name, problems in results if problems]
    passed = [name for name, problems in results if problems == []]
    unchecked = [name for name, problems in results if problems is None]
    retry = any(name == "Linked issue" for name, _ in failed)
    lines = [MARKER, pre_approval.fingerprint(pull, retry), "## Test results", ""]
    lines += [*(ALERT_FAILED if reason or failed else ALERT_APPROVAL), ""]
    if reason:
        lines += rebase_lines(repo, pull["base"]["ref"], reason)
    commit = pull["head"]["sha"][:9]
    waits = (
        "The checks that build and run its code wait for the approval of a maintainer."
    )
    if failed:
        total = len(failed) + len(passed)
        summary = f"❌ {len(failed)} of {total} checks failed. {waits}"
    elif passed:
        summary = f"✅ The {len(passed)} checks that only read it passed. {waits}"
    else:
        summary = f"⏳ {waits}"
    lines += [f"Commit {commit}: {summary}", ""]
    if failed:
        lines += ["| Check | Result |", "| --- | --- |"]
        lines += [f"| {text(name)} | ❌ failed |" for name, _ in failed]
        lines.append("")
    for name, problems in failed:
        lines += [f"**{text(name)}**", ""]
        lines += [f"- {code(problem)}" for problem in problems[:MAX_FAILURES]]
        if len(problems) > MAX_FAILURES:
            lines.append(f"- and {len(problems) - MAX_FAILURES} more")
        lines.append("")
    if unchecked:
        lines += [
            "Not checked, see the log of the scan: " + ", ".join(map(text, unchecked)),
            "",
        ]
    if passed:
        lines += [f"<details><summary>{len(passed)} checks passed</summary>", ""]
        lines += [f"- {text(name)}" for name in passed] + ["", "</details>"]
    return "\n".join(lines).rstrip() + "\n"


def build_report(repo, pull, runs, slow=None, reason=None):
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
    if reason or failed or other:
        alert = ALERT_FAILED
    elif running:
        alert = ALERT_WAITING
    else:
        alert = ALERT_PASSED
    lines = [MARKER, "## Test results", "", *alert, ""]
    if reason:
        lines += rebase_lines(repo, pull["base"]["ref"], reason)
    lines += [f"Commit {commit}: {summary}", ""]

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


def set_label(
    repo, pull, label, wanted, color=LABEL_COLOR, description=LABEL_DESCRIPTION
):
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
                f"color={color}",
                "-f",
                f"description={description}",
            )
        gh("api", f"repos/{repo}/issues/{number}/labels", "-f", f"labels[]={label}")
    else:
        gh("api", "-X", "DELETE", f"repos/{repo}/issues/{number}/labels/{label}")
    print(f"The label {label} is " + ("set" if wanted else "removed"))


def rebase_reason(repo, pull):
    """Why the pull request has to be rebased (conflicts, behind or None), and the pull request
    now: GitHub computes in the background whether it can be merged"""
    number = pull["number"]
    for wait in (0, 3, 6, 12):
        time.sleep(wait)
        current = api(f"repos/{repo}/pulls/{number}")
        if current["mergeable"] is not None:
            break
    else:
        print("GitHub has not computed yet whether the pull request can be merged")
        labelled = any(item["name"] == REBASE_LABEL for item in current["labels"])
        return ("conflicts" if labelled else None), current
    if not current["mergeable"]:
        return "conflicts", current
    if current["mergeable_state"] == "behind":
        return "behind", current
    return None, current


def set_status(repo, sha, context, wanted, cleared, url):
    """Set a commit status to wanted, as (state, description), when it is not already so; with
    None, a status that was set turns into a success with the description cleared"""
    statuses = api(f"repos/{repo}/commits/{sha}/statuses?per_page=100")
    latest = next((s for s in statuses if s["context"] == context), None)
    if wanted is None:
        if not latest or latest["description"] == cleared:
            return
        wanted = ("success", cleared)
    state, description = wanted
    if latest and (latest["state"], latest["description"]) == wanted:
        return
    if os.environ.get("DRY_RUN"):
        print(f"Would set the status {context} to {state}: {description}")
        return
    fields = ["-f", f"state={state}", "-f", f"context={context}"]
    fields += ["-f", f"description={description[:140]}"]
    if url:
        fields += ["-f", f"target_url={url}"]
    gh("api", f"repos/{repo}/statuses/{sha}", *fields)
    print(f"The status {context} is {state}: {description}")


def set_rebase_status(repo, sha, reason, base, url):
    """A failed status Rebase on the commit when it has to be rebased, a successful one
    when it had failed and it does not have to anymore"""
    wanted = None
    if reason:
        problem = "conflicts with" if reason == "conflicts" else "behind"
        wanted = ("failure", f"Needed: {problem} {base}")
    set_status(repo, sha, REBASE_STATUS, wanted, "Not needed anymore", url)


def set_approval_status(repo, sha, results, url):
    """The status Before approval: the checks that only read the pull request, which run while the
    others wait; none when they do not wait"""
    wanted = None
    ran = [name for name, problems in results or [] if problems is not None]
    if ran:
        failed = [name for name, problems in results if problems]
        state = "failure" if failed else "success"
        total = len(ran)
        wanted = (
            state,
            f"{len(failed)} of {total} checks failed; the others wait for the approval",
        )
        if not failed:
            wanted = (state, f"{total} checks passed; the others wait for the approval")
    set_status(repo, sha, APPROVAL_STATUS, wanted, "The checks run now", url)


def comments_of_report(repo, number):
    """The comments of the report on a pull request"""
    comments = api(f"repos/{repo}/issues/{number}/comments?per_page=100")
    return [c for c in comments if MARKER in c["body"]]


def post(repo, number, body):
    """Create the comment, or update the one of an earlier commit; return its address"""
    existing = comments_of_report(repo, number)
    if existing and existing[0]["body"].strip() == body.strip():
        print("The comment is up to date")
        return existing[0]["html_url"]
    if existing:
        comment_id = existing[0]["id"]
        comment = gh(
            "api",
            "-X",
            "PATCH",
            f"repos/{repo}/issues/comments/{comment_id}",
            "-f",
            f"body={body}",
        )
        print(f"Updated the comment {comment_id}")
    else:
        comment = gh(
            "api",
            "-X",
            "POST",
            f"repos/{repo}/issues/{number}/comments",
            "-f",
            f"body={body}",
        )
        print("Created the comment")
    return json.loads(comment)["html_url"]


def report(repo, pull, excluded, acceptance, label, trigger=0, forced=False):
    """Comment on an open pull request with the checks of its head, set its labels and status;
    trigger is the run whose end started the report, forced (a scan) reports also while the
    checks run"""
    if pull["draft"]:
        set_label(repo, pull, label, False)
        set_label(repo, pull, REBASE_LABEL, False)
        print("The pull request is a draft: nothing to report")
        return
    sha = pull["head"]["sha"]
    runs = latest_runs(repo, sha, excluded)
    if not runs and not forced:
        print("No check ran for this commit")
        return
    slow = {name: run for name, run in runs.items() if name in acceptance}
    runs = {name: run for name, run in runs.items() if name not in acceptance}
    unfinished = [name for name, run in runs.items() if run["status"] != "completed"]
    waiting = any(run["conclusion"] == WAITING for run in {**runs, **slow}.values())
    labelled = any(item["name"] == label for item in pull["labels"])
    # The check of a new commit that finished first says that the checks run, and so does any
    # of a pull request still marked as passed; the last one reports
    finished = [run for run in runs.values() if run["status"] == "completed"]
    first = min(finished, key=lambda run: (run["updated_at"], run["id"]), default=None)
    if unfinished and not (forced or labelled or (first and first["id"] == trigger)):
        print(
            "Still running, the last one to finish reports: "
            + ", ".join(sorted(unfinished))
        )
        return
    reason, pull = rebase_reason(repo, pull)
    if pull["state"] != "open" or pull["head"]["sha"] != sha:
        print("The pull request changed meanwhile: its next event reports it")
        return
    results = None
    if waiting:
        results = pre_approval.run_checks(repo, pull)
        body = waiting_report(repo, pull, reason, results)
        passed = False
    elif unfinished or not runs:
        body = running_report(repo, pull, runs, reason)
        passed = False
    else:
        body = build_report(repo, pull, runs, slow, reason)
        passed = not reason and all(
            run["conclusion"] == "success" for run in {**runs, **slow}.values()
        )
    url = None
    if os.environ.get("DRY_RUN"):
        print(body)
    else:
        url = post(repo, pull["number"], body)
    set_label(repo, pull, label, passed)
    set_label(repo, pull, REBASE_LABEL, bool(reason), REBASE_COLOR, REBASE_DESCRIPTION)
    set_rebase_status(repo, sha, reason, pull["base"]["ref"], url)
    set_approval_status(repo, sha, results, url)


def checked(repo, node):
    """Whether the comment has the results of the checks before the approval for the head commit
    and the description of the pull request"""
    comments = comments_of_report(repo, node["number"])
    pull = {"body": node["body"], "head": {"sha": node["headRefOid"]}}
    return bool(comments) and pre_approval.unchanged(comments[0]["body"], pull)


def scan(repo, base, excluded, acceptance, label):
    """After a push to the base branch, or every hour: report the open pull requests into it
    whose need for a rebase changed, once GitHub has computed again whether they can be
    merged, and the drafts that still have a label"""
    owner, name = repo.split("/")
    pulls = None
    for _ in range(4):
        time.sleep(30)
        try:
            output = gh(
                "api",
                "graphql",
                "--paginate",
                "-H",
                "GraphQL-Features: merge_info_preview",
                "-f",
                f"owner={owner}",
                "-f",
                f"name={name}",
                "-f",
                f"base={base}",
                "-f",
                f"query={PULL_REQUESTS}",
                "--jq",
                ".data.repository.pullRequests.nodes[] | tojson",
            )
        except subprocess.CalledProcessError as error:
            print("GitHub did not list the pull requests: " + error.stderr[:200])
            continue
        pulls = [json.loads(line) for line in output.splitlines() if line]
        unknown = [
            pull
            for pull in pulls
            if not pull["isDraft"] and pull["mergeable"] == "UNKNOWN"
        ]
        if not unknown:
            break
        print(f"GitHub computes whether {len(unknown)} pull requests can be merged")
    if pulls is None:
        sys.exit("GitHub did not list the pull requests")
    waiting = set()
    try:
        waiting = pre_approval.waiting_head_shas(repo)
    except subprocess.CalledProcessError as error:
        print("GitHub did not list the runs that wait: " + error.stderr[:200])
    budget = MAX_WAITING
    for pull in pulls:
        names = {item["name"] for item in pull["labels"]["nodes"]}
        needed = (
            pull["mergeable"] == "CONFLICTING" or pull["mergeStateStatus"] == "BEHIND"
        )
        if pull["isDraft"]:
            state = "a draft" if names & {label, REBASE_LABEL} else None
        elif pull["mergeable"] != "UNKNOWN" and needed != (REBASE_LABEL in names):
            state = "to rebase" if needed else "rebased"
        elif pull["headRefOid"] in waiting and budget and not checked(repo, pull):
            state = "its checks wait for the approval"
            budget -= 1
        else:
            state = None
        if state:
            number = pull["number"]
            print(f"Pull request {number}: {state}")
            pull = api(f"repos/{repo}/pulls/{number}")
            report(repo, pull, excluded, acceptance, label, forced=True)
    print(f"Checked {len(pulls)} pull requests into {base}")


def main():
    repo = sys.argv[1]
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
    if os.environ.get("BASE"):
        scan(repo, os.environ["BASE"], excluded, acceptance, label)
        return 0
    owner, branch, sha = sys.argv[2:5]
    pull = find_pull_request(repo, owner, branch, sha)
    if pull is None:
        print("No open pull request has this commit as its head: nothing to report")
        return 0
    report(repo, pull, excluded, acceptance, label, int(os.environ.get("RUN_ID") or 0))
    return 0


if __name__ == "__main__":
    sys.exit(main())
