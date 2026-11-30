#!/usr/bin/env python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Weblate operations for the translation workflow.

Acts on the components of a Weblate project that use a given repository and
branch, by default the master-weblate components of uyuni-project/uyuni. The
API token is read from the WEBLATE_TOKEN environment variable; listing works
without it.
"""

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request


def call(url, data=None):
    """Call the Weblate API, with a POST when data is given, and return the JSON answer."""
    headers = {"Accept": "application/json", "User-Agent": "uyuni-weblate-sync"}
    token = os.environ.get("WEBLATE_TOKEN")
    if token:
        headers["Authorization"] = "Token " + token
    body = None
    if data is not None:
        body = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=body, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        sys.exit(url + ": " + str(error))


def components(api, project, repo, branch):
    """Return the API URLs of the components that use repo and branch."""
    found = []
    url = api + "/projects/" + project + "/components/"
    while url:
        page = call(url)
        for component in page["results"]:
            if component["branch"] == branch and component["repo"].endswith(repo):
                found.append(component["url"])
        url = page["next"]
    return found


def wait(component, flag):
    """Wait until the repository of a component no longer reports flag."""
    for _ in range(30):
        status = call(component + "repository/")
        if status.get("merge_failure"):
            sys.exit(component + ": merge failure: " + status["merge_failure"])
        if not status.get(flag):
            return
        time.sleep(10)
    sys.exit(component + ": still " + flag + " after 5 minutes")


def main():
    """Run the requested operation on every matching component."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "operation",
        choices=["list", "lock", "unlock", "push", "pull"],
        help="push commits and pushes the pending translations, pull fetches the repository",
    )
    parser.add_argument("--api", default="https://l10n.opensuse.org/api")
    parser.add_argument("--project", default="uyuni")
    parser.add_argument("--repo", default="github.com:uyuni-project/uyuni.git")
    parser.add_argument("--branch", default="master-weblate")
    args = parser.parse_args()

    found = components(args.api, args.project, args.repo, args.branch)
    if not found:
        sys.exit(
            "No component of " + args.project + " uses " + args.repo + " " + args.branch
        )
    for component in found:
        print(args.operation + ": " + component)
        if args.operation in ("lock", "unlock"):
            call(component + "lock/", {"lock": args.operation == "lock"})
        elif args.operation == "push":
            call(component + "repository/", {"operation": "commit"})
            call(component + "repository/", {"operation": "push"})
            wait(component, "needs_push")
        elif args.operation == "pull":
            call(component + "repository/", {"operation": "pull"})
            wait(component, "needs_merge")


if __name__ == "__main__":
    main()
