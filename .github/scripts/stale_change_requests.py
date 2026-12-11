#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Close the pull requests whose requested changes nobody answered.

Usage: stale_change_requests.py REPOSITORY

A pull request with requested changes that its author did not answer for WARN_DAYS (23)
gets a comment that says it will be closed. When the requested changes are still not
answered after CLOSE_DAYS (30), and the comment is at least CLOSE_DAYS - WARN_DAYS old,
it is closed. An answer is a push, a comment or a review of the author, or a new
request of review. Drafts, and the pull requests whose review was dismissed or approved
after, are left alone. With DRY_RUN set, it only prints what it would do.

It never runs code of the pull request: it only reads the GitHub API.
"""

import json
import os
import subprocess
import sys
from datetime import datetime, timezone

MARKER = "<!-- uyuni-stale-change-requests -->"
QUERY = """
query($owner: String!, $name: String!, $after: String) {
  repository(owner: $owner, name: $name) {
    pullRequests(states: OPEN, first: 30, after: $after) {
      pageInfo { hasNextPage endCursor }
      nodes {
        number
        isDraft
        reviewDecision
        author { login __typename }
        reviews(last: 50) { nodes { state submittedAt author { login } } }
        comments(last: 30) { nodes { createdAt body author { login } } }
        timelineItems(last: 100, itemTypes: [PULL_REQUEST_COMMIT, REVIEW_REQUESTED_EVENT,
                                             HEAD_REF_FORCE_PUSHED_EVENT, PULL_REQUEST_REVIEW]) {
          nodes {
            __typename
            ... on PullRequestCommit { commit { committedDate } }
            ... on ReviewRequestedEvent { createdAt }
            ... on HeadRefForcePushedEvent { createdAt }
            ... on PullRequestReview { submittedAt author { login } }
          }
        }
      }
    }
  }
}
"""


def when(value):
    """A date of the GitHub API"""
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def login(actor):
    """The user name of an author that may have been deleted"""
    return (actor or {}).get("login")


def requested_since(pull):
    """When the requests of changes that still stand were made: the latest one, None without"""
    latest = {}
    for review in pull["reviews"]["nodes"]:
        if review["state"] in ("APPROVED", "CHANGES_REQUESTED", "DISMISSED"):
            latest[login(review["author"])] = review
    dates = [
        when(r["submittedAt"])
        for r in latest.values()
        if r["state"] == "CHANGES_REQUESTED"
    ]
    return max(dates, default=None)


def last_answer(pull, since):
    """The last thing the author did after the request, or the request itself: the warnings
    of this script do not count, as the author may be the bot that writes them"""
    author = login(pull["author"])
    dates = [since]
    for item in pull["timelineItems"]["nodes"]:
        kind = item["__typename"]
        if kind == "PullRequestCommit":
            dates.append(when(item["commit"]["committedDate"]))
        elif kind in ("ReviewRequestedEvent", "HeadRefForcePushedEvent"):
            dates.append(when(item["createdAt"]))
        elif kind == "PullRequestReview" and login(item["author"]) == author:
            dates.append(when(item["submittedAt"]))
    dates += [
        when(c["createdAt"])
        for c in pull["comments"]["nodes"]
        if login(c["author"]) == author and MARKER not in c["body"]
    ]
    return max(dates)


def decide(pull, now, warn_days, close_days):
    """What to do with a pull request: ("warn" | "close" | "skip", days without an answer)"""
    if pull["isDraft"] or pull["reviewDecision"] != "CHANGES_REQUESTED":
        return "skip", 0
    since = requested_since(pull)
    if since is None:
        return "skip", 0
    answered = last_answer(pull, since)
    idle = (now - answered).days
    warnings = [
        when(c["createdAt"]) for c in pull["comments"]["nodes"] if MARKER in c["body"]
    ]
    warned = max((w for w in warnings if w > answered), default=None)
    if idle >= close_days and warned and (now - warned).days >= close_days - warn_days:
        return "close", idle
    if idle >= warn_days and not warned:
        return "warn", idle
    return "skip", idle


def message(action, pull, idle, warn_days, close_days):
    """The comment of the warning or of the closing"""
    author = login(pull["author"])
    mention = "" if (pull["author"] or {}).get("__typename") == "Bot" else f"@{author} "
    if action == "warn":
        return (
            f"{MARKER}\n{mention}the changes requested in this pull request have had no answer for "
            f"{idle} days. It will be closed in {close_days - warn_days} days, unless you push a "
            "change, reply here or ask for a new review."
        )
    return (
        f"{MARKER}\nClosed: the changes requested in this pull request had no answer for {idle} "
        "days. When you have made them, push them and ask a maintainer to reopen it, or open a "
        "new pull request. The branch is not deleted."
    )


def gh(*args):
    """Run the GitHub CLI and return its standard output"""
    result = subprocess.run(["gh", *args], capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise RuntimeError(f"gh {args[0]} {args[1]}: {result.stderr.strip()}")
    return result.stdout


def open_pulls(repo):
    """The open pull requests, with what decide needs"""
    owner, name = repo.split("/")
    after = None
    while True:
        args = [
            "api",
            "graphql",
            "-f",
            f"query={QUERY}",
            "-F",
            f"owner={owner}",
            "-F",
            f"name={name}",
        ]
        if after:
            args += ["-F", f"after={after}"]
        page = json.loads(gh(*args))["data"]["repository"]["pullRequests"]
        yield from page["nodes"]
        if not page["pageInfo"]["hasNextPage"]:
            return
        after = page["pageInfo"]["endCursor"]


def run(repo):
    """Warn and close the pull requests that need it, and return what was done"""
    warn_days = int(os.environ.get("WARN_DAYS") or 23)
    close_days = int(os.environ.get("CLOSE_DAYS") or 30)
    dry = bool(os.environ.get("DRY_RUN"))
    now = datetime.now(timezone.utc)
    done = []
    for pull in open_pulls(repo):
        action, idle = decide(pull, now, warn_days, close_days)
        if action == "skip":
            continue
        number = pull["number"]
        print(
            f"#{number}: {action}, {idle} days without an answer"
            + (" (dry run)" if dry else "")
        )
        done.append((number, action))
        if dry:
            continue
        text = message(action, pull, idle, warn_days, close_days)
        gh("api", f"repos/{repo}/issues/{number}/comments", "-f", f"body={text}")
        if action == "close":
            gh(
                "api",
                "-X",
                "PATCH",
                f"repos/{repo}/pulls/{number}",
                "-f",
                "state=closed",
            )
    kinds = ", ".join(sorted({action for _, action in done}))
    print(
        f"{len(done)} pull requests to {kinds}" if done else "Nothing to warn or close"
    )
    return done


def main(argv):
    """Run for the repository of the arguments"""
    if len(argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    run(argv[1])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
