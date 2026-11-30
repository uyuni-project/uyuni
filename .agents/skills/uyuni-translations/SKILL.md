---
name: uyuni-translations
description: Keep the Uyuni translations in sync with Weblate - check and start the "Sync translations with Weblate" workflow, diagnose a failed run, and after a merge conflict merge master into master-weblate and regenerate the strings by hand. Use when asked to "update the translations" or "the translation strings", "sync master-weblate", when Weblate stays locked, or about a failed translation sync.
---

# Translations and Weblate

Translators work in Weblate (`l10n.opensuse.org`, project `uyuni`) on the
`master-weblate` branch. New source strings reach them when `master` is merged
into `master-weblate` and the string files are regenerated; the translations
come back to `master` through a pull request merged with a merge commit.

## The workflow does it

`.github/workflows/weblate_sync.yml` ("Sync translations with Weblate") runs
the whole procedure every week, or on demand: it locks the `master-weblate`
components in Weblate and pushes their translations, merges `master`, runs the
script, pushes, checks that Weblate pulled without a merge failure and opens
the pull request "Translations from Weblate". When that pull request is merged
with a merge commit, it unlocks Weblate. After every Weblate push, the "Update
translation files" workflow realigns the files.

- Check the last runs: `gh run list --workflow weblate_sync.yml`. Without a
  `gh` login, the runs, then the failed step of one:

  ```bash
  curl -s 'https://api.github.com/repos/uyuni-project/uyuni/actions/workflows/weblate_sync.yml/runs?per_page=5' | jq '.workflow_runs[] | {id, conclusion, html_url}'
  curl -s https://api.github.com/repos/uyuni-project/uyuni/actions/runs/<id>/jobs | jq -r '.jobs[].steps[] | select(.conclusion == "failure") | .name'
  ```

- Start a run: `gh workflow run weblate_sync.yml`. It needs a GitHub token with
  rights on the repository: in the sandbox devcontainer there is none, so give
  the user the command.
- `scripts/translation/weblate.py list` shows the Weblate components the
  workflow acts on.

## When the workflow fails

A failed run leaves Weblate locked. Read the log (`gh run view <id>
--log-failed`; without a login, ask the user for it) and fix the cause:

- **Merge conflict of `master` into `master-weblate`**: do the merge by hand
  (below) and hand it over; the next run continues from there.
- **Merge failure in Weblate after the push**: the maintainers resolve it with
  `uyuni-conflict-merge.sh` of the internal suma-release-tools. Tell the user.
- **Pull request merged without a merge commit**: Weblate stays locked. Tell
  the user; the history of `master-weblate` must be fixed before unlocking with
  `scripts/translation/weblate.py unlock`.

### Merge and regenerate the strings by hand

Always start from the upstream repository, never from a fork:

```bash
remote=$(git remote -v | awk '$2 ~ /github\.com[:\/]uyuni-project\/uyuni(\.git)?$/ && $3 == "(fetch)" {print $1; exit}')
git fetch "$remote" master master-weblate
branch=weblate-update-$(date +%Y%m%d)
git worktree add ".worktrees/$branch" -b "$branch" "$remote/master-weblate"
cd ".worktrees/$branch"
git merge --no-edit "$remote/master"
```

When the merge stops on conflicts, resolve them in the files of the worktree.
Before going on, `git diff --check` must report no conflict marker, and
`msgfmt -c -o /dev/null <file>` must pass for every `.po` file you edited.
Then `git add <files>` and `git commit --no-edit`.

The script commits and runs `git reset --hard` in the translation directories,
so run it in the dedicated worktree, after the merge commit, never in a
checkout with other changes. `ADDITIONAL_SAFE_BRANCHNAME` lets it run on the
work branch, as CI does:

```bash
ADDITIONAL_SAFE_BRANCHNAME="$branch" scripts/translation/update-all-translation-strings.sh
```

It needs `make`, `intltool`, the gettext tools and Python 3, and commits every
directory that changed ("update strings for translations in ..."), signed when
`commit.gpgSign` is set.

## Hand over

Do not push unless the user asks. End with:

- the push command, `git push <remote> <branch>:master-weblate`: pushing to
  `master-weblate` of the upstream repository needs maintainer rights;
- if no "Translations from Weblate" pull request is open, its text: the title
  and the whole `.github/PULL_REQUEST_TEMPLATE.md` filled in, in one fenced
  `markdown` block, saying to merge it with a merge commit, with every
  `- [ ] **DONE**` and "No changelog needed" ticked;
- the reminder to unlock Weblate once merged: the workflow does it for its
  own pull request, otherwise
  `WEBLATE_TOKEN=... scripts/translation/weblate.py unlock`.

Remove the worktree afterwards: `git worktree remove ".worktrees/<branch>"`.

The `Manager-X.Y` release branches follow the same steps in the private
downstream repository, with the `weblate-Manager-X.Y` branches, by hand; their
remote cannot be fetched from the sandbox.
