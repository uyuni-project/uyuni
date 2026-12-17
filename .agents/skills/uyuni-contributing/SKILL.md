---
name: uyuni-contributing
description: Take a new change for uyuni-project/uyuni master from a GitHub issue or a bsc# bug to a pull request ready for review - base branch, commit split, tracker references, the CI jobs to keep green, and the commits, push command and pull request text to hand over. Use when asked to fix an issue or a bsc# bug end to end, to "prepare a PR", "open a PR", "write the PR description" or "what do I push". For Manager-X.Y branches use uyuni-porting.
---

# Contributing a change

Copy this checklist and tick it off:

- [ ] Base: upstream `master` for a new change, the current branch for
      follow-ups (ports: `uyuni-porting`)
- [ ] Change and tests, following `AGENTS.md`
- [ ] Checks of the changed areas (table below): fix and re-run until they
      pass; note what could not run and why
- [ ] Changelog fragment per touched package (`write-changelog`), or "No
      changelog needed"
- [ ] `git diff`: no generated files, secrets or unrelated changes
- [ ] Hand over (below)

## Base branch

Start every new change from the current development branch of the upstream
repository, not from the checked-out branch or a fork:

```bash
remote=$(git remote -v | awk '$2 ~ /github\.com[:\/]uyuni-project\/uyuni(\.git)?$/ && $3 == "(fetch)" {print $1; exit}')
git fetch "$remote" master
git switch -c <topic> --no-track "$remote/master"
```

- Check `git status` first: never discard uncommitted work, ask instead.
- One branch per topic.

## Commits

- The project requires signed commits; pull requests are merged with a merge
  commit, as squash and rebase merges would drop the signatures. Sign when a
  key is configured.
- Split by kind of change, in dependency order, so that every commit builds:
  schema and migration, Java model, Java logic with its tests, API, Salt
  states, Python tools, frontend, containers. Refactors and formatting go in
  their own commits.
- The changelog fragment goes in the first commit that touches its package.
- Put the SUSE Bugzilla reference at the end of the subject when there is one,
  `(bsc#1234567)`. GitHub issues and pull requests go in the Links section of
  the pull request.
- After a pull request is pushed, add follow-up changes and review fixes as new
  commits, not `fixup!` ones; do not rewrite pushed commits unless the user
  asks.

## CI jobs and the local checks

| Job | Check locally with |
| --- | --- |
| Changelogs (`changelog_test`) | `write-changelog` |
| Python checkstyle and unit tests | `run-python-lint`, `python3 -m pytest` (see `AGENTS.md`) |
| Java checkstyle | `run-java-checkstyle` |
| `java_pgsql_tests` | `run-java-tests` |
| Frontend build, lint, unit tests, TypeScript | `run-frontend-checks` |
| REUSE Compliance Check | `check-reuse-licensing` |
| RuboCop | `testsuite/AGENTS.md` |
| Git Checks | no `fixup!` commits |
| Verify DONE checkboxes | the pull request description |

Other workflows run only for the paths they list (`on.pull_request.paths` in
`.github/workflows/`), for example `susemanager-sls-unit-tests.yml` for
`susemanager-utils/susemanager-sls/`. The "Re-run test" checkboxes of the
template run a job again.

## Hand over

Before handing over, scan the changed and new files for secrets (trufflehog
is in the sandbox devcontainer); exit code 183 is a finding: remove it first.

```bash
{ git diff --name-only --diff-filter=d HEAD; git ls-files --others --exclude-standard; } |
    xargs -r trufflehog filesystem --no-update --no-verification --fail
```

Do not push and do not open the pull request unless the user asks. End with:

- in the sandbox devcontainer, the commits for the host, in order, each as:

  ```bash
  git add <files>
  git commit -S -F - <<'EOF'
  <subject>

  <body>
  EOF
  ```

  When a later commit changes a file of an earlier one (formatting first, as
  `run-python-lint` asks, or a refactor before the fix), hand over the earlier
  commit and stop; continue once the user has committed it;
- the push command to the fork of the user, for example `git push -u <fork>
  <topic>`, where `<fork>` is the remote of the user's fork (ask when it is not
  clear), and the URL to open the pull request against `uyuni-project/uyuni`
  `master`;
- the pull request: a title and the whole `.github/PULL_REQUEST_TEMPLATE.md`
  filled in, in one fenced `markdown` block, ready to paste. Describe the
  problem and the fix in a few lines ("What does this PR change?"), put
  `Issue(s): #` and, for the same change on other branches, `Port(s): #` in
  Links, tick every `- [ ] **DONE**` (or the "Verify DONE checkboxes" job
  fails), and tick "No changelog needed" only for changes without user impact.
  In Documentation and Test coverage keep the one option that applies and fill
  it in. If end users see the change, say that it needs release notes and a
  ping to the release engineers.
