#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Triage of the issues, and the issue that the pull requests of external contributors link to.

Usage:
  issue_triage.py label-new REPOSITORY ISSUE
  issue_triage.py label-removed REPOSITORY ISSUE
  issue_triage.py check-pr REPOSITORY PULL_REQUEST

label-new puts TRIAGE_NEEDED on a new issue.
label-removed runs when somebody removed it: it runs again the check of the open pull requests
that link the issue.
check-pr fails unless the line "Issue(s):" of the description links an issue that is not marked
TRIAGE_NEEDED. It does not check the pull requests of bots, nor of the users with triage access
or more (the roles of INTERNAL_ROLES, separated by commas): they are the ones who can remove the
label. GitHub lets nobody else change a label.

It never runs code of the pull request: it only reads the description and the GitHub API.
"""

import json
import os
import re
import subprocess
import sys

LABEL = "TRIAGE_NEEDED"
LABEL_COLOR = "fbca04"
LABEL_DESCRIPTION = "A member of the organization has to triage the issue"
ISSUE_REPOS = ("uyuni-project/uyuni", "uyuni-project/uyuni-tools")  # in lower case
CHECK_WORKFLOW = "linked-issue.yml"
INTERNAL_ROLES = "triage,write,maintain,admin"
REFERENCE = re.compile(
    r"https://github\.com/(?P<url>[\w.-]+/[\w.-]+)/(?:issues|pull)/(?P<n1>\d+)"
    r"|(?P<repo>[\w.-]+/[\w.-]+)#(?P<n2>\d+)"
    r"|(?<![\w/#])#(?P<n3>\d+)"
)
HELP = (
    "Link an issue in the line `Issue(s):` of the description, as `#123` or "
    "`uyuni-project/uyuni#123`. A member of the organization removes the label "
    f"{LABEL} when the issue is triaged, and then this check runs again. "
    "Open an issue first if there is none."
)


def gh(*args):
    """Run the GitHub CLI, with the token of GH_TOKEN"""
    return subprocess.run(["gh", *args], capture_output=True, text=True, check=False)


def api(path, *args):
    """Call the GitHub API and return its JSON answer: None if it has no content or does not exist"""
    result = gh("api", path, *args)
    if result.returncode != 0:
        if "HTTP 404" in result.stderr:
            return None
        raise RuntimeError(f"gh api {path}: {result.stderr.strip()}")
    return json.loads(result.stdout) if result.stdout.strip() else None


def issues_section(body):
    """The text after "Issue(s):" up to the next line of the template, None without that line"""
    body = re.sub(r"<!--.*?-->", "", body or "", flags=re.DOTALL)
    match = re.search(
        r"^[ \t]*Issue\(s\):(.*?)(?=^[ \t]*Port\(s\):|^[ \t]*- \[|^#{1,6} |\Z)",
        body,
        re.DOTALL | re.MULTILINE | re.IGNORECASE,
    )
    return match.group(1) if match else None


def references(text, repo):
    """The (repository, number) of the issues in a text: #1, owner/repo#1 or a link"""
    found = []
    for match in REFERENCE.finditer(text or ""):
        number = int(match.group("n1") or match.group("n2") or match.group("n3"))
        name = (match.group("url") or match.group("repo") or repo).lower()
        if (name, number) not in found:
            found.append((name, number))
    return found


def linked_issues(body, repo):
    """The issues a description links, None when it has no line "Issue(s):" """
    section = issues_section(body)
    return None if section is None else references(section, repo)


def add_label(repo, issue):
    """Put TRIAGE_NEEDED on an issue, after creating the label the first time"""
    gh(
        "api",
        f"repos/{repo}/labels",
        "-f",
        f"name={LABEL}",
        "-f",
        f"color={LABEL_COLOR}",
        "-f",
        f"description={LABEL_DESCRIPTION}",
    )
    api(f"repos/{repo}/issues/{issue}/labels", "-f", f"labels[]={LABEL}")


