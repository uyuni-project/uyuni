---
name: uyuni-porting
description: Port a fix between uyuni-project/uyuni master and the SUSE Multi-Linux Manager release branches (Manager-X.Y, Manager-X.Y-MU-X.Y.Z in SUSE/spacewalk) - what a release branch accepts, branch names, cherry-picks, changelog fragments, and the commands and pull request text to hand over. Use when asked to "backport", "port to 5.x" or "to Manager-X.Y", "cherry-pick to Manager-X.Y", or to forward-port a fix.
---

# Porting a change to a release branch

## Where the branches are

- Development happens on `master` of `uyuni-project/uyuni`. A fix lands there
  first and is then ported, one pull request per target branch.
- The release branches of SUSE Multi-Linux Manager, `Manager-X.Y`, and their
  maintenance update branches, `Manager-X.Y-MU-X.Y.Z`, are in the private
  downstream repository `SUSE/spacewalk`. The `Manager-*` branches of
  `uyuni-project/uyuni` are old pre-release snapshots: never port to them.
- A fix written for a release branch only is forward-ported to the newer
  release branches and to `master` the same way.

Find the remotes by URL, not by name:

```bash
git remote -v | grep -E 'github\.com[:/](uyuni-project/uyuni|SUSE/spacewalk)(\.git)? \(fetch\)'
```

If the downstream remote is missing, ask the user to add it.

## What a release branch accepts

Read the pull request template of the target branch. The older supported
release branches only take bug fixes for L3 and other priority issues without
big refactors, and security fixes. Do not port features; when unsure whether a
change qualifies, ask the user.

## Port in a worktree

A worktree per target branch leaves the main checkout untouched:

```bash
git worktree add .worktrees/<name> -b <name> <remote>/Manager-X.Y
cd .worktrees/<name>
git cherry-pick -x <commit>...
```

- Name the branch after the bug and the target, for example `bsc1234567-5.2`;
  without a bug, follow the pattern the repository already uses, such as
  `<topic>-to-Manager-5.2`.
- Cherry-pick commit by commit, in order, keeping the original split. Put the
  adaptations for the target branch in a commit of their own.
- Changelog fragments (`<package>.changes.<author>.<topic>`) come with the
  commits. When one does not apply, recreate it for the target branch with the
  `write-changelog` skill; never edit the consolidated `.changes` file.
- Keep the `bsc#` references of the original change.
- Run the checks of the changed areas in the worktree: the `run-*` skills,
  `check-reuse-licensing`, and `write-changelog` with `<remote>/Manager-X.Y`
  as the target branch. Java builds and tests of `Manager-X.Y` need the SUSE
  network (`download.suse.de`, `registry.suse.de`): without it, ask the user
  to run them, with `java/Makefile.docker` of the worktree for the database.

When a cherry-pick stops on a conflict, resolve it in the files of the
worktree, check that `git diff --check` reports no conflict marker, re-run the
checks of those files, then run (in the sandbox devcontainer, hand over)
`git add <files>` and `git cherry-pick --continue`; repeat for the next
conflict.

## Hand over

Before handing over, scan the changed and new files of the worktree for
secrets (trufflehog is in the sandbox devcontainer); exit code 183 is a
finding: remove it first.

```bash
{ git diff --name-only --diff-filter=d HEAD; git ls-files --others --exclude-standard; } |
    xargs -r trufflehog filesystem --no-update --no-verification --fail
```

Do not push and do not open the pull request unless the user asks. End with,
for each target branch:

- the push command to the fork of the user of `SUSE/spacewalk`, for example
  `git push -u <fork> <name>` (ask which remote when it is not clear), and the
  URL to open the pull request against `Manager-X.Y` of `SUSE/spacewalk`;
- the pull request: a title and the whole `.github/PULL_REQUEST_TEMPLATE.md`
  of the target branch filled in, in one fenced `markdown` block, ready to
  paste, with `Port(s): #<original PR>` and the original `Issue(s): #` in
  Links, so that reviewers can compare with what was already reviewed, and
  every `- [ ] **DONE**` ticked;
- once the port pull request exists, its number for the `Port(s):` line of the
  original pull request.

Remove the worktree after the merge: `git worktree remove .worktrees/<name>`.
