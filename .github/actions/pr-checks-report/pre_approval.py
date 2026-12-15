#!/usr/bin/python3

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""The checks of a pull request that only read it as data, for before a maintainer approves its workflows.

Usage: pre_approval.py REPOSITORY PULL_REQUEST

GitHub runs the workflows of a pull request from outside the project only after a maintainer approves
them. These checks do not need that: they run from the default branch, read the description, the commits
and the list of files through the GitHub API, and the changed files as blobs of a partial clone, which is
never checked out. Nothing of the pull request is executed. A check runs when the repository has its
workflow, so the same file serves several repositories. The checks that build or run the code of the pull
request, such as the unit tests, are not here: they wait for the approval.
"""

import atexit
import fnmatch
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

WORKFLOWS = ".github/workflows"
MAX_FILES = 300
MAX_BLOB = 5_000_000
MAX_PROBLEMS = 20
TIMEOUT = 300
UNCHECKED_DONE = re.compile(r"^\s*-\s*\[\s*\]\s*\**\s*done\s*\**\s*$", re.I | re.M)
ANNOTATION = re.compile(r"^::error.*?::(.*)$")
MARKER = re.compile(r"<!-- pre-approval (head=\w+ body=\w+)( retry)? -->")
# Checks of the repository that read the pull request as data, with the workflow that has them
SCRIPTS = (
    ("Linked issue", ".github/scripts/issue_triage.py", ["check-pr"]),
    ("Signed commits", ".github/scripts/signed_commits.py", []),
)
STORES = {}


class Skipped(Exception):
    """A check that cannot run for this pull request"""


def run(args, cwd=None, env=None):
    """Run a program, whatever its exit status"""
    return subprocess.run(
        args,
        cwd=cwd,
        env=env,
        capture_output=True,
        text=True,
        check=False,
        timeout=TIMEOUT,
    )


def gh(*args):
    """Run the GitHub CLI and return its standard output"""
    result = subprocess.run(["gh", *args], check=True, capture_output=True, text=True)
    return result.stdout


def api_list(path, expression):
    """The lines of the expression for each page of a list of the GitHub API"""
    return gh("api", "--paginate", path, "--jq", expression).splitlines()


def waiting_head_shas(repo):
    """The head commits of the pull requests whose runs wait for the approval of a maintainer"""
    path = f"repos/{repo}/actions/runs?status=action_required&event=pull_request&per_page=100"
    return set(api_list(path, ".workflow_runs[].head_sha"))


def fingerprint(pull, retry=False):
    """What the results of the checks depend on: the head commit and the description"""
    digest = hashlib.sha256((pull["body"] or "").encode()).hexdigest()[:10]
    sha = pull["head"]["sha"]
    flag = " retry" if retry else ""
    return f"<!-- pre-approval head={sha} body={digest}{flag} -->"


def unchanged(comment, pull):
    """Whether the comment has the results for this commit and description, and no check to repeat"""
    found = MARKER.search(comment or "")
    return bool(found) and not found.group(2) and found.group(1) in fingerprint(pull)


def store(repo):
    """A partial clone of the repository, empty at first, shared by the pull requests of the process"""
    if repo not in STORES:
        path = tempfile.mkdtemp(prefix="pre-approval-")
        atexit.register(shutil.rmtree, path, ignore_errors=True)
        subprocess.run(["git", "init", "--bare", "--quiet", path], check=True)
        remote = f"https://github.com/{repo}.git"
        subprocess.run(
            ["git", "-C", path, "remote", "add", "origin", remote], check=True
        )
        STORES[repo] = path
    return STORES[repo]


class Head:
    """The merge of a pull request with its base, which is what the workflows test, in the partial
    clone: its files are read as data"""

    def __init__(self, repo, number, sha):
        self.path = store(repo)
        self.git(
            "fetch",
            "--quiet",
            "--no-tags",
            "--depth=1",
            "--filter=blob:none",
            "origin",
            f"refs/pull/{number}/merge",
        )
        self.sha = self.git("rev-parse", "FETCH_HEAD").stdout.strip()
        parents = [
            line.split()[1]
            for line in self.git("cat-file", "-p", self.sha).stdout.splitlines()
            if line.startswith("parent ")
        ]
        if sha not in parents:
            raise Skipped("the merge of the pull request is not up to date")

    def git(self, *args, stdin=None, text=True):
        """Run git in the partial clone"""
        result = subprocess.run(
            ["git", "-C", self.path, *args],
            input=stdin,
            capture_output=True,
            text=text,
            check=True,
            timeout=TIMEOUT,
        )
        return result

    def entries(self, paths, recursive=False):
        """The regular files at these paths of the commit, as (mode, object, path)"""
        args = ["ls-tree", "-z"] + (["-r"] if recursive else []) + [self.sha, "--"]
        listing = self.git(*args, *paths).stdout.split("\0")
        entries = []
        for line in listing:
            if line:
                meta, name = line.split("\t", 1)
                mode, kind, oid = meta.split()
                if kind == "blob" and mode in ("100644", "100755"):
                    entries.append((mode, oid, name))
        return entries

    def write(self, folder, paths, recursive=False):
        """Write the regular files at these paths under the folder, never as links or programs;
        returns their modes"""
        entries = self.entries(paths, recursive)
        oids = "".join(f"{oid}\n" for _, oid, _ in entries)
        if oids:
            self.git(
                "fetch",
                "--quiet",
                "--no-tags",
                "--no-write-fetch-head",
                "--recurse-submodules=no",
                "--filter=blob:none",
                "origin",
                "--stdin",
                stdin=oids,
            )
        modes = {}
        for mode, oid, name in entries:
            target = os.path.normpath(os.path.join(folder, name))
            size = int(self.git("cat-file", "-s", oid).stdout)
            if not target.startswith(os.path.join(folder, "")) or size > MAX_BLOB:
                continue
            os.makedirs(os.path.dirname(target), exist_ok=True)
            content = self.git("cat-file", "blob", oid, text=False).stdout
            with open(target, "wb") as out:
                out.write(content)
            modes[name] = mode
        return modes


class Pull:
    """What the checks read of a pull request"""

    def __init__(self, repo, pull):
        self.repo = repo
        self.pull = pull
        self.number = pull["number"]
        self.sha = pull["head"]["sha"]
        self.body = pull["body"] or ""
        self.changed = None
        self.commit_list = None
        self.head_commit = None

    @property
    def files(self):
        """The changed files, as (path, status)"""
        if self.changed is None:
            path = f"repos/{self.repo}/pulls/{self.number}/files?per_page=100"
            lines = api_list(path, '.[] | "\\(.status) \\(.filename)"')
            self.changed = [tuple(line.split(" ", 1)[::-1]) for line in lines]
        return self.changed

    def kept(self, pattern):
        """The changed files that are not removed and match the pattern"""
        return [
            name
            for name, status in self.files
            if status != "removed" and fnmatch.fnmatch(name, pattern)
        ]

    @property
    def commits(self):
        """The commits, as (short id, subject)"""
        if self.commit_list is None:
            path = f"repos/{self.repo}/pulls/{self.number}/commits?per_page=100"
            lines = api_list(
                path, '.[] | "\\(.sha[0:7]) \\(.commit.message | split("\\n")[0])"'
            )
            self.commit_list = [tuple(line.split(" ", 1)) for line in lines]
        return self.commit_list

    @property
    def head(self):
        """The head commit, fetched when a check needs its files"""
        if self.head_commit is None:
            self.head_commit = Head(self.repo, self.number, self.sha)
        return self.head_commit


def annotations(output):
    """The messages of the errors a program prints as annotations of a workflow"""
    found = (ANNOTATION.match(line) for line in output.splitlines())
    return [match.group(1) for match in found if match]


def verify_done(pull):
    """The description has no DONE box that is not checked"""
    if UNCHECKED_DONE.search(pull.body):
        return ["There is at least one unchecked DONE checkbox!"]
    return []


def git_checks(pull):
    """No commit that a merge has to drop: fixup!"""
    return [f"{sha} {subject}" for sha, subject in pull.commits if "fixup!" in subject]


def changelogs(pull):
    """The changelogs are not edited directly, and an entry is added unless none is needed"""
    problems = []
    direct = [
        name
        for name, _ in pull.files
        if fnmatch.fnmatch(os.path.basename(name), "*.changes")
    ]
    if direct:
        problems.append(
            "Master changelog files cannot be modified directly: " + ", ".join(direct)
        )
    if "[x] No changelog needed" in pull.body:
        return problems
    script = f"{WORKFLOWS}/changelogs/changelogs.py"
    entries = [name for name in pull.kept("*.changes.*")]
    if not os.path.exists(script):
        if not entries:
            problems.append(
                "No changelog entry found. Please add the required changelog entries."
            )
        return problems
    with tempfile.TemporaryDirectory() as folder:
        shutil.copytree("rel-eng/packages", os.path.join(folder, "rel-eng/packages"))
        pull.head.write(folder, entries)
        command = [
            "python3",
            script,
            "--tracker-file",
            f"{WORKFLOWS}/changelogs/trackers.xml",
        ]
        command += [
            "--git-repo",
            pull.repo,
            "--uyuni-dir",
            folder,
            "--pr-number",
            str(pull.number),
        ]
        # It prints annotations of a workflow, and reads the pull request through the GitHub CLI
        environment = {**os.environ, "GITHUB_ACTION": "pre-approval"}
        result = run(command + [name for name, _ in pull.files], env=environment)
    if result.returncode:
        problems += annotations(result.stdout) or [
            result.stderr.strip().splitlines()[-1]
        ]
    return problems


def entrypoint_bit(pull):
    """The shell scripts of the container images keep their executable bit"""
    names = pull.kept("containers/*-image/*.sh")
    names = [name for name in names if not name.endswith("/entrypoint-lib.sh")]
    flat = (
        [entry for entry in pull.head.entries(names) if entry[0] == "100644"]
        if names
        else []
    )
    return [
        f"{name} has no executable bit: chmod +x it and git add it"
        for _, _, name in flat
    ]


def checksums(pull):
    """The files of the supportconfig container match their checksums"""
    folder_name = "containers/mlm-supportconfig"
    if not pull.kept(f"{folder_name}/*"):
        return []
    with tempfile.TemporaryDirectory() as folder:
        pull.head.write(folder, [folder_name], recursive=True)
        sums = os.path.join(folder, folder_name, "kubectl-mlm_supportconfig.sha512")
        if not os.path.exists(sums):
            raise Skipped("the file of the checksums is missing")
        result = run(
            ["sha512sum", "-c", os.path.basename(sums)], cwd=os.path.dirname(sums)
        )
    return [line for line in result.stdout.splitlines() if not line.endswith(": OK")][
        :MAX_PROBLEMS
    ]


def reuse(pull):
    """The changed files have a copyright and a license"""
    names = pull.kept("*")
    if len(names) > MAX_FILES:
        raise Skipped(f"{len(names)} changed files")
    with tempfile.TemporaryDirectory() as folder:
        for config in ("REUSE.toml", ".reuse", "LICENSES"):
            if os.path.isdir(config):
                shutil.copytree(config, os.path.join(folder, config))
            elif os.path.exists(config):
                shutil.copy(config, folder)
        pull.head.write(folder, names)
        written = [name for name in names if os.path.isfile(os.path.join(folder, name))]
        if not written:
            return []
        result = run(["reuse", "--root", ".", "lint-file", *written], cwd=folder)
    return result.stdout.splitlines()[:MAX_PROBLEMS] if result.returncode else []


def shellcheck(pull):
    """The shell scripts of the test suite pass ShellCheck"""
    names = pull.kept("testsuite/features/upload_files/*.sh")
    if not names:
        return []
    with tempfile.TemporaryDirectory() as folder:
        pull.head.write(folder, names)
        result = run(["shellcheck", "-S", "warning", "-f", "gcc", *names], cwd=folder)
    return result.stdout.splitlines()[:MAX_PROBLEMS] if result.returncode else []


def script_check(pull, script, arguments):
    """A script of the repository that checks the pull request through the GitHub API"""
    command = ["python3", script, *arguments, pull.repo, str(pull.number)]
    result = run(command)
    if not result.returncode:
        return []
    return annotations(result.stdout) or [
        (result.stdout + result.stderr).strip().splitlines()[-1]
    ]


def checks():
    """The checks of this repository, as (name, function)"""
    wanted = (
        ("Verify DONE checkboxes", "verify-done-checkboxes.yml", verify_done),
        ("Git Checks", "git-checks.yml", git_checks),
        ("Changelogs", "changelogs.yml", changelogs),
        (
            "Check Entrypoint Executable Bit",
            "check_entrypoint_scripts.yml",
            entrypoint_bit,
        ),
        ("Checksum checks", "hash-check.yml", checksums),
        ("REUSE Compliance Check", "reuse.yml", reuse),
        ("ShellCheck", "shellcheck.yml", shellcheck),
    )
    found = [
        (name, check)
        for name, workflow, check in wanted
        if os.path.exists(f"{WORKFLOWS}/{workflow}")
    ]
    for name, script, arguments in SCRIPTS:
        if os.path.exists(script):
            found.append(
                (name, lambda pull, s=script, a=arguments: script_check(pull, s, a))
            )
    return found


def run_checks(repo, pull):
    """The results of the checks, as (name, problems), and None for a check that could not run"""
    context = Pull(repo, pull)
    results = []
    for name, check in checks():
        try:
            results.append((name, check(context)))
        except (
            Skipped,
            subprocess.SubprocessError,
            OSError,
            ValueError,
            IndexError,
        ) as error:
            print(f"{name} did not run: {error}")
            results.append((name, None))
    return results


def main(argv):
    """Print the results of the checks for a pull request"""
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    repo, number = argv[1], argv[2]
    pull = json.loads(gh("api", f"repos/{repo}/pulls/{number}"))
    for name, problems in run_checks(repo, pull):
        state = (
            "did not run"
            if problems is None
            else ("passed" if not problems else "FAILED")
        )
        print(f"{name}: {state}")
        for problem in problems or []:
            print(f"  - {problem}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