def label_new(repo, issue):
    """A new issue is to triage"""
    add_label(repo, issue)
    print(f"{repo}#{issue}: {LABEL} added")


def rerun_pull_requests(repo, issue):
    """Run again the failed check of the open pull requests of this repository that link the issue"""
    pulls = gh(
        "api",
        "--paginate",
        f"repos/{repo}/pulls?state=open&per_page=100",
        "--jq",
        ".[] | {number, body, sha: .head.sha}",
    )
    if pulls.returncode != 0:
        raise RuntimeError(f"gh api pulls: {pulls.stderr.strip()}")
    for line in pulls.stdout.splitlines():
        pull = json.loads(line)
        if (repo.lower(), issue) not in (linked_issues(pull["body"], repo) or []):
            continue
        runs = api(
            f"repos/{repo}/actions/workflows/{CHECK_WORKFLOW}/runs"
            f"?head_sha={pull['sha']}&event=pull_request&per_page=1"
        )
        run = runs["workflow_runs"][0] if runs and runs["workflow_runs"] else None
        if run and run["status"] == "completed" and run["conclusion"] == "failure":
            api(
                f"repos/{repo}/actions/runs/{run['id']}/rerun-failed-jobs", "-X", "POST"
            )
            print(f"#{pull['number']}: check run again")


def label_removed(repo, issue):
    """The issue is triaged: the pull requests that link it can pass"""
    rerun_pull_requests(repo, issue)


def check_issue(repo, number):
    """The problem of a linked issue, None when it is a triaged issue"""
    name = f"{repo}#{number}"
    issue = api(f"repos/{repo}/issues/{number}")
    if issue is None:
        return f"{name} does not exist."
    if "pull_request" in issue:
        return f"{name} is a pull request, not an issue."
    if LABEL.lower() in (label["name"].lower() for label in issue["labels"]):
        return f"{name} is not triaged: it has the label {LABEL}."
    return None


def is_internal(repo, user):
    """Whether the user has the access of the people who triage the issues"""
    permission = api(f"repos/{repo}/collaborators/{user}/permission") or {}
    role = permission.get("role_name") or permission.get("permission")
    return role in os.environ.get("INTERNAL_ROLES", INTERNAL_ROLES).split(",")


def check_pr(repo, number):
    """Fail unless the pull request links a triaged issue"""
    pull = api(f"repos/{repo}/pulls/{number}")
    if pull["user"]["type"] == "Bot":
        print(f"Pull request of the bot {pull['user']['login']}: not checked")
        return 0
    if is_internal(repo, pull["user"]["login"]):
        print(f"{pull['user']['login']} triages issues: not checked")
        return 0
    repo = repo.lower()
    issues = linked_issues(pull["body"], repo)
    if issues is None:
        problems = ["The description has no line `Issue(s):`."]
    elif not issues:
        problems = ["The line `Issue(s):` of the description links no issue."]
    else:
        # Issues of other repositories, such as the private ones, do not count
        issues = [(name, n) for name, n in issues if name in (repo, *ISSUE_REPOS)]
        if issues:
            checked = [check_issue(name, n) for name, n in issues]
            problems = [problem for problem in checked if problem]
        else:
            problems = [
                f"The line `Issue(s):` links no issue of {' or '.join(sorted({repo, *ISSUE_REPOS}))}."
            ]
    for problem in problems:
        print(f"::error title=Linked issue::{problem}")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if problems and summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(
                "\n".join(f"- {problem}" for problem in problems) + f"\n\n{HELP}\n"
            )
    if not problems:
        print("Linked issues: " + ", ".join(f"{name}#{n}" for name, n in issues))
    return 1 if problems else 0


def main(argv):
    """Run the command of the arguments"""
    if len(argv) == 4 and argv[1] == "label-new":
        return label_new(argv[2], int(argv[3]))
    if len(argv) == 4 and argv[1] == "label-removed":
        return label_removed(argv[2], int(argv[3]))
    if len(argv) == 4 and argv[1] == "check-pr":
        return check_pr(argv[2], int(argv[3]))
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
