#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Fail when a commit of a pull request is not signed with a key that GitHub verifies.

Usage: signed_commits.py REPOSITORY PULL_REQUEST

The branch rules only stop the merge of a pull request with an unsigned commit: this
tells the author when the pull request is opened or pushed to, and the report of the
checks shows it. It never runs code of the pull request: it only reads the GitHub API.
"""

import json
import os
import subprocess
import sys

MAX_COMMITS = 250  # what the API returns for a pull request
REASONS = {
    "unsigned": "not signed",
    "unknown_key": "signed with a key that is not in your GitHub account",
    "no_user": "the email of the commit is not linked to a GitHub account",
    "bad_email": "the email of the signature is not verified in your GitHub account",
    "expired_key": "the key is expired",
    "not_signing_key": "the key cannot sign",
    "invalid": "the signature is not valid",
    "malformed_signature": "the signature is malformed",
    "gpgverify_unavailable": "GitHub could not check it, run the check again",
    "gpgverify_error": "GitHub could not check it, run the check again",
}
HELP = """Sign the commits and push them again:

```bash
git rebase --exec 'git commit --amend --no-edit -S' origin/<the branch of the pull request>
git push --force-with-lease
```

GitHub must know the key: add it in Settings, SSH and GPG keys, and with an SSH key,
as a "Signing Key". The branch rules do not merge a pull request with an unsigned commit."""


def escape(value):
    """Text for a workflow command: a commit message cannot add a command or a line"""
    return str(value).replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def code(value):
    """Text as inline code: a message cannot add markdown, links or mentions"""
    return "`" + " ".join(str(value).replace("`", "'").split())[:80] + "`"


def commits(repo, number):
    """The commits of the pull request, as (short id, subject, verified, reason)"""
    result = subprocess.run(
        [
            "gh",
            "api",
            f"repos/{repo}/pulls/{number}/commits?per_page=100",
            "--paginate",
            "--jq",
            '.[] | {sha, subject: (.commit.message | split("\\n")[0]),'
            " verified: .commit.verification.verified,"
            " reason: .commit.verification.reason}",
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        raise RuntimeError(f"gh api commits: {result.stderr.strip()}")
    found = [json.loads(line) for line in result.stdout.splitlines()]
    return [(c["sha"][:9], c["subject"], c["verified"], c["reason"]) for c in found]


def check(repo, number):
    """Report the commits that GitHub does not verify, and return how many they are"""
    found = commits(repo, number)
    unsigned = [c for c in found if not c[2]]
    for sha, subject, _, reason in unsigned:
        meaning = REASONS.get(reason, reason)
        print(
            f"::error title=Unsigned commit::{escape(sha)} {escape(subject)}: {meaning}"
        )
    if len(found) >= MAX_COMMITS:
        print(f"::warning::Only the first {MAX_COMMITS} commits are checked")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if unsigned and summary:
        with open(summary, "a", encoding="utf-8") as out:
            for sha, subject, _, reason in unsigned:
                out.write(
                    f"- {code(sha)} {code(subject)}: {REASONS.get(reason, reason)}\n"
                )
            out.write("\n" + HELP + "\n")
    if not unsigned:
        print(f"All {len(found)} commits are signed")
    return len(unsigned)


def main(argv):
    """Run the check for the pull request of the arguments"""
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    return 1 if check(argv[1], int(argv[2])) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
